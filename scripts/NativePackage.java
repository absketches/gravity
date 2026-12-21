import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipFile;

import static java.nio.charset.StandardCharsets.US_ASCII;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;

/** Native packaging always runs on the target operating system and CPU. */
final class NativePackage {
    private static final String OS = switch (System.getProperty("os.name").split(" ")[0]) {
        case "Mac" -> "macos";
        case "Windows" -> "windows";
        case "Linux" -> "linux";
        default -> throw new IllegalStateException("Unsupported OS " + System.getProperty("os.name"));
    };
    private static final String ARCH = switch (System.getProperty("os.arch").toLowerCase(Locale.ROOT)) {
        case "amd64", "x86_64" -> "x64";
        case "arm64", "aarch64" -> "aarch64";
        default -> throw new IllegalStateException("Unsupported CPU " + System.getProperty("os.arch"));
    };
    static final String TARGET = OS + "-" + ARCH;
    static final String CLASSIFIER = switch (TARGET) {
        case "macos-x64" -> "mac";
        case "macos-aarch64" -> "mac-aarch64";
        case "windows-x64" -> "win";
        case "linux-x64" -> "linux";
        case "linux-aarch64" -> "linux-aarch64";
        default -> throw new IllegalStateException("Unsupported target " + TARGET);
    };
    private static final Path IMAGE = DesktopBuild.OUTPUT.resolve(OS.equals("macos") ? "Gravity.app" : "Gravity");
    private static final Path DIST = DesktopBuild.OUTPUT.resolve("dist");

    private static final int MACH_CPU_ARM64 = 0x0100000c;
    private static final int MACH_CPU_X86_64 = 0x01000007;
    private static final int PE_MACHINE_AMD64 = 0x8664;
    private static final int ELF_MACHINE_X86_64 = 62;
    private static final int ELF_MACHINE_AARCH64 = 183;

    private NativePackage() {}

    static Path launcher() {
        return IMAGE.resolve(switch (OS) {
            case "macos" -> "Contents/MacOS/Gravity";
            case "windows" -> "Gravity.exe";
            default -> "bin/Gravity";
        });
    }

    static void verifyTarget(String requested) throws IOException {
        if (!requested.isBlank() && !requested.equals(TARGET)) {
            throw new IllegalArgumentException("Expected " + requested + ", found " + TARGET);
        }

        // Verify the actual architecture in the Mach-O, PE or ELF header independently of the classifier.
        String library = switch (OS) {
            case "macos" -> "libglass.dylib";
            case "windows" -> "glass.dll";
            default -> "libglass.so";
        };
        try (var jar = new ZipFile(DesktopBuild.javafxJar("graphics").toFile())) {
            var entry = jar.getEntry(library);
            if (entry == null) {
                throw new IOException("Missing " + library + " in " + jar.getName());
            }
            try (var input = jar.getInputStream(entry)) {
                var header = ByteBuffer.wrap(input.readNBytes(4096)).order(ByteOrder.LITTLE_ENDIAN);
                if (!matchesArchitecture(header, TARGET)) {
                    throw new IOException("JavaFX Glass does not match " + TARGET);
                }
            }
        }
    }

    private static boolean matchesArchitecture(ByteBuffer header, String target) {
        if (header.remaining() < 64) {
            return false;
        }
        // Mach-O cputype is at byte 4. ELF e_machine is at byte 18.
        return switch (target) {
            case "macos-aarch64" -> header.getInt(4) == MACH_CPU_ARM64;
            case "macos-x64" -> header.getInt(4) == MACH_CPU_X86_64;
            case "linux-x64" -> header.getShort(18) == ELF_MACHINE_X86_64;
            case "linux-aarch64" -> header.getShort(18) == ELF_MACHINE_AARCH64;
            case "windows-x64" -> windowsMachineType(header) == PE_MACHINE_AMD64;
            default -> false;
        };
    }

    private static int windowsMachineType(ByteBuffer header) {
        // The DOS header points to a four-byte PE signature followed by the machine type.
        int signatureOffset = header.getInt(60);
        if (signatureOffset < 0 || signatureOffset > header.limit() - 6) {
            return -1;
        }
        return Short.toUnsignedInt(header.getShort(signatureOffset + 4));
    }

