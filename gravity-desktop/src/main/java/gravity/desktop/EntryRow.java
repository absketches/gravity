package gravity.desktop;

import gravity.core.ArchiveNode;

/** One child as displayed by both the table and the map. */
record EntryRow(ArchiveNode node, long bytes, long totalBytes, int rank) {
    String share() {
        return Format.share(bytes, totalBytes);
    }

    String description() {
        String path = node.path().isEmpty() ? node.name() : node.path();
        int entries = node.metrics().entries();
        return path + "\n" + Format.size(bytes) + "  ·  " + Format.count(bytes) + " bytes  ·  "
                + share() + "  ·  " + Format.entryCount(entries);
    }
}
