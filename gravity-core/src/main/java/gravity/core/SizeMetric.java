package gravity.core;

public enum SizeMetric {
    COMPRESSED, UNCOMPRESSED;

    public long bytes(EntryMetrics metrics) {
        return switch (this) {
            case COMPRESSED -> metrics.compressed();
            case UNCOMPRESSED -> metrics.uncompressed();
        };
    }
}
