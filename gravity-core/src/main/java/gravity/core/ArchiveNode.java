package gravity.core;

import java.util.List;
import java.util.Locale;

/**
 * Metrics are the bytes attributed to this node in its parent. Contents are the
 * total of the immediate children. They can differ at an archive boundary.
 * A complete directory can be empty even when another archive raised a warning.
 */
public record ArchiveNode(String name, String path, Kind kind, EntryMetrics metrics,
                          EntryMetrics contents, List<ArchiveNode> children, List<String> coordinates,
                          boolean directoryComplete) {
    public enum Kind {
        ARCHIVE, PACKAGE, DIRECTORY, CLASS, RESOURCE;

        static Kind forEntry(String name) {
            if (ArchivePaths.isArchive(name)) {
                return ARCHIVE;
            }
            return name.toLowerCase(Locale.ROOT).endsWith(".class") ? CLASS : RESOURCE;
        }
    }

    public ArchiveNode {
        children = List.copyOf(children);
        coordinates = List.copyOf(coordinates);
    }

    public ArchiveNode(String name, String path, Kind kind, EntryMetrics metrics, EntryMetrics contents,
                       List<ArchiveNode> children, List<String> coordinates) {
        this(name, path, kind, metrics, contents, children, coordinates, true);
    }

    static ArchiveNode entry(String path, EntryMetrics metrics) {
        String name = ArchivePaths.fileName(path);
        Kind kind = Kind.forEntry(name);
        return new ArchiveNode(name, path, kind, metrics, EntryMetrics.ZERO,
                List.of(), List.of(), kind != Kind.ARCHIVE);
    }

    static ArchiveNode archive(String path, List<ArchiveNode> children, List<String> coordinates, boolean complete) {
        EntryMetrics total = totalOf(children);
        return new ArchiveNode(ArchivePaths.fileName(path), path, Kind.ARCHIVE,
                total, total, children, coordinates, complete);
    }

    static ArchiveNode folder(String name, Kind kind, List<ArchiveNode> children) {
        EntryMetrics total = totalOf(children);
        return new ArchiveNode(name, "", kind, total, total, children, List.of());
    }

    ArchiveNode withOuterMetrics(EntryMetrics outer) {
        return new ArchiveNode(name, path, kind, outer, contents, children, coordinates, directoryComplete);
    }

    public boolean expandable() {
        return !children.isEmpty() || (kind == Kind.ARCHIVE && directoryComplete);
    }

    private static EntryMetrics totalOf(List<ArchiveNode> children) {
        return children.stream().map(ArchiveNode::metrics).reduce(EntryMetrics.ZERO, EntryMetrics::plus);
    }
}
