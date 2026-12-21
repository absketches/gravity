package gravity.core;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Physical ZIP entries, including nested containers. Hashing is opt-in. */
public record ContentIndex(Path file, long diskBytes, Scope root, List<String> warnings) {
    public ContentIndex {
        warnings = List.copyOf(warnings);
    }

    /** Completeness refers to directory enumeration. A listed entry may still lack a verified digest. */
    public record Scope(List<Entry> entries, boolean complete) {
        static final Scope EMPTY = new Scope(List.of(), true);
        static final Scope UNKNOWN = new Scope(List.of(), false);

        public Scope {
            entries = List.copyOf(entries);
        }

        public Stream<Entry> allEntries() {
            return entries.stream().mapMulti(Scope::visitEntryAndChildren);
        }

        private static void visitEntryAndChildren(Entry entry, Consumer<Entry> visitor) {
            visitor.accept(entry);
            for (Entry child : entry.contents().entries()) {
                visitEntryAndChildren(child, visitor);
            }
        }
    }

    /** ZIP boundaries are independent of the display separator, which may occur in real file names. */
    public record Location(Optional<Location> parent, String path, int occurrence) {
        public String fileName() {
            return ArchivePaths.fileName(path);
        }

        public String logicalPath() {
            return ArchivePaths.logicalPath(path);
        }

        public String displayPath() {
            // Reserve !/ for archive boundaries and [n] for repeated names.
            String name = path.replace("%", "%25").replace("!", "%21")
                    .replace("[", "%5B").replace("]", "%5D");
            if (occurrence > 1) {
                name += " [" + occurrence + "]";
            }
            if (parent.isEmpty()) {
                return name;
            }
            return parent.get().displayPath() + "!/" + name;
        }
    }

    public record Entry(Location location, EntryMetrics metrics, Optional<String> sha256, Scope contents) {}

    public static ContentIndex read(Path file) throws IOException {
        return read(file, ScanOptions.DEFAULT, () -> false);
    }

    public static ContentIndex read(Path file, ScanOptions options, BooleanSupplier cancelled) throws IOException {
        long diskBytes = ArchiveReader.validatedFileSize(file);
        var scan = new ScanContext(options, cancelled);
        try (var hashOnly = new DigestOutputStream(OutputStream.nullOutputStream(), newSha256())) {
            Scope root = readScope(file, Optional.empty(), 0, scan, hashOnly);
            scan.checkCancelled();
            return new ContentIndex(file, diskBytes, root, scan.warnings());
        }
    }

    private static Scope readScope(Path file, Optional<Location> parent, int depth, ScanContext scan,
                                   DigestOutputStream hashOnly) throws IOException {
        var entries = new ArrayList<Entry>();
        var occurrences = new HashMap<String, Integer>();
        String archivePath = parent.map(Location::path).orElseGet(() -> file.getFileName().toString());
        boolean complete = ArchiveReader.visitEntries(file, archivePath, scan, (zip, entry) -> {
            int occurrence = occurrences.merge(entry.getName(), 1, Integer::sum);
            var location = new Location(parent, entry.getName(), occurrence);
            entries.add(indexEntry(zip, entry, location, depth, scan, hashOnly));
        });
        return new Scope(entries, complete);
    }

    private static Entry indexEntry(ZipFile zip, ZipEntry entry, Location location, int depth,
                                    ScanContext scan, DigestOutputStream hashOnly) {
        var metrics = EntryMetrics.from(entry);
        boolean archive = ArchivePaths.isArchive(entry.getName());
        Scope contents = archive ? Scope.UNKNOWN : Scope.EMPTY;
        if (!scan.canStream(entry)) {
            return new Entry(location, metrics, Optional.empty(), contents);
        }

        Optional<String> hash = Optional.empty();
        try {
            if (!archive || !scan.canDescend(depth, location.displayPath())) {
                hash = hashEntry(zip, entry, hashOnly, scan);
                return new Entry(location, metrics, hash, contents);
            }

            try (var nested = new TemporaryArchive()) {
                // Finish the container hash before reusing the digest for its children.
                var digest = hashOnly.getMessageDigest();
                try (var output = new DigestOutputStream(Files.newOutputStream(nested.file()), digest)) {
                    hash = hashEntry(zip, entry, output, scan);
                }
                if (hash.isPresent()) {
                    contents = readScope(nested.file(), Optional.of(location), depth + 1, scan, hashOnly);
                }
            }
        } catch (IOException unreadable) {
            String message = hash.isPresent() ? "Could not inspect nested archive " : "Could not verify ";
            scan.warn(message + location.displayPath());
        }
        return new Entry(location, metrics, hash, contents);
    }

    private static Optional<String> hashEntry(ZipFile zip, ZipEntry entry, DigestOutputStream output,
                                              ScanContext scan) throws IOException {
        // A failed entry can leave a partial digest behind.
        MessageDigest digest = output.getMessageDigest();
        digest.reset();
        if (!ArchiveReader.copyVerifiedEntry(zip, entry, output, scan)) {
            return Optional.empty();
        }
        return Optional.of(HexFormat.of().formatHex(digest.digest()));
    }

    private static MessageDigest newSha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException("SHA-256 is required by the Java runtime", missing);
        }
    }
}