    static void buildImage() throws IOException, InterruptedException {
        try (var work = new DesktopBuild.Workspace()) {
            DesktopBuild.run(DesktopBuild.tool("jpackage"), "--type", "app-image", "--dest", work.path.toString(),
                    "--name", "Gravity", "--app-version", packageVersion(), "--vendor", "Gravity contributors",
                    "--module-path", DesktopBuild.modulePath(), "--module", DesktopBuild.MAIN,
                    "--icon", createIcon(work.path).toString(), "--java-options", DesktopBuild.NATIVE_ACCESS,
                    "--java-options", "-Djavafx.dnd.deserializeObjectGraph=false");

            Path app = work.path.resolve(IMAGE.getFileName());
            bundleRuntimeFiles(app);
            if (OS.equals("macos")) {
                signMacApplication(app);
            }
            if (Files.exists(IMAGE)) {
                Files.move(IMAGE, work.path.resolve("previous"));
            }
            Files.move(app, IMAGE);
        }
        System.out.println("Built " + TARGET + " at " + IMAGE);
    }

    private static void signMacApplication(Path app) throws IOException, InterruptedException {
        DesktopBuild.run("plutil", "-replace", "CFBundleShortVersionString", "-string",
                DesktopBuild.VERSION, app.resolve("Contents/Info.plist").toString());
        DesktopBuild.run("codesign", "--force", "--deep", "--sign", "-", app.toString());
        DesktopBuild.run("codesign", "--verify", "--deep", "--strict", app.toString());
    }

    private static String packageVersion() {
        String version = DesktopBuild.VERSION;
        if (!version.matches("(0|[1-9][0-9]{0,2})(\\.(0|[1-9][0-9]?)){2}")) {
            throw new IllegalArgumentException("Invalid package version " + version);
        }
        int separator = version.indexOf('.');
        int major = Integer.parseInt(version.substring(0, separator));
        if (major > 255) {
            throw new IllegalArgumentException("Package major version exceeds 255");
        }
        // macOS requires a positive CFBundleVersion major. The display version stays unchanged.
        return OS.equals("macos") ? (major + 1) + version.substring(separator) : version;
    }

    private static void bundleRuntimeFiles(Path app) throws IOException {
        Path runtime = app.resolve(switch (OS) {
            case "macos" -> "Contents/runtime/Contents/Home";
            case "windows" -> "runtime";
            default -> "lib/runtime";
        });
        copyNotices(runtime.resolve("legal"));

        Path libraries = runtime.resolve(OS.equals("windows") ? "bin" : "lib");
        try (var jar = new ZipFile(DesktopBuild.javafxJar("graphics").toFile())) {
            for (var entry : jar.stream().filter(file -> isLibrary(file.getName())).toList()) {
                try (var input = jar.getInputStream(entry)) {
                    Files.copy(input, libraries.resolve(entry.getName()), REPLACE_EXISTING);
                }
            }
        }
    }

    private static void copyNotices(Path legal) throws IOException {
        Path gravity = Files.createDirectories(legal.resolve("gravity.desktop"));
        Files.copy(Path.of("LICENSE"), gravity.resolve("LICENSE"), REPLACE_EXISTING);

        // The JavaFX Maven JARs lack the legal directory included in the standalone SDK.
        Path notices = Path.of("packaging", "openjfx-" + System.getProperty("gravity.javafx"));
        for (String module : List.of("javafx.base", "javafx.controls", "javafx.graphics")) {
            Path destination = Files.createDirectories(legal.resolve(module));
            for (String name : List.of("LICENSE", "ADDITIONAL_LICENSE_INFO", "ASSEMBLY_EXCEPTION")) {
                Files.copy(notices.resolve(name), destination.resolve(name), REPLACE_EXISTING);
            }
        }
        Path graphics = legal.resolve("javafx.graphics");
        for (String name : List.of("jpeg_fx.md", "mesa3d.md", "pipewire.md")) {
            Files.copy(notices.resolve(name), graphics.resolve(name), REPLACE_EXISTING);
        }
    }

    private static boolean isLibrary(String name) {
        return Path.of(name).getFileName().toString().equals(name)
                && (name.endsWith(".dylib") || name.endsWith(".dll") || name.endsWith(".so"));
    }

    private static Path createIcon(Path workspace) throws IOException {
        Path largeIcon = Path.of("packaging/gravity-512.png");
        if (OS.equals("linux")) {
            return largeIcon;
        }
        byte[] smallIcon = Files.readAllBytes(Path.of("packaging/gravity-256.png"));
        if (OS.equals("windows")) {
            return writeWindowsIcon(workspace.resolve("Gravity.ico"), smallIcon);
        }
        return writeMacIcon(workspace.resolve("Gravity.icns"), smallIcon, Files.readAllBytes(largeIcon));
    }

