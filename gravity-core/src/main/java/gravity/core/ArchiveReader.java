package gravity.core;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.BiConsumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;

final class ArchiveReader {
    private ArchiveReader() {}

    static long validatedFileSize(Path file) throws IOException {
        if (!Files.isRegularFile(file) || !Files.isReadable(file)) {
            throw new IOException("Choose a readable local file.");
        }
        if (!ArchivePaths.isArchive(file.getFileName().toString())) {
            throw new IOException("Choose a JAR, WAR or EAR file.");
        }
        return Files.size(file);
    }

    /** Returns whether the directory was fully enumerated, independently of body read failures. */
    static boolean visitEntries(Path file, String archivePath, ScanContext scan,
                                BiConsumer<ZipFile, ZipEntry> visitor) throws IOException {
        if (!scan.canContinue()) {
            return false;
        }
        try {
            if (!DirectoryGuard.withinBudget(file)) {
                scan.warn("ZIP directory exceeds 32 MiB in " + archivePath);
                return false;
            }
            try (var zip = new ZipFile(file.toFile())) {
                return visitDirectory(zip, scan, visitor);
            }
        } catch (ZipException | IllegalArgumentException invalid) {
            throw new IOException("Invalid ZIP archive. Check that the file is complete and unencrypted.", invalid);
        }
    }

    private static boolean visitDirectory(ZipFile zip, ScanContext scan, BiConsumer<ZipFile, ZipEntry> visitor) {
        boolean complete = true;
        var entries = zip.entries();
        while (entries.hasMoreElements()) {
            if (!scan.canContinue()) {
                return false;
            }
            ZipEntry entry = entries.nextElement();
            if (scan.acceptEntry(entry)) {
                // Read this occurrence now. A later name lookup loses duplicate records.
                visitor.accept(zip, entry);
            } else if (!entry.isDirectory()) {
                complete = false;
            }
        }
        return complete;
    }

    /** Call after canStream, before opening a child ZIP. The stream and checksum belong to this entry only. */
    static boolean copyVerifiedEntry(ZipFile zip, ZipEntry entry, OutputStream output, ScanContext scan)
            throws IOException {
        byte[] buffer = scan.readBuffer;
        var checksum = scan.checksum;
        checksum.reset();
        long remaining = entry.getSize();
        try (var input = zip.getInputStream(entry)) {
            while (scan.canContinue()) {
                // Read at most one byte past the declared size to detect a forged length.
                int requested = (int) Math.min(buffer.length - 1, remaining) + 1;
                int bytesRead = input.read(buffer, 0, requested);
                if (bytesRead < 0) {
                    if (remaining != 0 || checksum.getValue() != entry.getCrc()) {
                        throw new ZipException("Size or checksum mismatch");
                    }
                    return true;
                }
                if (!scan.countStreamedBytes(bytesRead, entry.getName())) {
                    return false;
                }
                if (bytesRead > remaining) {
                    scan.warn("Streamed entry exceeds its declared size at " + entry.getName());
                    return false;
                }
                checksum.update(buffer, 0, bytesRead);
                output.write(buffer, 0, bytesRead);
                remaining -= bytesRead;
            }
        }
        return false;
    }
}
