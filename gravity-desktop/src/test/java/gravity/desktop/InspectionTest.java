package gravity.desktop;

import gravity.core.ArchiveNode;
import gravity.core.EntryMetrics;
import gravity.core.SizeMetric;
import org.junit.jupiter.api.Test;

import java.util.List;

import static gravity.core.ArchiveNode.Kind.ARCHIVE;
import static gravity.core.ArchiveNode.Kind.RESOURCE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InspectionTest {
    private static ArchiveNode resource(String name, long compressed, long uncompressed) {
        var metrics = new EntryMetrics(compressed, uncompressed, 1);
        return new ArchiveNode(name, "assets/" + name, RESOURCE, metrics, EntryMetrics.ZERO, List.of(), List.of());
    }

    private static ArchiveNode archive(String name, EntryMetrics outer, ArchiveNode... children) {
        var entries = List.of(children);
        var contents = entries.stream().map(ArchiveNode::metrics).reduce(EntryMetrics.ZERO, EntryMetrics::plus);
        return new ArchiveNode(name, name, ARCHIVE, outer, contents, entries, List.of());
    }

    @Test
    void filteringKeepsRanksAndUsesTheWholeLevelAsDenominator() {
        var root = archive("app.jar", EntryMetrics.ZERO,
                resource("maps", 10, 100), resource("images", 30, 50));
        var level = Inspection.start(root);

        var matches = level.matching("  ASSETS/Map  ");
        assertEquals(1, matches.size());
        assertEquals(1, matches.getFirst().rank());
        assertEquals("25.0%", matches.getFirst().share());
        assertEquals(2, level.rowCount());
        assertTrue(level.matching("missing").isEmpty());
    }

    @Test
    void changingMetricReordersEntriesWithoutChangingPreviousView() {
        var root = archive("app.jar", EntryMetrics.ZERO,
                resource("c", 2, 20), resource("b", 5, 10), resource("a", 5, 10));
        var compressed = Inspection.start(root);
        var expanded = compressed.withMetric(SizeMetric.UNCOMPRESSED);

        assertEquals(List.of("a", "b", "c"), names(compressed));
        assertEquals(List.of("c", "a", "b"), names(expanded));
        assertEquals(12, compressed.totalBytes());
        assertEquals(40, expanded.totalBytes());
    }

    @Test
    void drillDownUsesInternalSizesAndBackPreservesTheMetric() {
        var library = archive("lib.jar", new EntryMetrics(30, 60, 1), resource("large", 50, 900));
        var root = archive("app.jar", EntryMetrics.ZERO, library, resource("small", 20, 40));
        var level = Inspection.start(root).withMetric(SizeMetric.UNCOMPRESSED);

        var nested = level.enter(library);
        assertTrue(nested.insideArchive());
        assertEquals(900, nested.totalBytes());
        assertEquals("100.0%", nested.matching("").getFirst().share());

        var parent = nested.ancestor(0);
        assertSame(root, parent.current());
        assertFalse(parent.insideArchive());
        assertEquals(100, parent.totalBytes());
        assertEquals("60.0%", parent.matching("lib").getFirst().share());
        assertEquals(2, nested.trail().size());
    }

    @Test
    void zeroByteEntriesRemainSearchable() {
        var level = Inspection.start(archive("app.jar", EntryMetrics.ZERO, resource("empty", 0, 0)));
        assertEquals("—", level.matching("EMPTY").getFirst().share());
    }

    private static List<String> names(Inspection inspection) {
        return inspection.matching("").stream().map(row -> row.node().name()).toList();
    }
}
