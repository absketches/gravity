package gravity.core;

import gravity.core.ZipFixtures.Entry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import static gravity.core.ArchiveScanner.scan;
import static gravity.core.ZipFixtures.centralDirectory;
import static gravity.core.ZipFixtures.entry;
import static gravity.core.ZipFixtures.repeated;
import static gravity.core.ZipFixtures.zip;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArchiveScannerTest {
    private static final Duration TIMEOUT = Duration.ofSeconds(2);

    @TempDir
    Path temp;

    @Test
    void groupsPhysicalClassesAndResourcesWithoutInferringOwnership() throws IOException {
        var path = fixture("flat.JAR", zip(
                entry("org/", 0),
                entry("org/example/A.class", 5000),
                entry("B.class", 21),
                entry("META-INF/versions/11/org/example/A.class", 10),
                entry("META-INF/MANIFEST.MF", 15),
                entry("assets/img/logo", 0),
                entry("META-INF/maven/g/a/pom.properties", "groupId=g\nartifactId=a\nversion=1\n")));

        var report = scan(path);
        assertEquals(report, scan(path));
        assertEquals(3, report.classFiles());
        assertEquals(3, report.resources());
        assertEquals(0, report.bundledJars());

        var root = report.root();
        assertEquals(6, root.contents().entries());
        assertEquals(5000, child(root, "org.example").metrics().uncompressed());
        assertEquals(21, child(root, "(default package)").metrics().uncompressed());
        assertEquals(10, child(root, "META-INF.versions.11.org.example").metrics().uncompressed());
        assertEquals(0, child(root, "assets/img").metrics().uncompressed());
        assertEquals(List.of("g:a:1"), root.coordinates());
    }

    @Test
    void overheadExcludesAllNonDirectoryPayload() throws IOException {
        var path = fixture("app.jar", zip(entry("assets/", 0), entry("assets/logo", 5000), entry("A.class", 22)));
        var report = scan(path);
        assertEquals(Files.size(path), report.diskBytes());
        try (var file = new ZipFile(path.toFile())) {
            long payload = file.stream()
                    .filter(entry -> !entry.isDirectory())
                    .mapToLong(ZipEntry::getCompressedSize)
                    .sum();
            assertEquals(payload, report.root().metrics().compressed());
            assertEquals(Files.size(path) - payload, report.overhead().orElseThrow());
        }
    }

    @ParameterizedTest
    @CsvSource({"boot.jar, BOOT-INF", "app.war, WEB-INF"})
    void nestedArchivesHaveIndependentDenominators(String filename, String root) throws IOException {
        byte[] lib = zip(entry("lib/Big.class", 1_000_000));
        var path = fixture(filename, zip(
                new Entry(root + "/lib/lib.jar", lib),
                entry(root + "/classes/net/app/Main.class", 30)));

        var result = scan(path);
        assertTrue(result.warnings().isEmpty());
        assertEquals(1, result.bundledJars());
        assertEquals(2, result.classFiles());
        assertEquals(2, result.root().contents().entries());
        assertEquals(lib.length + 30, result.root().contents().uncompressed());
        assertEquals(30, child(result.root(), "net.app").metrics().uncompressed());

        var library = child(result.root(), "lib.jar");
        assertEquals(lib.length, library.metrics().uncompressed());
        assertEquals(1_000_000, library.contents().uncompressed());
        assertEquals(library.contents(), child(library, "lib").metrics());
        try (var file = new ZipFile(path.toFile())) {
            assertEquals(file.getEntry(root + "/lib/lib.jar").getCompressedSize(), library.metrics().compressed());
        }
    }

    @Test
    void countsOnlyJarsAsDependenciesInsideEarModules() throws IOException {
        var library = new Entry("WEB-INF/lib/lib.JAR", zip(entry("lib/Big.class", 1_000_000)));
        var module = new Entry("site.war", zip(library));
        var report = scan(fixture("app.ear", zip(module)));
        assertEquals(1, report.bundledJars());
        assertEquals(1, report.classFiles());
        assertEquals(1_000_000, child(child(report.root(), "site.war"), "lib.JAR").contents().uncompressed());
    }

    @Test
    void distinguishesEmptyFromInvalidInput() throws IOException {
        assertEquals(EntryMetrics.ZERO, scan(fixture("empty.jar", zip())).root().metrics());
        assertThrows(IOException.class, () -> scan(fixture("bad.war", new byte[500])));
        assertThrows(IOException.class, () -> scan(fixture("bad.zip", zip())));
        assertThrows(IOException.class, () -> scan(temp.resolve("missing.ear")));
    }

    @Test
    void corruptNestedArchiveRetainsItsOuterWeightAndDoesNotStopSiblings() throws IOException {
        var report = scan(fixture("outer.jar", zip(entry("bad.jar", 99), entry("ok", 1))));
        assertFalse(report.warnings().isEmpty());
        assertTrue(report.overhead().isEmpty());
        assertEquals(100, report.root().metrics().uncompressed());
        assertEquals(1, report.bundledJars());
        assertEquals(1, report.resources());
    }

    @Test
    void onlyOpensNestedArchivesWhoseContentsCanBeInspected() throws IOException {
        var path = fixture("nested.jar", zip(new Entry("empty.jar", zip()), entry("broken.jar", "invalid")));
        var report = scan(path);
        assertTrue(child(report.root(), "empty.jar").expandable());
        assertFalse(child(report.root(), "broken.jar").expandable());

        var limits = new ScanOptions(10, 0, 1000, 1000, TIMEOUT);
        var limited = scan(path, limits, () -> false);
        assertFalse(child(limited.root(), "empty.jar").expandable());
        assertEquals(report.root().metrics(), limited.root().metrics());
    }

    @Test
    void aPartialNestedDirectoryKeepsTheEntriesAlreadyRead() throws IOException {
        var library = zip(entry("read", 4), entry("skipped", 9));
        var path = fixture("app.jar", zip(new Entry("lib.jar", library)));
        var limits = new ScanOptions(2, 1, 1000, 1000, TIMEOUT);
        var report = scan(path, limits, () -> false);
        var nested = child(report.root(), "lib.jar");
        assertTrue(report.root().directoryComplete());
        assertFalse(nested.directoryComplete());
        assertTrue(nested.expandable());
        assertEquals(4, nested.contents().uncompressed());
        assertEquals(library.length, nested.metrics().uncompressed());
    }

    @Test
    void reportsWhyEnumerationStoppedEvenAfterManyEntryWarnings() throws IOException {
        Entry[] entries = new Entry[40];
        for (int i = 0; i < entries.length; i++) {
            entries[i] = entry("resource-" + i, 5);
        }
        var limits = new ScanOptions(35, 0, 1, 1000, TIMEOUT);
        var report = scan(fixture("large.jar", zip(entries)), limits, () -> false);
        assertEquals(35, report.resources());
        assertTrue(report.warnings().getLast().contains("Entry count limit"));
    }

    @Test
    void repeatedNamesRetainBothWeights() throws IOException {
        byte[] data = repeated("ab", "xyz");
        var result = scan(fixture("duplicates.jar", data));
        assertEquals(List.of("B", "B"), result.root().children().stream().map(ArchiveNode::name).toList());
        assertEquals(5, result.root().contents().uncompressed());
    }

    @Test
    void entryNamesNeverBecomeFilesystemPaths() throws IOException {
        var escaped = temp.resolve("escape.jar");
        var nested = zip(entry("A.class", 3));
        var path = fixture("paths.jar", zip(new Entry("../escape.jar", nested), new Entry(escaped.toString(), nested)));
        assertEquals(2, scan(path).classFiles());
        assertFalse(Files.exists(escaped));
    }

    @Test
    void resourceAndPackageWithSameNameRemainDistinct() throws IOException {
        var report = scan(fixture("mixed.jar", zip(entry("demo/App.class", 3), entry("demo/file", 2))));
        assertEquals(List.of(ArchiveNode.Kind.PACKAGE, ArchiveNode.Kind.DIRECTORY),
                report.root().children().stream().map(ArchiveNode::kind).toList());
        assertEquals(5, report.root().contents().uncompressed());
    }

    @ParameterizedTest
    @CsvSource({
            "2, 1, 1000, 1000, Entry count",
            "5, 0, 1000, 1000, Nesting limit",
            "5, 1,   10, 1000, Entry byte",
            "5, 1, 1000,   10, Total decompression"
    })
    void limitsAreSharedAcrossArchives(int entries, int depth, long entryBytes, long totalBytes, String warning)
            throws IOException {
        var path = fixture("limits.jar", zip(entry("a", 1), new Entry("b.jar", zip(entry("c", 2)))));
        var options = new ScanOptions(entries, depth, entryBytes, totalBytes, TIMEOUT);
        var result = scan(path, options, () -> false);
        assertTrue(result.warnings().getFirst().startsWith(warning));
        assertEquals(1, result.resources());
        assertEquals(2, result.root().contents().entries());
    }

    @Test
    void expiredBudgetDoesNotAffectTheNextScan() throws IOException {
        var path = fixture("timeout.jar", zip(entry("a", 1)));
        var options = new ScanOptions(5, 1, 1000, 1000, Duration.ZERO);
        assertTrue(scan(path, options, () -> false).warnings().getFirst().contains("time limit"));
        assertTrue(scan(path).warnings().isEmpty());
    }

    @Test
    void streamedBytesAreBoundedEvenIfDirectoryLies() throws IOException {
        byte[] data = zip(entry("bomb.jar", 1_000_000));
        centralDirectory(data).putInt(ZipFile.CENLEN, 1);
        var path = fixture("forged.jar", data);
        var report = scan(path, new ScanOptions(10, 2, 4096, 10000, TIMEOUT), () -> false);
        assertTrue(report.warnings().getFirst().contains("Streamed entry"));
        assertTrue(child(report.root(), "bomb.jar").children().isEmpty());
    }

    @Test
    void readsPastTheClassicZipEntryCountWithoutLosingTheLastFile() throws IOException {
        var path = temp.resolve("many-entries.jar");
        // A 16-bit ZIP directory cannot represent this many records. Use empty
        // directory entries to exercise ZIP64 without constructing a large tree.
        try (var output = new BufferedOutputStream(Files.newOutputStream(path));
             var zip = new ZipOutputStream(output)) {
            for (int index = 0; index < 65_535; index++) {
                var folder = new ZipEntry(index + "/");
                folder.setMethod(ZipEntry.STORED);
                folder.setSize(0);
                folder.setCrc(0);
                zip.putNextEntry(folder);
                zip.closeEntry();
            }
            zip.putNextEntry(new ZipEntry("last.class"));
            zip.write(42);
            zip.closeEntry();
        }

        var report = scan(path);
        assertTrue(report.warnings().isEmpty());
        assertEquals(1, report.classFiles());
        assertEquals(1, report.root().contents().uncompressed());
        var index = ContentIndex.read(path);
        assertTrue(index.root().complete());
        assertEquals("last.class", index.root().entries().getFirst().location().path());
        assertTrue(index.root().entries().getFirst().sha256().isPresent());
    }

    @Test
    void directoryGuardRejectsAnOversizedDeclarationBeforeZipFileAllocation() throws IOException {
        byte[] data = zip();
        ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN).putInt(ZipFile.ENDSIZ, 64 << 20);
        var report = scan(fixture("huge.jar", data));
        assertTrue(report.warnings().getFirst().contains("32 MiB"));
        assertTrue(report.root().children().isEmpty());
    }

    @Test
    void directoryEntriesCountAgainstTheLimitButDoNotAddBytes() throws IOException {
        var path = fixture("folders.jar", zip(entry("foo/", 0), entry("foo/bar/", 0), entry("kept", 10)));
        var result = scan(path, new ScanOptions(2, 1, 1000, 1000, TIMEOUT), () -> false);
        assertEquals(EntryMetrics.ZERO, result.root().metrics());
        assertTrue(result.warnings().getFirst().contains("Entry count"));
    }

    @Test
    void checksumFailurePreservesTheOuterEntry() throws IOException {
        var lib = zip(entry("A.class", 5));
        byte[] data = zip(new Entry("lib.jar", lib));
        ZipFixtures.corruptFirstChecksum(data);
        var report = scan(fixture("bad-crc.jar", data));
        assertEquals(lib.length, report.root().metrics().uncompressed());
        assertEquals(0, report.classFiles());
        assertFalse(report.warnings().isEmpty());
    }

    @Test
    void nestedByteBudgetIsCumulativeAndExactEofIsAllowed() throws IOException {
        var lib = zip(entry("A.class", 5));
        var path = fixture("two.jar", zip(new Entry("first.jar", lib), new Entry("second.jar", lib)));
        var options = new ScanOptions(10, 2, lib.length, lib.length, TIMEOUT);
        var report = scan(path, options, () -> false);
        assertEquals(1, report.classFiles());
        assertEquals(2, report.bundledJars());
        assertEquals(1, child(report.root(), "first.jar").contents().entries());
        assertTrue(report.warnings().getFirst().contains("second.jar"));
    }

    @Test
    void cancellationDuringStreamingReleasesFile() throws IOException {
        var path = fixture("cancel.jar", zip(entry("lib.jar", 1_000_000)));
        var checks = new AtomicInteger();
        assertThrows(CancellationException.class,
                () -> scan(path, ScanOptions.DEFAULT, () -> checks.incrementAndGet() > 10));
        Files.delete(path);
    }

    @Test
    void metricsCheckForOverflow() {
        assertThrows(ArithmeticException.class, () ->
                new EntryMetrics(Long.MAX_VALUE, 1, 1).plus(new EntryMetrics(1, 1, 1)));
    }

    private Path fixture(String name, byte[] bytes) throws IOException {
        return Files.write(temp.resolve(name), bytes);
    }

    private static ArchiveNode child(ArchiveNode parent, String name) {
        return parent.children().stream()
                .filter(node -> name.equals(node.name()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing " + name + " in " + parent.name()));
    }
}
