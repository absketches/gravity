package gravity.core;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

final class TemporaryArchive implements AutoCloseable {
    private final Path file;

    TemporaryArchive() throws IOException {
        file = Files.createTempFile("gravity-", ".zip");
    }

    Path file() {
        return file;
    }

    @Override
    public void close() throws IOException {
        Files.deleteIfExists(file);
    }
}
