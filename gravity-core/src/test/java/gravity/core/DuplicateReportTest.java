package gravity.core;

import gravity.core.ZipFixtures.Entry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;

import static gravity.core.ZipFixtures.entry;
import static gravity.core.ZipFixtures.repeated;
import static gravity.core.ZipFixtures.zip;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DuplicateReportTest {
    @TempDir
    Path temp;

    @Test
    void separatesIdenticalBytesFromConflictingLogicalPathsAcrossArchives() throws IOException {
        var library = new Entry("WEB-INF/lib/lib.jar", zip(entry("p/App.class", "new"), entry("copy", "old")));
        var path = Files.write(temp.resolve("app.war"), zip(library, entry("WEB-INF/classes/p/App.class", "old"),
                entry("q/App.class", "other"), entry("META-INF/versions/21/p/App.class", "variant")));
        var report = DuplicateReport.find(ContentIndex.read(path));
        assertEquals(6, report.verified());
        assertEquals(1, report.identical().size());
        assertEquals(List.of("WEB-INF/lib/lib.jar!/copy", "WEB-INF/classes/p/App.class"),
                report.identical().getFirst().members().stream().map(e -> e.location().displayPath()).toList());
        assertEquals(List.of("p/App.class"), report.conflicts().stream().map(DuplicateReport.Group::key).toList());
        assertEquals(2, report.conflicts().getFirst().members().size());
    }

    @Test
    void onlyRecognizedClassRootsAreStrippedWhenGroupingPaths() throws IOException {
        var archive = zip(entry("BOOT-INF/classes/p/App.class", "original"),
                entry("p/App.class", "updated"),
                entry("p/app.class", "other case"),
                entry("assets/BOOT-INF/classes/p/App.class", "embedded prefix"));
        var file = Files.write(temp.resolve("app.jar"), archive);

        var conflicts = DuplicateReport.find(ContentIndex.read(file)).conflicts();
        assertEquals(1, conflicts.size());
        var group = conflicts.getFirst();
        assertEquals("p/App.class", group.key());
        assertEquals(2, group.members().size());
        assertEquals("App.class", group.members().getFirst().location().fileName());
    }

    @ParameterizedTest
    @CsvSource({"abc, 1, 0", "xyz, 0, 1"})
    void repeatedNamesAreGroupedByContent(String secondBody, int identicalPairs, int conflictingPairs)
            throws IOException {
        var path = Files.write(temp.resolve("app.jar"), repeated("abc", secondBody));
        var index = ContentIndex.read(path);
        var report = DuplicateReport.find(index);
        assertEquals(identicalPairs, report.identical().size());
        assertEquals(conflictingPairs, report.conflicts().size());
        var pair = identicalPairs == 1 ? report.identical() : report.conflicts();
        assertEquals(index.root().entries(), pair.getFirst().members());
    }

    @Test
    void groupingCanBeCancelledAfterHashing() throws IOException {
        var file = Files.write(temp.resolve("copies.jar"), repeated("abc", "abc"));
        var index = ContentIndex.read(file);
        var checks = new AtomicInteger();
        assertThrows(CancellationException.class, () -> DuplicateReport.find(index, () -> checks.incrementAndGet() > 3));
    }

    @Test
    void skippedBodiesAreNeitherIdenticalNorConflicts() throws IOException {
        var path = Files.write(temp.resolve("app.jar"), repeated("abc", "xyz"));
        var limits = new ScanOptions(10, 0, 2, 4, Duration.ofSeconds(2));
        var report = DuplicateReport.find(ContentIndex.read(path, limits, () -> false));
        assertEquals(2, report.total());
        assertEquals(0, report.verified());
        assertTrue(report.identical().isEmpty());
        assertTrue(report.conflicts().isEmpty());
        assertFalse(report.index().warnings().isEmpty());
    }
}
