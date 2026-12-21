package gravity.desktop;

import gravity.core.ArchiveNode;
import gravity.core.SizeMetric;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** An immutable level in the explorer. Filtering preserves the level's ranking and denominator. */
final class Inspection {
    private final List<ArchiveNode> trail;
    private final SizeMetric metric;
    private volatile List<EntryRow> rankedRows;

    private Inspection(List<ArchiveNode> trail, SizeMetric metric) {
        this.trail = List.copyOf(trail);
        this.metric = metric;
    }

    static Inspection start(ArchiveNode root) {
        return new Inspection(List.of(root), SizeMetric.COMPRESSED);
    }

    Inspection withMetric(SizeMetric next) {
        return next == metric ? this : new Inspection(trail, next);
    }

    Inspection enter(ArchiveNode child) {
        var path = new ArrayList<>(trail);
        path.add(child);
        return new Inspection(path, metric);
    }

    Inspection ancestor(int level) {
        return new Inspection(trail.subList(0, level + 1), metric);
    }

    List<ArchiveNode> trail() {
        return trail;
    }

    ArchiveNode current() {
        return trail.getLast();
    }

    boolean insideArchive() {
        return trail.stream().skip(1).anyMatch(node -> node.kind() == ArchiveNode.Kind.ARCHIVE);
    }

    SizeMetric metric() {
        return metric;
    }

    long totalBytes() {
        return metric.bytes(current().contents());
    }

    int rowCount() {
        return current().children().size();
    }

    List<EntryRow> matching(String search) {
        // A cancelled search may be replaced before its worker exits. Only cache a complete ranking.
        List<EntryRow> rows = rankedRows;
        if (rows == null) {
            rows = rankChildren(current(), metric);
            rankedRows = rows;
        }
        String query = search.strip().toLowerCase(Locale.ROOT);
        if (query.isEmpty()) {
            return rows;
        }
        return rows.stream().filter(row -> matches(row.node(), query)).toList();
    }

    private static boolean matches(ArchiveNode node, String query) {
        TableRows.checkCancelled();
        return node.name().toLowerCase(Locale.ROOT).contains(query)
                || node.path().toLowerCase(Locale.ROOT).contains(query);
    }

    private static List<EntryRow> rankChildren(ArchiveNode parent, SizeMetric metric) {
        long total = metric.bytes(parent.contents());
        var largestFirst = Comparator.comparingLong((ArchiveNode node) -> metric.bytes(node.metrics()))
                .reversed()
                .thenComparing(ArchiveNode::name);
        var ordered = parent.children().stream().sorted(TableRows.interruptible(largestFirst)).toList();
        var ranked = new ArrayList<EntryRow>(ordered.size());
        for (ArchiveNode node : ordered) {
            TableRows.checkCancelled();
            int rank = ranked.size();
            ranked.add(new EntryRow(node, metric.bytes(node.metrics()), total, rank));
        }
        return List.copyOf(ranked);
    }
}
