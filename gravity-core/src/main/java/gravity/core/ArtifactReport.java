package gravity.core;

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Locale;
import java.util.OptionalLong;

public record ArtifactReport(Path file, long diskBytes, ArchiveNode root, int classFiles,
                             int resources, int bundledJars, List<String> warnings) {
    public ArtifactReport {
        warnings = List.copyOf(warnings);
    }

    static ArtifactReport from(Path file, long diskBytes, ArchiveNode root, List<String> warnings) {
        // Count only entries that made it into the tree, excluding the top-level archive itself.
        int classFiles = 0;
        int resources = 0;
        int bundledJars = 0;
        var pending = new ArrayDeque<ArchiveNode>();
        pending.push(root);
        while (!pending.isEmpty()) {
            ArchiveNode parent = pending.pop();
            for (ArchiveNode child : parent.children()) {
                switch (child.kind()) {
                    case CLASS -> classFiles++;
                    case RESOURCE -> resources++;
                    case PACKAGE, DIRECTORY -> pending.push(child);
                    case ARCHIVE -> {
                        if (child.name().toLowerCase(Locale.ROOT).endsWith(".jar")) {
                            bundledJars++;
                        }
                        pending.push(child);
                    }
                }
            }
        }
        return new ArtifactReport(file, diskBytes, root, classFiles, resources, bundledJars, warnings);
    }

    public OptionalLong overhead() {
        long payload = root.contents().compressed();
        if (!warnings.isEmpty() || payload > diskBytes) {
            return OptionalLong.empty();
        }
        return OptionalLong.of(diskBytes - payload);
    }
}
