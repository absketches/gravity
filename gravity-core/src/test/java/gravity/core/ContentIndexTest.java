package gravity.core;

import gravity.core.ZipFixtures.Entry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipFile;

import static gravity.core.ZipFixtures.centralDirectory;
import static gravity.core.ZipFixtures.entry;
import static gravity.core.ZipFixtures.repeated;
import static gravity.core.ZipFixtures.zip;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ContentIndexTest {
    @TempDir
    Path temp;

    @Test
    void hashesDecompressedBytesAndPreservesRepeatedNames() throws IOException {
        var index = ContentIndex.read(fixture(repeated("abc", "")));
        assertTrue(index.warnings().isEmpty());
        var entries = index.root().entries();
        assertEquals(List.of("B", "B [2]"), entries.stream().map(e -> e.location().displayPath()).toList());
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                entries.getFirst().sha256().orElseThrow());
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
                entries.getLast().sha256().orElseThrow());
    }

    @Test
    void escapesLiteralOccurrenceSuffixesAndPercentSigns() throws IOException {
        var index = ContentIndex.read(fixture(zip(entry("B [2]", 1), entry("B %5B2%5D", 1))));
        var entries = index.root().entries();
        assertEquals("B %5B2%5D", entries.getFirst().location().displayPath());
        assertEquals("B %255B2%255D", entries.getLast().location().displayPath());
    }

    @Test
    void sharesOneByteBudgetAcrossNestedBodiesAndKeepsListingWhenItRunsOut() throws IOException {
        byte[] library = zip(entry("inner", 4));
        Path file = fixture(zip(new Entry("lib.jar", library), entry("skip", 8), entry("last", 1)));
        var index = ContentIndex.read(file, limits(library.length, library.length + 5), () -> false);
        assertTrue(index.root().complete());
        assertEquals(List.of(true, true, false, true), index.root().allEntries()
                .map(entry -> entry.sha256().isPresent()).toList());
        assertTrue(index.warnings().getFirst().contains("skip"));
    }

    @Test
    void depthLimitStillAllowsVerifyingTheContainer() throws IOException {
        var path = fixture(zip(new Entry("lib.jar", zip(entry("a", 3)))));
        var options = new ScanOptions(5, 0, 1000, 1000, Duration.ofSeconds(2));
        var index = ContentIndex.read(path, options, () -> false);
        var library = index.root().entries().getFirst();
        assertTrue(library.sha256().isPresent());
        assertFalse(library.contents().complete());
        assertTrue(index.warnings().getFirst().contains("Nesting"));
    }

    @Test
    void badChecksumProducesNoHashAndDoesNotAffectOrdinaryInspection() throws IOException {
        byte[] data = zip(entry("bad", "abc"), entry("ok", "abc"));
        ZipFixtures.corruptFirstChecksum(data);
        var file = fixture(data);
        assertTrue(ArchiveScanner.scan(file).warnings().isEmpty());
        var index = ContentIndex.read(file);
        assertTrue(index.root().entries().getFirst().sha256().isEmpty());
        var verified = index.root().entries().getLast();
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                verified.sha256().orElseThrow());
        assertTrue(index.warnings().getFirst().contains("bad"));
    }

    @Test
    void neverPublishesAPrefixHashWhenDeclaredSizeLies() throws IOException {
        byte[] data = zip(entry("big", 1_000_000), entry("later", 2));
        centralDirectory(data).putInt(ZipFile.CENLEN, 1);
        var index = ContentIndex.read(fixture(data), limits(4096, 4), () -> false);
        assertTrue(index.root().entries().getFirst().sha256().isEmpty());
        assertTrue(index.warnings().getFirst().startsWith("Streamed entry"));
        // Reading stops at the first byte past the declared length, leaving two bytes for the next file.
        assertTrue(index.root().entries().getLast().sha256().isPresent());
    }

    @Test
    void anExpiredScanCannotBeMistakenForAnEmptyArchive() throws IOException {
        var file = fixture(zip(entry("a", "abc")));
        var expired = new ScanOptions(10, 0, 100, 100, Duration.ZERO);
        var index = ContentIndex.read(file, expired, () -> false);
        assertFalse(index.root().complete());
        assertTrue(index.root().entries().isEmpty());
        assertTrue(index.warnings().getFirst().contains("time limit"));
    }

    @Test
    void concurrentScansKeepIndependentDigestsAndLimits() throws Exception {
        byte[] library = zip(entry("child", "abc"));
        Path file = fixture(zip(new Entry("lib.jar", library), entry("sibling", 1_000_000)));
        var expected = ContentIndex.read(file);
        var restricted = limits(library.length, library.length);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var partial = workers.submit(() -> ContentIndex.read(file, restricted, () -> false));
            var complete = workers.submit(() -> ContentIndex.read(file));
            assertEquals(expected, complete.get());
            assertTrue(partial.get().root().entries().getLast().sha256().isEmpty());
            assertTrue(partial.get().root().entries().getFirst().sha256().isPresent());
        }
    }

    @Test
    void nestedHashingEndsAtTheContainerBoundary() throws IOException {
        byte[] library = zip(entry("inner", "same as sibling"));
        Path file = fixture(zip(new Entry("lib.jar", library),
                new Entry("copy", library), entry("sibling", "same as sibling")));
        var entries = ContentIndex.read(file).root().entries();
        var container = entries.getFirst();
        var child = container.contents().entries().getFirst();
        assertEquals(entries.get(1).sha256().orElseThrow(), container.sha256().orElseThrow());
        assertEquals(entries.getLast().sha256().orElseThrow(), child.sha256().orElseThrow());
    }

    @Test
    void cancellationInterruptsHashingWithinAnEntry() throws IOException {
        var file = fixture(zip(entry("big", 1_000_000)));
        var checks = new AtomicInteger();
        assertThrows(CancellationException.class,
                () -> ContentIndex.read(file, ScanOptions.DEFAULT, () -> checks.incrementAndGet() > 10));
        Files.delete(file);
    }

    private static ScanOptions limits(long perEntry, long total) {
        return new ScanOptions(10, 3, perEntry, total, Duration.ofSeconds(2));
    }

    private Path fixture(byte[] data) throws IOException {
        return Files.write(temp.resolve("fixture.jar"), data);
    }
}