    private static Path writeWindowsIcon(Path file, byte[] png) throws IOException {
        int imageOffset = 6 + 16; // ICO header plus one directory entry.
        var icon = ByteBuffer.allocate(imageOffset + png.length).order(ByteOrder.LITTLE_ENDIAN);
        icon.putShort((short) 0);   // Reserved
        icon.putShort((short) 1);   // Icon type
        icon.putShort((short) 1);   // Image count
        icon.putInt(0);             // 256 x 256, no palette, reserved byte
        icon.putShort((short) 1);   // Color planes
        icon.putShort((short) 32);  // Bits per pixel
        icon.putInt(png.length);
        icon.putInt(imageOffset);
        icon.put(png);
        return Files.write(file, icon.array());
    }

    private static Path writeMacIcon(Path file, byte[] smallIcon, byte[] largeIcon) throws IOException {
        int headerSize = 8; // Each container or image has a four-byte type and a four-byte length.
        var icon = ByteBuffer.allocate(3 * headerSize + smallIcon.length + largeIcon.length);
        icon.put("icns".getBytes(US_ASCII));
        icon.putInt(icon.capacity());
        icon.put("ic08".getBytes(US_ASCII));
        icon.putInt(headerSize + smallIcon.length);
        icon.put(smallIcon);
        icon.put("ic09".getBytes(US_ASCII));
        icon.putInt(headerSize + largeIcon.length);
        icon.put(largeIcon);
        return Files.write(file, icon.array());
    }

    static void buildInstallers() throws IOException, InterruptedException, NoSuchAlgorithmException {
        Files.createDirectories(DIST);
        String packageName = "gravity-" + DesktopBuild.VERSION + "-" + TARGET;
        var artifacts = new ArrayList<Path>();
        if (OS.equals("linux")) {
            Path portable = DIST.resolve(packageName + ".tar.gz");
            DesktopBuild.run("tar", "-czf", portable.toString(), "-C", DesktopBuild.OUTPUT.toString(), "Gravity");
            artifacts.add(portable);
        }
        artifacts.add(createInstaller(packageName));
        writeChecksums(artifacts);
        System.out.println("Packages written to " + DIST);
    }

    private static Path createInstaller(String packageName) throws IOException, InterruptedException {
        String type = switch (OS) {
            case "macos" -> "dmg";
            case "windows" -> "msi";
            default -> "deb";
        };
        try (var work = new DesktopBuild.Workspace()) {
            var command = new ArrayList<>(List.of(DesktopBuild.tool("jpackage"), "--type", type,
                    "--app-image", IMAGE.toString(), "--dest", work.path.toString(),
                    "--name", "Gravity", "--app-version", packageVersion(), "--vendor", "Gravity contributors"));
            if (OS.equals("windows")) {
                command.addAll(List.of("--win-menu", "--win-menu-group", "Gravity"));
            }
            DesktopBuild.run(command.toArray(String[]::new));
            Path installer = findInstaller(work.path, type);
            if (OS.equals("macos")) {
                DesktopBuild.run("hdiutil", "verify", installer.toString());
            } else if (OS.equals("linux")) {
                DesktopBuild.run("dpkg-deb", "--info", installer.toString());
            }
            return Files.move(installer, DIST.resolve(packageName + "." + type), REPLACE_EXISTING);
        }
    }

    private static Path findInstaller(Path directory, String type) throws IOException {
        try (var files = Files.list(directory)) {
            return files.filter(path -> path.toString().endsWith("." + type))
                    .findFirst()
                    .orElseThrow(() -> new IOException("Missing " + type + " installer"));
        }
    }

    private static void writeChecksums(List<Path> artifacts) throws IOException, NoSuchAlgorithmException {
        var sha256 = MessageDigest.getInstance("SHA-256");
        try (var sums = Files.newBufferedWriter(DIST.resolve("SHA256SUMS.txt"))) {
            for (Path artifact : artifacts) {
                try (var input = new DigestInputStream(Files.newInputStream(artifact), sha256)) {
                    input.transferTo(OutputStream.nullOutputStream());
                }
                sums.write(HexFormat.of().formatHex(sha256.digest()) + "  " + artifact.getFileName() + "\n");
            }
        }
    }
}
