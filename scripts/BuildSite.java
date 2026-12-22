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
    private static final String MAP_PREVIEW = "<p>Gravity v1.0.0 shows file sizes on hover. "
            + "The size scale and linked highlighting shown in the demo are coming in the next release.</p>";
    private static final Pattern ASSET = Pattern.compile("(?:href|src|poster)=\"([^\"]+\\.(?:png|svg|css|mp4))\"");
    private static final Pattern DOWNLOAD = Pattern.compile("\\{\\{download:([A-Za-z0-9.-]+)}}");

    public static void main(String[] args) throws IOException {
        if (args.length > 1) {
            throw new IllegalArgumentException("Usage: java scripts/BuildSite.java [release.txt]");
        }

        List<String> release = args.length == 1 ? Files.readAllLines(Path.of(args[0])) : List.of();
        String downloads = args.length == 1 ? renderDownloads(release) : "";
        // A manual Pages update can precede the desktop release that ships the new map.
        String preview = !release.isEmpty() && release.getFirst().equals("v1.0.0") ? MAP_PREVIEW : "";
        copyAssets();
        writePage("index.html", downloads, preview);
        writePage("documentation.html", "", preview);
        writePage("install.html", downloads, preview);
    }

    private static void copyAssets() throws IOException {
        Files.createDirectories(OUTPUT.resolve("icons"));
        for (String file : List.of("gravity.css", "icons/macos.svg", "icons/windows.svg", "icons/linux.svg")) {
            Files.copy(SOURCE.resolve(file), OUTPUT.resolve(file), REPLACE_EXISTING);
        }
        for (String file : List.of("packaging/gravity-256.png", "assets/inspection.png", "assets/inside-a-jar.mp4",
                "assets/petclinic.png", "assets/comparison.png", "assets/duplicates.png")) {
            Path asset = Path.of(file);
            Files.copy(asset, OUTPUT.resolve(asset.getFileName()), REPLACE_EXISTING);
        }
    }

    private static void writePage(String filename, String downloads, String preview) throws IOException {
        Path source = SOURCE.resolve(filename);
        String page = Files.readString(source);
        checkAssets(source, page);

        // The source pages share the README screenshots and app icon. Pages serves its own copies.
        page = page.replace("../assets/", "").replace("../packaging/", "")
                .replace("<!-- map preview -->", preview);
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
