package gravity.desktop;

import gravity.core.EntryMetrics;

import java.util.List;
import java.util.Locale;
import java.util.OptionalLong;

final class Format {
    private static final List<String> UNITS = List.of("B", "KiB", "MiB", "GiB", "TiB", "PiB", "EiB");

    private Format() {}

    static String exactSize(long bytes) {
        int unit = 0;
        while (bytes >= 1024 && bytes % 1024 == 0) {
            bytes /= 1024;
            unit++;
        }
        return bytes + " " + UNITS.get(unit);
    }

    static String size(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        double value = bytes;
        int unit = 0;
        while (value >= 1024) {
            value /= 1024;
            unit++;
        }
        return String.format(Locale.ROOT, value < 10 ? "%.2f %s" : "%.1f %s", value, UNITS.get(unit));
    }

    static String delta(long bytes) {
        if (bytes == 0) {
            return "0 B";
        }
        return (bytes > 0 ? "+" : "−") + size(Math.abs(bytes));
    }

    static String delta(OptionalLong bytes) {
        return bytes.isPresent() ? delta(bytes.getAsLong()) : "—";
    }

    static String exactDelta(OptionalLong bytes) {
        if (bytes.isEmpty()) {
            return "Unknown";
        }
        long value = bytes.getAsLong();
        return (value >= 0 ? "+" : "") + byteCount(value);
    }

    static String byteCount(long bytes) {
        return count(bytes) + (Math.abs(bytes) == 1 ? " byte" : " bytes");
    }

    static String entryCount(int entries) {
        return count(entries) + (entries == 1 ? " entry" : " entries");
    }

    static String entrySizes(EntryMetrics metrics) {
        return "Compressed      " + byteCount(metrics.compressed()) + "\n"
                + "Uncompressed      " + byteCount(metrics.uncompressed());
    }

    static String share(long bytes, long total) {
        if (total == 0) {
            return "—";
        }
        double percent = 100.0 * bytes / total;
        if (percent > 0 && percent < 0.1) {
            return "<0.1%";
        }
        return String.format(Locale.ROOT, "%.1f%%", percent);
    }

    static String count(long value) {
        return String.format(Locale.ROOT, "%,d", value);
    }
}
