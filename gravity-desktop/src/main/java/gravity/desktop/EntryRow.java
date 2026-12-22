package gravity.desktop;

import gravity.core.ArchiveNode;

/** One child as displayed by both the table and the map. */
record EntryRow(ArchiveNode node, long bytes, long totalBytes, int rank) {
    String share() {
        return Format.share(bytes, totalBytes);
    }

    String path() {
        return node.path().isEmpty() ? node.name() : node.path();
    }

    String summary() {
        String size = bytes < 1024 ? Format.byteCount(bytes) : Format.size(bytes) + "  ·  " + Format.byteCount(bytes);
        return size + "  ·  " + share() + "  ·  " + Format.entryCount(node.metrics().entries());
    }

    String description() {
        return path() + "\n" + summary();
    }
}
