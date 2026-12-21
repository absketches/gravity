import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Comparator;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Entry point for the desktop Maven profile. Executed by the JDK's source-file launcher. */
final class DesktopBuild {
    static final String VERSION = System.getProperty("gravity.version");
    static final String MAIN = "gravity.desktop/gravity.desktop.GravityApp";
    static final String NATIVE_ACCESS = "--enable-native-access=javafx.graphics";
    static final Path OUTPUT = Path.of("target").toAbsolutePath();
    private static final Path DESKTOP = Path.of("gravity-desktop/target");

    private DesktopBuild() {}

    public static void main(String[] args) throws Exception {
        if (args.length != 1) {
            throw new IllegalArgumentException("Expected one desktop build task");
        }
        NativePackage.verifyTarget(System.getProperty("gravity.target", ""));
        switch (args[0]) {
            case "run" -> launch(System.getProperty("gravity.file", ""));
            case "image" -> NativePackage.buildImage();
            case "smoke" -> buildVerifiedImage();
            case "release" -> {
                buildVerifiedImage();
                NativePackage.buildInstallers();
            }
            default -> throw new IllegalArgumentException("Expected run, image, smoke or release");
        }
    }

    static Path javafxJar(String module) {
        String version = System.getProperty("gravity.javafx");
        return DESKTOP.resolve("modules/javafx-" + module + "-" + version + "-" + NativePackage.CLASSIFIER + ".jar");
    }

    static String modulePath() {
        return String.join(File.pathSeparator,
                javafxJar("base").toString(), javafxJar("graphics").toString(), javafxJar("controls").toString(),
                "gravity-core/target/gravity-core-" + VERSION + ".jar",
                "gravity-desktop/target/gravity-desktop-" + VERSION + ".jar");
    }

    private static void launch(String archive) throws IOException, InterruptedException {
        var launcher = new ProcessBuilder(tool("java"), NATIVE_ACCESS, "--module-path", modulePath(), "-m", MAIN);
        if (!archive.isBlank()) {
            launcher.command().add(archive);
        }
        execute(launcher.inheritIO(), 0);
    }

    private static void buildVerifiedImage() throws IOException, InterruptedException {
        NativePackage.buildImage();
        Path diagnostics = Files.createDirectories(OUTPUT.resolve("diagnostics"));
        try {
            verifyLaunch(diagnostics.resolve("launch.log"));
        } catch (IOException failure) {
            if (NativePackage.TARGET.equals("macos-x64")) {
                compareSoftwareRendering(diagnostics, failure);
            }
            throw failure;
        }
        System.out.println("Packaged app rendered both fixture entries on " + NativePackage.TARGET);
    }

    // Keep the original failure even if the same image works with software rendering.
    private static void compareSoftwareRendering(Path diagnostics, IOException original) throws InterruptedException {
        System.err.println("Intel Mac launch failed. Checking the same app with software rendering.");
        try {
            verifyLaunch(diagnostics.resolve("launch-software.log"), "-Dprism.order=sw");
            System.err.println("Software rendering passed. The default launch still failed.");
        } catch (IOException failure) {
            original.addSuppressed(failure);
        }
    }

    private static void verifyLaunch(Path log, String... options) throws IOException, InterruptedException {
        try (var work = new Workspace()) {
            Path fixture = work.path.resolve("smoke.jar");
            writeSmokeFixture(fixture);
            launchProbe(fixture, log, options);

            Path failure = work.path.resolve("failed");
            if (Files.exists(failure)) {
                throw new IOException("Uncaught exception in packaged app on " + Files.readString(failure));
            }
            if (!Files.isRegularFile(work.path.resolve("verified"))) {
                throw new IOException("The launcher exited before the fixture was rendered");
            }
        } catch (IOException failure) {
            if (Files.isRegularFile(log)) {
                Files.writeString(log, "\nLaunch failed: " + failure.getMessage() + "\n", StandardOpenOption.APPEND);
            }
            throw failure;
        } finally {
            if (Files.isRegularFile(log)) {
                Files.copy(log, System.out);
            }
        }
    }

    private static void launchProbe(Path fixture, Path log, String... options) throws IOException, InterruptedException {
        var launcher = new ProcessBuilder(NativePackage.launcher().toString(), fixture.toString());
        launcher.redirectErrorStream(true).redirectOutput(log.toFile());

        // Only the packaged test process sees the preloader.
        var environment = launcher.environment();
        environment.remove("JAVA_HOME");
        Path tests = DESKTOP.resolve("test-classes").toAbsolutePath();
        String vmOptions = "\"-Djava.class.path=" + tests
                + "\" -Djavafx.preloader=gravity.packaging.LaunchProbe"
                + " \"-XX:ErrorFile=" + log.resolveSibling("hs_err_pid%p.log") + "\"";
        if (NativePackage.TARGET.startsWith("macos-")) {
            environment.put("OBJC_PRINT_EXCEPTIONS", "YES");
            vmOptions += " -Dprism.verbose=true -Djavafx.verbose=true";
        }
        environment.put("JAVA_TOOL_OPTIONS", vmOptions + " " + String.join(" ", options));
        execute(launcher, 45);
    }

    private static void writeSmokeFixture(Path fixture) throws IOException {
        try (var jar = new ZipOutputStream(Files.newOutputStream(fixture))) {
            jar.putNextEntry(new ZipEntry("example/Main.class"));
            jar.write(new byte[1024]);
            jar.closeEntry();
            jar.putNextEntry(new ZipEntry("assets/logo.png"));
            jar.write(new byte[20]);
            jar.closeEntry();
        }
    }

    static String tool(String name) {
        String suffix = File.separatorChar == '\\' ? ".exe" : "";
        return Path.of(System.getProperty("java.home"), "bin", name + suffix).toString();
    }

    static void run(String... command) throws IOException, InterruptedException {
        execute(new ProcessBuilder(command).inheritIO(), 0);
    }

    private static void execute(ProcessBuilder command, int timeoutSeconds) throws IOException, InterruptedException {
        String executable = command.command().getFirst();
        var process = command.start();
        try {
            if (timeoutSeconds > 0 && !process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                throw new IOException(executable + " timed out after " + timeoutSeconds + "s");
            }
            int status = process.waitFor();
            if (status != 0) {
                throw new IOException(executable + " exited with status " + status);
            }
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly().waitFor();
            }
        }
    }

    static final class Workspace implements AutoCloseable {
        final Path path;

        Workspace() throws IOException {
            Files.createDirectories(OUTPUT);
            path = Files.createTempDirectory(OUTPUT, "build-");
        }

        @Override
        public void close() throws IOException {
            try (var paths = Files.walk(path)) {
                for (Path file : paths.sorted(Comparator.reverseOrder()).toList()) {
                    Files.delete(file);
                }
            }
        }
    }
}
