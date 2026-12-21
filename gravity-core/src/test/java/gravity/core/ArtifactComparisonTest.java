package gravity.core;

import gravity.core.ArtifactComparison.Change;
import gravity.core.ArtifactComparison.Status;
import gravity.core.ZipFixtures.Entry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.Deflater;

import static gravity.core.ArtifactComparison.compare;
import static gravity.core.SizeMetric.COMPRESSED;
import static gravity.core.SizeMetric.UNCOMPRESSED;
import static gravity.core.ZipFixtures.entry;
import static gravity.core.ZipFixtures.repeated;
import static gravity.core.ZipFixtures.zip;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArtifactComparisonTest {
    @TempDir
    Path temp;

    @Test
    void reportsSignedDeltasIncludingSameLengthEdits() throws IOException {
        var before = index("old.jar", zip(entry("same", "abc"), entry("edit", "xyz"),
                entry("grow", 1), entry("remove", 40)));
        var after = index("new.jar", zip(entry("same", "abc"), entry("edit", "XYZ"),
                entry("grow", 9), entry("add", 12)));
        var diff = compare(before, after);
        assertEquals(after.diskBytes() - before.diskBytes(), diff.diskDelta());
        assertStatuses(diff, Status.UNCHANGED, Status.CONTENT_CHANGED, Status.CONTENT_CHANGED,
                Status.REMOVED, Status.ADDED);
        assertEquals(List.of(0L, 0L, 8L, -40L, 12L),
                diff.changes().stream().map(change -> change.delta(UNCOMPRESSED).orElseThrow()).toList());
    }

    @Test
    void distinguishesRecompressionFromContentChanges() throws IOException {
        var payload = entry("a", 8192);
        var before = index("old.jar", zip(Deflater.NO_COMPRESSION, payload));
        var after = index("new.jar", zip(Deflater.BEST_COMPRESSION, payload));
        var change = compare(before, after).changes().getFirst();
        assertEquals(Status.SIZE_ONLY, change.status());
        assertTrue(change.delta(COMPRESSED).orElseThrow() < 0);
        assertEquals(0, change.delta(UNCOMPRESSED).orElseThrow());
    }

    @Test
    void reorderingDuplicateNamesDoesNotChangeContentsOrLoseOccurrences() throws IOException {
        var before = index("old.jar", repeated("one", "two"));
        var after = index("new.jar", repeated("two", "one"));
        var single = index("single.jar", zip(entry("B", "two")));
        var diff = compare(before, after);
        assertStatuses(diff, Status.UNCHANGED, Status.UNCHANGED);
        assertStatuses(compare(before, single), Status.UNCHANGED, Status.REMOVED);
    }

    @Test
    void swappingCopiesWithDifferentCompressionDoesNotReportSizeChanges() throws IOException {
        String text = "a".repeat(8192);
        var before = index("old.jar", repeated(text, Deflater.NO_COMPRESSION, text, Deflater.BEST_COMPRESSION));
        var after = index("new.jar", repeated(text, Deflater.BEST_COMPRESSION, text, Deflater.NO_COMPRESSION));

        var diff = compare(before, after);
        assertStatuses(diff, Status.UNCHANGED, Status.UNCHANGED);
        var changes = diff.changes();
        assertEquals(2, changes.getFirst().location().occurrence());
        assertEquals(1, changes.getLast().location().occurrence());
    }

    @Test
    void matchesRecompressedCopiesBeforePairingEditsByOccurrence() throws IOException {
        String text = "a".repeat(8192);
        var before = index("old.jar", repeated(text, Deflater.NO_COMPRESSION, "old", Deflater.BEST_COMPRESSION));
        var after = index("new.jar", repeated("new", text));

        var diff = compare(before, after);
        assertStatuses(diff, Status.SIZE_ONLY, Status.CONTENT_CHANGED);
        var changes = diff.changes();
        assertEquals(2, changes.getFirst().location().occurrence());
        assertEquals(1, changes.getLast().location().occurrence());
    }

    @Test
    void repeatedNamesUseEachMatchingEntryOnlyOnce() throws IOException {
        var before = index("old.jar", repeated("same", "same"));
        var after = index("new.jar", repeated("edited", "same"));

        var diff = compare(before, after);
        assertStatuses(diff, Status.UNCHANGED, Status.CONTENT_CHANGED);
        var changes = diff.changes();
        assertEquals(2, changes.getFirst().location().occurrence());
        assertEquals(1, changes.getLast().location().occurrence());
        assertEquals(2, changes.getLast().delta(UNCOMPRESSED).orElseThrow());
    }

    @Test
    void nestedAndLiteralBangPathsAreNeverMatchedToEachOther() throws IOException {
        var before = index("old.ear", zip(new Entry("site.war", zip(entry("x", 4))), entry("site.war!/x", 7)));
        var after = index("new.ear", zip(new Entry("site.war", zip(entry("x", 7))), entry("site.war!/x", 4)));
        var diff = compare(before, after);
        assertStatuses(diff, Status.CONTENT_CHANGED, Status.CONTENT_CHANGED, Status.CONTENT_CHANGED);
        assertEquals("site.war!/x", diff.changes().get(1).location().displayPath());
        assertEquals("site.war%21/x", diff.changes().getLast().location().displayPath());
        assertEquals(3, diff.changes().get(1).delta(UNCOMPRESSED).orElseThrow());
        assertEquals(-3, diff.changes().getLast().delta(UNCOMPRESSED).orElseThrow());
    }

    @Test
    void unknownContentCanHaveAKnownDeltaButAnIncompleteListingCannotProveRemoval() throws IOException {
        var data = zip(entry("a", 6), entry("b", 9));
        var before = index("old.jar", data);
        var path = Files.write(temp.resolve("new.jar"), zip(entry("a", 9), entry("b", 9)));
        var limits = new ScanOptions(1, 0, 4, 4, Duration.ofSeconds(2));
        var after = ContentIndex.read(path, limits, () -> false);
        var diff = compare(before, after);
        assertStatuses(diff, Status.UNVERIFIED, Status.UNVERIFIED);
        assertEquals(3, diff.changes().getFirst().delta(UNCOMPRESSED).orElseThrow());
        assertTrue(diff.changes().getLast().delta(UNCOMPRESSED).isEmpty());
        assertEquals(Status.UNVERIFIED, compare(after, before).changes().getLast().status());
    }

    @Test
    void unreadableNestedArchiveDoesNotImplyAllItsFilesWereDeleted() throws IOException {
        var before = index("old.ear", zip(new Entry("site.war", zip(entry("x", 3)))));
        var after = index("new.ear", zip(entry("site.war", "invalid")));
        var changes = compare(before, after).changes();
        assertEquals(Status.CONTENT_CHANGED, changes.getFirst().status());
        assertEquals(Status.UNVERIFIED, changes.getLast().status());
        assertTrue(changes.getLast().delta(COMPRESSED).isEmpty());
    }

    @Test
    void unseenDuplicateCouldBeTheExactMatchInEitherDirection() throws IOException {
        var single = index("single.jar", zip(entry("B", "same")));
        var file = Files.write(temp.resolve("copies.jar"), repeated("other", "same"));
        var partial = ContentIndex.read(file, limitTo(1), () -> false);

        assertEquals(Status.UNVERIFIED, compare(single, partial).changes().getFirst().status());
        assertEquals(Status.UNVERIFIED, compare(partial, single).changes().getFirst().status());
        assertStatuses(compare(single, ContentIndex.read(file)), Status.UNCHANGED, Status.ADDED);
    }

    @Test
    void partialListingPreservesExactCopiesButCannotProveWhichOccurrenceChanged() throws IOException {
        var before = index("before.jar", repeated("one", "two"));
        var file = Files.write(temp.resolve("after.jar"), repeated("two", "one"));
        var partial = ContentIndex.read(file, limitTo(1), () -> false);

        assertStatuses(compare(before, partial), Status.UNCHANGED, Status.UNVERIFIED);
    }

    @Test
    void incompleteDirectoryCannotProveRecompression() throws IOException {
        var payload = entry("B", 1024);
        var before = index("before.jar", zip(Deflater.NO_COMPRESSION, payload));
        var file = Files.write(temp.resolve("after.jar"), zip(Deflater.BEST_COMPRESSION, payload, entry("tail", 1)));
        var partial = ContentIndex.read(file, limitTo(1), () -> false);

        assertEquals(Status.UNVERIFIED, compare(before, partial).changes().getFirst().status());
        assertEquals(Status.SIZE_ONLY, compare(before, ContentIndex.read(file)).changes().getFirst().status());
    }

    @Test
    void completeListingCanProveAnExtraCopyEvenWhenItsHashWasSkipped() throws IOException {
        var before = index("single.jar", zip(entry("B", "abc")));
        var file = Files.write(temp.resolve("copies.jar"), repeated("abc", "too large"));
        var limits = new ScanOptions(10, 0, 3, 10, Duration.ofSeconds(2));
        var after = ContentIndex.read(file, limits, () -> false);

        assertStatuses(compare(before, after), Status.UNCHANGED, Status.ADDED);
    }

    @Test
    void uncertainContainerPairDoesNotImplyChildChanges() throws IOException {
        var before = index("before.war", zip(new Entry("lib.jar", zip(entry("child", "old")))));
        var file = Files.write(temp.resolve("after.war"),
                zip(new Entry("lib.jar", zip(entry("child", "new"))), entry("tail", 1)));
        var after = ContentIndex.read(file, limitTo(2), () -> false);

        assertStatuses(compare(before, after), Status.UNVERIFIED, Status.UNVERIFIED, Status.UNVERIFIED);
    }

    @Test
    void comparisonCanBeCancelledAfterBothIndexesAreBuilt() throws IOException {
        var index = index("copies.jar", repeated("one", "two"));
        var checks = new AtomicInteger();
        assertThrows(CancellationException.class, () -> compare(index, index, () -> checks.incrementAndGet() > 5));
    }

    private static void assertStatuses(ArtifactComparison comparison, Status... expected) {
        var actual = comparison.changes().stream().map(Change::status).toList();
        assertEquals(List.of(expected), actual);
    }

    private static ScanOptions limitTo(int records) {
        return new ScanOptions(records, 3, 4096, 8192, Duration.ofSeconds(2));
    }

    private ContentIndex index(String name, byte[] bytes) throws IOException {
        return ContentIndex.read(Files.write(temp.resolve(name), bytes));
    }
}
