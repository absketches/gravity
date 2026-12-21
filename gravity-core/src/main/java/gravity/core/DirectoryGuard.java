package gravity.core;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Path;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;

/** ZipFile allocates the central directory before the scanner can enforce its entry limit. */
final class DirectoryGuard {
    private static final long MAX_DIRECTORY_BYTES = 32L << 20;
    private static final int MAX_COMMENT_BYTES = 0xffff;
    private static final long ZIP64_SIZE_MARKER = 0xffff_ffffL;
    private static final int LOCATOR_SIGNATURE = 0x07064b50;
    private static final int LOCATOR_LENGTH = 20;
    private static final int LOCATOR_OFFSET = 8;
    private static final int ZIP64_END_SIGNATURE = 0x06064b50;
    private static final int ZIP64_END_LENGTH = 56;
    private static final int ZIP64_DIRECTORY_SIZE = 40;

    private DirectoryGuard() {}

    static boolean withinBudget(Path path) throws IOException {
        try (var file = new RandomAccessFile(path.toFile(), "r")) {
            long fileBytes = file.length();
            int tailLength = (int) Math.min(fileBytes, MAX_COMMENT_BYTES + ZipFile.ENDHDR + LOCATOR_LENGTH);
            var tail = readAt(file, fileBytes - tailLength, tailLength);
            int endRecord = findEndRecord(tail);
            long declaredSize = Integer.toUnsignedLong(tail.getInt(endRecord + ZipFile.ENDSIZ));
            if (declaredSize > MAX_DIRECTORY_BYTES && declaredSize != ZIP64_SIZE_MARKER) {
                return false;
            }
            long directoryBytes = zip64DirectorySize(file, tail, endRecord - LOCATOR_LENGTH, declaredSize);
            return directoryBytes >= 0 && directoryBytes <= MAX_DIRECTORY_BYTES;
        }
    }

    private static int findEndRecord(ByteBuffer tail) throws ZipException {
        int lastPossibleEnd = tail.limit() - ZipFile.ENDHDR;
        for (int offset = lastPossibleEnd; offset >= 0; offset--) {
            if (tail.getInt(offset) == ZipFile.ENDSIG
                    && Short.toUnsignedInt(tail.getShort(offset + ZipFile.ENDCOM)) == lastPossibleEnd - offset) {
                return offset;
            }
        }
        throw new ZipException("Missing ZIP end record");
    }

    private static long zip64DirectorySize(RandomAccessFile file, ByteBuffer tail, int locator, long fallback)
            throws IOException {
        if (locator < 0 || tail.getInt(locator) != LOCATOR_SIGNATURE) {
            return fallback;
        }
        long offset = tail.getLong(locator + LOCATOR_OFFSET);
        if (offset < 0 || offset > file.length() - ZIP64_END_LENGTH) {
            return fallback;
        }
        var endRecord = readAt(file, offset, ZIP64_END_LENGTH);
        if (endRecord.getInt(0) != ZIP64_END_SIGNATURE) {
            return fallback;
        }
        return endRecord.getLong(ZIP64_DIRECTORY_SIZE);
    }

    private static ByteBuffer readAt(RandomAccessFile file, long offset, int size) throws IOException {
        file.seek(offset);
        byte[] bytes = new byte[size];
        file.readFully(bytes);
        return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
    }
}
