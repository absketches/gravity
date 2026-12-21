package gravity.core;

import java.time.Duration;

public record ScanOptions(int maxEntries, int maxDepth, long maxEntryBytes,
                          long maxStreamedBytes, Duration timeout) {
    public static final ScanOptions DEFAULT = new ScanOptions(
            100_000, 3, 128L << 20, 512L << 20, Duration.ofSeconds(30));

    /** Each side of a comparison gets a fresh budget, including any nested archives. */
    public static final ScanOptions COMPARISON = new ScanOptions(
            250_000, 3, 512L << 20, 2L << 30, Duration.ofMinutes(2));

    public ScanOptions {
        if (maxEntries < 1 || maxDepth < 0 || maxDepth > 16 || maxEntryBytes < 0
                || maxStreamedBytes < 0 || timeout.isNegative()) {
            throw new IllegalArgumentException("Invalid scan limits");
        }
        timeout.toNanos(); // Reject values outside the timer's range.
    }
}
