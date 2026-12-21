package gravity.core;

import java.util.List;
import java.util.Locale;

/** ZIP names are case-sensitive text. Only file extension checks ignore case. */
final class ArchivePaths {
    private static final List<String> CLASS_ROOTS = List.of("BOOT-INF/classes/", "WEB-INF/classes/");

    private ArchivePaths() {}

    static boolean isArchive(String path) {
        String name = path.toLowerCase(Locale.ROOT);
        return name.endsWith(".jar") || name.endsWith(".war") || name.endsWith(".ear");
    }

    static String fileName(String path) {
        return path.substring(path.lastIndexOf('/') + 1);
    }

    static String logicalPath(String path) {
        for (String root : CLASS_ROOTS) {
            if (path.startsWith(root)) {
                return path.substring(root.length());
            }
        }
        return path;
    }
}
