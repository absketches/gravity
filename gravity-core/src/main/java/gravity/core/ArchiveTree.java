package gravity.core;

import gravity.core.ArchiveNode.Kind;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;

import static gravity.core.ArchiveNode.Kind.ARCHIVE;
import static gravity.core.ArchiveNode.Kind.CLASS;
import static gravity.core.ArchiveNode.Kind.DIRECTORY;
import static gravity.core.ArchiveNode.Kind.PACKAGE;

/** A single ZIP's path tree. Folders merge by kind and name. Duplicate files stay distinct. */
final class ArchiveTree {
    private static final int MAX_SEGMENTS = 32;

    private record Folder(String name, Kind kind) {}
    private static final Folder DEFAULT_PACKAGE = new Folder("(default package)", PACKAGE);

    private final Map<Folder, ArchiveTree> folders = new LinkedHashMap<>();
    private final List<ArchiveNode> files = new ArrayList<>();

    void add(ArchiveNode entry, ScanContext scan) {
        if (entry.kind() == ARCHIVE) {
            files.add(entry); // Bundled archives appear at the top level.
            return;
        }

        String path = ArchivePaths.logicalPath(entry.path());
        int lastSlash = path.lastIndexOf('/');
        Kind folderKind = entry.kind() == CLASS ? PACKAGE : DIRECTORY;
        ArchiveTree parent = this;
        if (lastSlash >= 0) {
            // Treat paths as ZIP text, including empty components and "..".
            String[] segments = path.substring(0, lastSlash).split("/", MAX_SEGMENTS);
            for (String segment : segments) {
                String name = segment.isEmpty() ? "/" : segment;
                parent = parent.childFolder(new Folder(name, folderKind), scan);
            }
        } else if (folderKind == PACKAGE) {
            parent = childFolder(DEFAULT_PACKAGE, scan);
        }
        parent.files.add(entry);
    }

    private ArchiveTree childFolder(Folder folder, ScanContext scan) {
        return folders.computeIfAbsent(folder, _ -> {
            scan.recordFolder();
            return new ArchiveTree();
        });
    }

    List<ArchiveNode> children(ScanContext scan) {
        scan.checkCancelled();
        var children = new ArrayList<>(files);
        folders.forEach((folder, subtree) -> children.add(collapseFolders(folder, subtree, scan)));
        return List.copyOf(children);
    }

    private static ArchiveNode collapseFolders(Folder folder, ArchiveTree subtree, ScanContext scan) {
        var label = new StringJoiner(folder.kind() == PACKAGE ? "." : "/").add(folder.name());
        while (subtree.files.isEmpty() && subtree.folders.size() == 1) {
            var onlyChild = subtree.folders.entrySet().iterator().next();
            label.add(onlyChild.getKey().name());
            subtree = onlyChild.getValue();
        }
        return ArchiveNode.folder(label.toString(), folder.kind(), subtree.children(scan));
    }
}
