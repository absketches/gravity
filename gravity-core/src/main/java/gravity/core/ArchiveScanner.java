package gravity.core;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.function.BooleanSupplier;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static gravity.core.ArchiveNode.Kind.ARCHIVE;

public final class ArchiveScanner {
    private static final int MAX_POM_BYTES = 64 * 1024;
    private static final int MAX_COORDINATES = 32;
    private static final int MAX_COORDINATE_LENGTH = 256;

    private ArchiveScanner() {}

    public static ArtifactReport scan(Path file) throws IOException {
        return scan(file, ScanOptions.DEFAULT, () -> false);
    }

    public static ArtifactReport scan(Path file, ScanOptions options, BooleanSupplier cancelled) throws IOException {
        long diskBytes = ArchiveReader.validatedFileSize(file);
        var scan = new ScanContext(options, cancelled);
        var root = readArchive(file, file.getFileName().toString(), 0, scan);
        var report = ArtifactReport.from(file, diskBytes, root, scan.warnings());
        scan.checkCancelled();
        return report;
    }

    private static ArchiveNode readArchive(Path file, String archivePath, int depth, ScanContext scan)
            throws IOException {
        var tree = new ArchiveTree();
        var coordinates = new ArrayList<String>();
        boolean complete = ArchiveReader.visitEntries(file, archivePath, scan, (zip, entry) -> {
            var node = ArchiveNode.entry(entry.getName(), EntryMetrics.from(entry));
            if (node.kind() == ARCHIVE) {
                node = readNestedArchive(zip, entry, node, depth, scan);
            } else if (isMavenMetadata(node) && coordinates.size() < MAX_COORDINATES) {
                readMavenCoordinates(zip, entry, scan).ifPresent(coordinates::add);
            }
            tree.add(node, scan);
        });

        var archive = ArchiveNode.archive(archivePath, tree.children(scan), coordinates, complete);
        if (archive.contents().compressed() > Files.size(file)) {
            scan.warn("Declared compressed sizes exceed the file size in " + archivePath);
        }
        return archive;
    }

    private static ArchiveNode readNestedArchive(ZipFile zip, ZipEntry entry, ArchiveNode container,
                                                 int depth, ScanContext scan) {
        if (!scan.canDescend(depth, container.path()) || !scan.canStream(entry)) {
            return container;
        }

        try (var nested = new TemporaryArchive()) {
            try (var output = Files.newOutputStream(nested.file())) {
                if (!ArchiveReader.copyVerifiedEntry(zip, entry, output, scan)) {
                    return container;
                }
            }
            var contents = readArchive(nested.file(), container.path(), depth + 1, scan);
            return contents.withOuterMetrics(container.metrics());
        } catch (IOException unreadable) {
            scan.warn("Could not read nested archive " + container.path());
            return container;
        }
    }

    private static boolean isMavenMetadata(ArchiveNode node) {
        return node.name().equals("pom.properties") && node.path().startsWith("META-INF/maven/");
    }

    private static Optional<String> readMavenCoordinates(ZipFile zip, ZipEntry entry, ScanContext scan) {
        if (!scan.canStream(entry)) {
            return Optional.empty();
        }
        if (entry.getSize() > MAX_POM_BYTES) {
            scan.warn("Maven metadata exceeds 64 KiB in " + entry.getName());
            return Optional.empty();
        }

        var data = new ByteArrayOutputStream((int) entry.getSize());
        try {
            if (!ArchiveReader.copyVerifiedEntry(zip, entry, data, scan)) {
                return Optional.empty();
            }
            var properties = new Properties();
            properties.load(new ByteArrayInputStream(data.toByteArray()));
            return coordinatesOf(properties);
        } catch (IOException | IllegalArgumentException invalid) {
            scan.warn("Invalid Maven metadata in " + entry.getName());
            return Optional.empty();
        }
    }

    private static Optional<String> coordinatesOf(Properties properties) {
        String group = properties.getProperty("groupId");
        String artifact = properties.getProperty("artifactId");
        String version = properties.getProperty("version");
        if (group == null || artifact == null || version == null) {
            return Optional.empty();
        }
        String value = String.join(":", group, artifact, version);
        return Optional.of(value.substring(0, Math.min(MAX_COORDINATE_LENGTH, value.length())));
    }
}
