package gravity.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

final class ZipFixtures {
    private ZipFixtures() {}

    record Entry(String name, byte[] contents) {}

    static Entry entry(String path, int size) {
        return new Entry(path, new byte[size]);
    }

    static Entry entry(String path, String text) {
        return new Entry(path, text.getBytes(StandardCharsets.UTF_8));
    }

    static byte[] repeated(String first, String second) throws IOException {
        return repeated(first, Deflater.DEFAULT_COMPRESSION, second, Deflater.DEFAULT_COMPRESSION);
    }

    static byte[] repeated(String first, int firstLevel, String second, int secondLevel) throws IOException {
        var bytes = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(bytes)) {
            zip.setLevel(firstLevel);
            write(zip, entry("A", first));
            zip.setLevel(secondLevel);
            write(zip, entry("B", second));
        }
        // ZipOutputStream rejects duplicate names, so rename A in both headers.
        byte[] data = bytes.toByteArray();
        data[ZipFile.LOCHDR] = 'B';
        centralDirectory(data).put(ZipFile.CENHDR, (byte) 'B');
        return data;
    }

    static byte[] zip(Entry... entries) throws IOException {
        return zip(Deflater.DEFAULT_COMPRESSION, entries);
    }

    static byte[] zip(int level, Entry... entries) throws IOException {
        var bytes = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(bytes)) {
            zip.setLevel(level);
            for (var entry : entries) {
                write(zip, entry);
            }
        }
        return bytes.toByteArray();
    }

    private static void write(ZipOutputStream zip, Entry entry) throws IOException {
        zip.putNextEntry(new ZipEntry(entry.name()));
        zip.write(entry.contents());
        zip.closeEntry();
    }

    static void corruptFirstChecksum(byte[] data) {
        var directory = centralDirectory(data);
        directory.putInt(ZipFile.CENCRC, directory.getInt(ZipFile.CENCRC) ^ 1);
    }

    static ByteBuffer centralDirectory(byte[] data) {
        var buffer = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        int start = buffer.getInt(data.length - ZipFile.ENDHDR + ZipFile.ENDOFF);
        return buffer.position(start).slice().order(ByteOrder.LITTLE_ENDIAN);
    }
}
