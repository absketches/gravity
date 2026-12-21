import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;

import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;

/** Packages the standalone HTML pages and adds verified downloads when a release is available. */
public final class BuildSite {
    private static final Path SOURCE = Path.of("site");
    private static final Path OUTPUT = Path.of("target/site");
    private static final String RELEASES = "https://github.com/absketches/gravity/releases/download/";
    private static final String DOWNLOADS_START = "<!-- downloads -->";
    private static final String DOWNLOADS_END = "<!-- /downloads -->";
    private static final Pattern ASSET = Pattern.compile("(?:href|src)=\"([^\"]+\\.(?:png|svg|css))\"");
    private static final Pattern DOWNLOAD = Pattern.compile("\\{\\{download:([A-Za-z0-9.-]+)}}");

    public static void main(String[] args) throws IOException {
        if (args.length > 1) {
            throw new IllegalArgumentException("Usage: java scripts/BuildSite.java [release.txt]");
        }

        String downloads = args.length == 1 ? renderDownloads(Files.readAllLines(Path.of(args[0]))) : "";
        copyAssets();
        writePage("index.html", downloads);
        writePage("documentation.html", "");
        writePage("install.html", downloads);
    }

    private static void copyAssets() throws IOException {
        Files.createDirectories(OUTPUT.resolve("icons"));
        for (String file : List.of("gravity.css", "icons/macos.svg", "icons/windows.svg", "icons/linux.svg")) {
            Files.copy(SOURCE.resolve(file), OUTPUT.resolve(file), REPLACE_EXISTING);
        }
        for (String file : List.of("packaging/gravity-256.png", "assets/inspection.png",
                "assets/comparison.png", "assets/duplicates.png")) {
            Path image = Path.of(file);
            Files.copy(image, OUTPUT.resolve(image.getFileName()), REPLACE_EXISTING);
        }
    }

    private static void writePage(String filename, String downloads) throws IOException {
        Path source = SOURCE.resolve(filename);
        String page = Files.readString(source);
        checkAssets(source, page);

        // The source pages share the README screenshots and app icon. Pages serves its own copies.
        page = page.replace("../assets/", "").replace("../packaging/", "");
        if (!downloads.isEmpty()) {
            page = insertDownloads(page, downloads, filename);
        }
        Path output = OUTPUT.resolve(filename);
        checkAssets(output, page);
        Files.writeString(output, page);
    }

    private static void checkAssets(Path file, String html) {
        if (!html.contains("rel=\"stylesheet\" href=\"gravity.css\"")) {
            throw new IllegalStateException("Missing stylesheet link in " + file);
        }
        if (html.contains("{{")) {
            throw new IllegalStateException("Unresolved placeholder in " + file);
        }
        var assets = ASSET.matcher(html);
        while (assets.find()) {
            String path = assets.group(1);
            if (!Files.isRegularFile(file.resolveSibling(path))) {
                throw new IllegalStateException("Missing " + path + " referenced by " + file);
            }
        }
    }

    private static String insertDownloads(String page, String downloads, String filename) {
        int start = page.indexOf(DOWNLOADS_START);
        int end = page.indexOf(DOWNLOADS_END);
        if (start < 0 || end < start) {
            throw new IllegalStateException("Missing download section in " + filename);
        }
        return page.substring(0, start) + downloads.indent(6).strip() + page.substring(end + DOWNLOADS_END.length());
    }

    // The first line is the tag. The remaining lines name the uploads confirmed by GitHub.
    private static String renderDownloads(List<String> release) throws IOException {
        if (release.isEmpty() || !release.getFirst().matches("v[0-9]+\\.[0-9]+\\.[0-9]+")) {
            throw new IllegalArgumentException("Expected a published release tag such as v1.2.3");
        }
        String tag = release.getFirst();
        String packagePrefix = "gravity-" + tag.substring(1) + "-";
        String template = Files.readString(SOURCE.resolve("downloads.html.template")).replace("{{tag}}", tag);
        return DOWNLOAD.matcher(template).replaceAll(match -> {
            String suffix = match.group(1);
            String filename = suffix.equals("SHA256SUMS.txt") ? suffix : packagePrefix + suffix;
            if (!release.contains(filename)) {
                throw new IllegalArgumentException("Missing release asset: " + filename);
            }
            return RELEASES + tag + "/" + filename;
        });
    }
}
