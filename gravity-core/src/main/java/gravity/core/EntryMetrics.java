package gravity.core;

import java.util.zip.ZipEntry;

/** Known byte totals and physical non-directory entry count, within one ZIP. */
public record EntryMetrics(long compressed, long uncompressed, int entries) {
    public static final EntryMetrics ZERO = new EntryMetrics(0, 0, 0);

    public EntryMetrics {
        if (compressed < 0 || uncompressed < 0 || entries < 0) {
            throw new IllegalArgumentException("Negative entry metrics");
        }
    }

    static EntryMetrics from(ZipEntry entry) {
        return new EntryMetrics(entry.getCompressedSize(), entry.getSize(), 1);
    }

    public EntryMetrics plus(EntryMetrics other) {
        return new EntryMetrics(Math.addExact(compressed, other.compressed),
                Math.addExact(uncompressed, other.uncompressed),
                Math.addExact(entries, other.entries));
    }
}
