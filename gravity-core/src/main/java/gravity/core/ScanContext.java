package gravity.core;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;

/** State owned by one scan. Nested archives share its limits and reuse its streaming buffer. */
final class ScanContext {
    private static final int MAX_WARNINGS = 30;
    private static final int MAX_NAME_LENGTH = 4_096;
    private static final int MAX_NAME_CHARS = 16_777_216;
    private static final int MAX_FOLDERS = 200_000;

    final byte[] readBuffer = new byte[16 * 1024];
    final CRC32 checksum = new CRC32();

    private final ScanOptions options;
    private final BooleanSupplier cancelled;
    private final long startedNanos = System.nanoTime();
    private final List<String> warnings = new ArrayList<>();
    private int entriesSeen;
    private int foldersCreated;
    private int totalNameChars;
    private long streamedBytes;
    private boolean stopped;

    ScanContext(ScanOptions options, BooleanSupplier cancelled) {
        this.options = options;
        this.cancelled = cancelled;
    }

    List<String> warnings() {
        return List.copyOf(warnings);
    }

    void checkCancelled() {
        checkCancelled(cancelled);
    }

    static void checkCancelled(BooleanSupplier cancelled) {
        if (cancelled.getAsBoolean() || Thread.currentThread().isInterrupted()) {
            throw new CancellationException();
        }
    }

    boolean canContinue() {
        checkCancelled();
        if (!stopped && System.nanoTime() - startedNanos >= options.timeout().toNanos()) {
            stop("Scan time limit reached.");
        }
        return !stopped;
    }

    boolean acceptEntry(ZipEntry entry) {
        if (entriesSeen >= options.maxEntries()) {
            stop("Entry count limit reached.");
            return false;
        }
        entriesSeen++;
        if (entry.isDirectory()) {
            return false;
        }

        String path = entry.getName();
        if (path.isEmpty() || path.length() > MAX_NAME_LENGTH || entry.getCompressedSize() < 0 || entry.getSize() < 0) {
            warn("Skipped an entry with an invalid name or unknown size.");
            return false;
        }

        totalNameChars += path.length();
        if (totalNameChars > MAX_NAME_CHARS || foldersCreated >= MAX_FOLDERS) {
            stop("Archive path memory limit reached.");
            return false;
        }

        // Even a full directory of entries this large must fit in a signed long.
        long maxSafeSize = Long.MAX_VALUE / options.maxEntries();
        if (entry.getCompressedSize() > maxSafeSize || entry.getSize() > maxSafeSize) {
            warn("Skipped implausible ZIP sizes for " + path);
            return false;
        }
        if (entry.getSize() > options.maxEntryBytes()) {
            warn("Entry byte limit exceeded. Only metadata was used for " + path);
        }
        return true;
    }

    boolean canStream(ZipEntry entry) {
        if (entry.getSize() > options.maxEntryBytes()) {
            return false;
        }
        // A later entry may fit even if this one does not. Keep reading the directory.
        if (entry.getSize() > remainingBytes()) {
            warn("Total decompression limit reached at " + entry.getName());
            return false;
        }
        return true;
    }

    boolean canDescend(int depth, String path) {
        if (depth >= options.maxDepth()) {
            warn("Nesting limit reached at " + path);
            return false;
        }
        return true;
    }

    void recordFolder() {
        foldersCreated++;
    }

    private long remainingBytes() {
        return options.maxStreamedBytes() - streamedBytes;
    }

    boolean countStreamedBytes(int bytes, String path) {
        if (bytes > remainingBytes()) {
            stop("Total decompression limit reached at " + path);
            return false;
        }
        streamedBytes += bytes;
        return true;
    }

    void warn(String message) {
        if (warnings.size() < MAX_WARNINGS) {
            warnings.add(message);
        } else if (warnings.size() == MAX_WARNINGS) {
            warnings.add("Further warnings omitted.");
        }
    }

    private void stop(String message) {
        // Keep the reason enumeration stopped even if individual warnings were capped.
        warnings.add(message);
        stopped = true;
    }
}
