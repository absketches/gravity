# Gravity

**See what weighs your Java application down.**

Gravity is an offline desktop inspector for JAR, WAR and EAR files. Open an artifact and follow the largest circles into bundled libraries, packages, classes and resources. Compare two builds or find identical files and name conflicts within one artifact. Gravity keeps reports in memory and needs no account or network connection.

![Gravity inspecting a synthetic Spring Boot archive, with a size map and sortable contents table](assets/inspection.png)

## Open an archive

1. Drag one local file into the window or choose **Open File**. Use **⌘O** on macOS or **Ctrl+O** on Windows and Linux to open another file.
2. Hover over a planet to see its path, byte count, share and entry count. The matching row lights up and scrolls into view if you pause. Hover over a name in the table to see the full path and highlight its planet. This leaves your selection in place.
3. Click a planet once to inspect it. A double-click still opens only one level. In the table, double-click a row or press **Enter**.
4. Switch between **Compressed** and **Uncompressed**. Search the current level with **⌘F** or **Ctrl+F**. Click a column header to sort.
5. Use **Back**, a breadcrumb or **Esc** to go up. **Esc** cancels an active scan. **Backspace** also goes up when the table has focus.

**Size scale** shows reference circles at the same scale as the planets. Area is proportional to bytes, so a planet with twice the radius represents four times the size. The scale adjusts when you resize the window, change the filter or size metric, or open a different level. Colours repeat.

The map shows up to 80 of the largest nonzero matching items. The table includes every matching item, including zero-byte entries. Search leaves the denominator unchanged. If a nested archive could not be opened, its row retains the outer size. Select it to see the file details and use **View warnings** to check why its contents are unavailable.

<details>
<summary>Welcome screen</summary>

![The Gravity drop zone and Open File button](assets/welcome.png)

</details>

## Compare two builds

Open the older artifact, choose **Compare…**, then select the newer artifact. Gravity reads both files from disk. **Before** is the open file and **After** is the second file. The change on disk covers the whole artifact, including ZIP headers. The table shows signed **After − Before** byte deltas in the selected metric. Double-click a row or press **Enter** for exact sizes and SHA-256 digests.

![Gravity comparing two synthetic releases, including a same-size class edit and a recompressed manifest](assets/comparison.png)

| Change | Meaning |
| --- | --- |
| Added or removed | The path occurs only on one side, or one side has more copies. A rename appears as a removal and an addition. |
| Content changed | The decompressed bytes have different SHA-256 digests. The byte delta can be zero. |
| Size only | The digests match and the stored sizes differ, as with recompression. |
| Unchanged | The digests and sizes match. Use **All entries** to include these rows. |
| Unverified | A digest is missing or a partial directory listing prevents a reliable match. If both entries are visible, the delta describes those two entries. A dash means no value is available. |

Matching uses case-sensitive ZIP paths within the same enclosing archives. For repeated names, Gravity first pairs entries with matching content and compressed size. When the remaining copies can all be verified, it matches equal content across compression levels and then pairs the rest in directory order. If either directory listing is incomplete, a later occurrence could be a better match. Gravity keeps exact matches and marks uncertain pairings and their children **Unverified**.

Each side of a comparison gets its own [scan limits](#scan-limits), even when the initial inspection stopped early.

A nested JAR appears as an entry in its parent. Its bytes can change due to internal headers or compression even when all of its files have identical content. Paths such as `lib/a.jar!/p/A.class` show the containing archive. A literal `lib/a.jar!/p/A.class` in a single ZIP appears as `lib/a.jar%21/p/A.class`. Gravity also escapes `%`, `[` and `]` in entry names so a literal suffix cannot look like the occurrence number ` [2]`. Clear **Include nested entries** to see just the outer ZIP. Never sum container deltas with their child deltas.

## Find duplicates

Choose **Duplicates** to check the entire open artifact, including its nested archives. Select a group to inspect the full list of locations. Search matches any path in a group and keeps the other members visible. Double-click a member or press **Enter** for its full digest.

![Gravity showing matching images in four bundled libraries](assets/duplicates.png)

- **Identical content** groups verified files by their full SHA-256 digest, regardless of name or compression. The table displays a short prefix. Size is the uncompressed length of each file.
- **Name conflicts** groups different verified contents at the same case-sensitive logical path. Gravity strips `BOOT-INF/classes/` and `WEB-INF/classes/` from the start of paths and keeps package directories and multi-release versions distinct. A file can appear in both views.
- A match does not establish that a file is safe to remove. Resources can be required by separate class loaders, packaging rules or licenses. Gravity does not modify the artifacts or estimate removable bytes.

**Back to inspector** or **Esc** returns to the previous level, search and metric. Both reports read files on demand. Reopen the inspector if the underlying file has changed.

## Install Gravity

Each download includes its Java runtime. The [Gravity download page](https://absketches.github.io/gravity/install.html) links directly to the installer for each operating system and processor. [GitHub Releases](https://github.com/absketches/gravity/releases) keeps the binaries, checksums and release notes.

| Platform | Download |
| --- | --- |
| macOS Apple silicon | `gravity-VERSION-macos-aarch64.dmg` |
| macOS Intel | `gravity-VERSION-macos-x64.dmg` |
| Windows x64 | `gravity-VERSION-windows-x64.msi` |
| Linux x64 | `gravity-VERSION-linux-x64.deb` or `gravity-VERSION-linux-x64.tar.gz` |
| Linux ARM64 | `gravity-VERSION-linux-aarch64.deb` or `gravity-VERSION-linux-aarch64.tar.gz` |

Each release includes `SHA256SUMS.txt`. Compare the line for your download with the output of `shasum -a 256 FILE` on macOS, `sha256sum FILE` on Linux or `Get-FileHash FILE -Algorithm SHA256` in PowerShell.

The Intel Mac build was tested on macOS 15.5. Open `target/Gravity.app` or open the local DMG in `target/dist` and drag Gravity to Applications. To check a locally built package, run `shasum -a 256 -c SHA256SUMS.txt` from that directory.

macOS builds use an ad hoc signature and have no Apple notarization. For a trusted download that Gatekeeper blocks, follow [Apple’s instructions](https://support.apple.com/en-us/102445) for **System Settings → Privacy & Security → Open Anyway** where permitted. Keep system security protections enabled. Windows builds are unsigned and may trigger SmartScreen. Verify the source and checksum before opening a download.

On Windows, run the MSI and open **Gravity** from the Start Menu. On Linux, install the DEB using your package manager. For the portable Linux archive, extract it and run `Gravity/bin/Gravity` from the extracted directory. Linux requires a graphical desktop with GTK 3.

## Build and run

Use a full JDK 25 matching your CPU, including `jlink` and `jpackage`. CI uses Eclipse Temurin 25 across all five targets. The Maven Wrapper downloads Maven 3.9.16, OpenJFX 25.0.5.1 and build dependencies on first use. Run commands from the repository root. On Windows use `mvnw.cmd`.

```sh
./mvnw verify
./mvnw verify -Ddesktop=run
```

The first command runs all unit tests without a display. The second runs verification and starts Gravity. To open an archive at launch, add `-Dgravity.file=/path/to/application.jar`.

### Package on the target operating system

Each command runs Maven verification before the selected desktop task. The build uses the JDK's Java source launcher to run [DesktopBuild.java](scripts/DesktopBuild.java).

```sh
./mvnw verify -Ddesktop=image
./mvnw verify -Ddesktop=smoke
```

`image` builds the app under `target/`. `smoke` builds a fresh image and opens a synthetic JAR with the bundled launcher and `JAVA_HOME` unset. A [test-only JavaFX preloader](gravity-desktop/src/test/java/gravity/packaging/LaunchProbe.java) checks the rendered table, filtering, size scale, long paths and hover in both directions before closing the window. Only the test process sees this class. A graphical session is required for `smoke` and `release`. Linux CI uses Xvfb.

To rebuild the image, smoke-test it, then create the native installer and checksums locally, run the following command on an Intel Mac.

```sh
./mvnw verify -Ddesktop=release -Dgravity.target=macos-x64
```

Omit `-Dgravity.target` to detect the host. [NativePackage.java](scripts/NativePackage.java) checks the architecture of the JavaFX Glass native library and rejects a conflicting target. Windows and Linux packages, download filenames and the macOS display version use the Maven version directly. The packager adds one to the major number only for the internal macOS build number. This keeps it positive and preserves upgrade order from `0.x.y` to `1.0.0`.

| Native target | Packaging tools | Local verification |
| --- | --- | --- |
| macOS Intel | Xcode command line tools, codesign, hdiutil | App launched and DMG integrity checked |
| macOS Apple silicon | Same as Intel | Pending native run |
| Windows x64 | WiX 3 for MSI | Pending native run |
| Linux x64 | GTK 3, fakeroot and dpkg-dev | Pending native run |
| Linux ARM64 | Same as Linux x64 | Pending native run |

The website and README use screenshots from `assets/`. The [ten-second demo](assets/inside-a-jar.mp4) follows the largest planet in the synthetic Observatory archive into `star-catalog.jar` and `dev.sky`, then returns via the breadcrumb. The [PetClinic screenshot](assets/petclinic.png) shows a Maven build of [Spring PetClinic at 3be767b](https://github.com/spring-projects/spring-petclinic/tree/3be767b4d6ebde5e331302c546d31a3e6884737c). Update the figures on the homepage when replacing these examples.

Native packages use the icons in `packaging/`. Toolbar SVG paths live in [icons.properties](gravity-desktop/src/main/resources/icons.properties) and their appearance is defined in [styles.css](gravity-desktop/src/main/resources/styles.css).

## Reading the numbers

| Metric | Definition |
| --- | --- |
| On disk | Physical outer file length from `Files.size` |
| Compressed | Compressed bytes in the current ZIP directory. A stored entry uses its stored length. |
| Uncompressed | Declared length of each entry after decompression at this level |
| Share | Selected bytes divided by the total for all children at this level before search. A zero denominator displays a dash. |
| ZIP overhead | Outer length less the compressed bytes of outer non-directory entries. Includes headers, directory records, padding and other unattributed data. Hidden on incomplete scans. |
| Class files and resources | Physical non-directory files encountered throughout the scan. Duplicate names and multi-release variants count separately. Archive containers are counted separately from resources. |
| Bundled JARs | Nested entries named with a JAR extension, including those whose contents could not be inspected. This counts files, not unique Maven coordinates. |

For example, a 2 MiB nested JAR stored as a 1.8 MiB compressed entry contributes 1.8 MiB in the parent’s compressed view and 2 MiB in its uncompressed view. Opening that JAR switches to its **internal** entries. Their uncompressed sizes might total 8 MiB. The parent never adds those 8 MiB to the outer entry.

Java packages use dotted names. Resources use path segments. Single-child folder chains are collapsed. Gravity recognizes Boot and WAR class roots and promotes nested archives, including EAR modules, into the current archive’s contents. Class files without a package appear under `(default package)`. Versioned paths remain visible. **Maven info** shows up to 32 coordinate hints from `META-INF/maven/**/pom.properties` in the current archive. Shading can combine multiple projects, so these hints do not assign ownership of individual files.

## Architecture and limits

- **gravity-core** reads ZIP directory metadata with `ZipFile`. The static `ArchiveReader` functions use one `ScanContext` per scan. Nested archives share that scan’s limits, warnings, buffer and CRC calculator. Each archive builds its own `ArchiveTree` and returns immutable nodes. `ArtifactReport` derives counts from the completed tree. Ordinary entry bodies stay unopened in the inspector.
- **Content analysis** uses the same reader with separate comparison limits. `ContentIndex.read` reuses one SHA-256 digest per scan and resets it before each entry. Gravity checks actual length and ZIP CRC before retaining a hash. A nested archive is hashed as it is copied. Its children count separately against the streaming budget. `ArtifactComparison.compare` and `DuplicateReport.find` operate on immutable indexes without file I/O. Gravity does not authenticate publishers.
- **gravity-desktop** runs scans, comparison and duplicate grouping on a worker thread. For large reports it waits for a pause in typing and runs filtering, ranking and column sorting in the background. `Inspection` ranks and filters entries for one navigation level. The table and map share the same rows and denominator. JavaFX controls and canvas drawing stay separate from the navigation and layout calculations, which can run in tests without a display. The application stores no scan history and sends no telemetry.
- **Archive safety**. Gravity never loads classes from an input or uses entry names as filesystem paths. Each nested archive is streamed into a randomly named temporary file with size and CRC checks. Cleanup runs on success, error and cancellation. An abrupt process kill can leave temporary files. Metadata reads use bounded memory.
- **Resource guards**. Each ZIP directory is limited to 32 MiB. Entry names are limited to 4,096 characters each and 16,777,216 characters in aggregate. The scanner stops adding paths at about 200,000 folders and collapses paths beyond 32 segments. Each Maven properties read is limited to 64 KiB. Unsupported, corrupt or incomplete input produces an error or a partial report with warnings.

### Scan limits

| Operation | Directory records | Nested levels | Per streamed entry | Total streamed | Scan time |
| --- | ---: | ---: | ---: | ---: | ---: |
| Inspect or find duplicates | 100,000 | 3 | 128 MiB | 512 MiB | 30 seconds |
| Compare, per input | 250,000 | 3 | 512 MiB | 2 GiB | 2 minutes |

Gravity reads each comparison input afresh. Nested archives count toward their containing file’s limits. These byte limits apply to decompressed data streamed during a scan. A larger file on disk can still be opened. An oversized body keeps its metadata without a digest. The scanner can still verify later entries that fit the remaining budget. Use **View warnings** to inspect incomplete results.

Time and cancellation checks run between entries and during streaming. Comparison and duplicate grouping also check for cancellation after scanning. Blocking filesystem calls and ZIP directory initialization may delay cancellation.

The planetary map is the only graphical layout. Inspector search covers the current level. Comparison and duplicate search span the listed entries in their respective reports. A comparison CLI, treemap and native AOT build remain optional future work.

## Development and releases

Run `./mvnw verify` before contributing. Add programmatically generated ZIP fixtures for scanner changes. Keep proprietary archives out of tests and include a scene snapshot for visual changes.

Branch pushes and pull requests run [Build](.github/workflows/build.yml) on five [GitHub-hosted runners](https://docs.github.com/en/actions/reference/runners/github-hosted-runners). Each job runs Maven verification, checks the JavaFX native library architecture, builds a bundled app image and launches it against a synthetic JAR. The Linux x64 job also checks the website build. Branch and tag pushes never publish a release.

The desktop package includes Gravity’s license and the notices for the three bundled JavaFX modules. [The OpenJFX files](packaging/openjfx-25.0.5.1/) come from [the matching upstream tag](https://github.com/openjdk/jfx25u/tree/25.0.5.1%2B1). When updating `javafx.version`, refresh the versioned directory with `LICENSE`, `ADDITIONAL_LICENSE_INFO`, `ASSEMBLY_EXCEPTION` and the [graphics notices](https://github.com/openjdk/jfx25u/tree/25.0.5.1%2B1/modules/javafx.graphics/src/main/legal). Check `copyNotices` in [NativePackage.java](scripts/NativePackage.java) against the new release.

### Publish a release

Open **Actions → Release → Run workflow** and select the branch. The [manual workflow](.github/workflows/release.yml) must exist on the default branch. Configure [GitHub Pages](#download-site) before the first publication and ensure the repository allows the workflow to push a commit and tag to the selected branch.

Enter a release version such as `1.2.3` in the required **Release version** field. Use three numbers without a `v` prefix, leading zeros or suffixes. The major number can be 0–255 and the minor and patch numbers can each be 0–99, within the [Windows MSI](https://learn.microsoft.com/en-us/windows/win32/msi/productversion) and [macOS bundle](https://developer.apple.com/library/archive/documentation/General/Reference/InfoPlistKeyReference/Articles/CoreFoundationKeys.html#//apple_ref/doc/uid/TP40009247-SW13) limits. Choose a new version for each publication. For `1.2.3` the workflow creates tag `v1.2.3` and filenames such as `gravity-1.2.3-macos-x64.dmg`.

- **Rehearsal** — Check **Build and verify all packages without publishing**. The resulting packages are available as workflow artifacts. The branch, tags, releases and live website stay unchanged.
- **Publication** — Leave both boxes unchecked to publish a new stable release and update the website after verification.
- **Backport** — Select the maintenance branch and check **Publish an older maintenance version**. The workflow updates the selected branch’s POMs and publishes the seven packages and checksums for an unused version below the highest stable release. The current Latest release and website stay unchanged.

Before starting the native builds, the workflow reads the branch version from Maven and checks GitHub for existing tags and releases. It compares version components numerically, so `1.10.0` follows `1.9.0`. A regular release must also be at least the selected branch’s POM version. The publication job rechecks the release list before pushing, including any draft that reserves the requested tag.

The preparation job updates the root POM and both module parent versions with the Maven Versions Plugin. It shares the local version commit with all five runners in a Git bundle. If the branch already contains the requested version, the runners build that commit directly. The release job verifies the seven binaries against the native checksums, assembles `SHA256SUMS.txt` and checks every download link.

After verification the workflow pushes the version commit and its tag together. A conflicting tag, branch update or branch protection rule blocks publication. If the branch moves, start a fresh run. If a tag already belongs to a different release, choose a new version. If the Git push succeeds but the release upload fails, the commit and tag remain. Inspect GitHub Releases before retrying failed jobs. If the upload left a draft, resolve that draft first. A regular publication deploys the site from the same commit and tag.

### Download site

In the repository, open **Settings → Pages → Build and deployment** and select **GitHub Actions** as the source. After the first deployment, the site is available at [absketches.github.io/gravity](https://absketches.github.io/gravity/).

The download links point to releases in `absketches/gravity`. If this repository becomes private, only readers with repository access can download the installers and checksums, even when the Pages site is public. For public downloads with private source code, publish the release files in a separate public repository.

The [Download site workflow](.github/workflows/pages.yml) runs after a successful regular publication. It can also be run independently from **Actions → Download site → Run workflow** on `main`. Use this for website changes or to retry a failed deployment. A deployment failure leaves the published release intact. Pushes, pull requests and release rehearsals leave the live site unchanged.

[BuildSite.java](scripts/BuildSite.java) combines the [HTML and CSS](site/), the app icon, screenshots and demo video into a static site. Overview, Docs and Download share a header with links to GitHub and the platform installers. The generated site needs no JavaScript or API requests from visitors.

The demo shows the size scale and linked highlighting from the development build. When the release manifest points to v1.0.0, all three pages identify those features as a preview. The next regular release publishes the updated app and website together and omits the preview notice.

Without a release manifest, the pages link to GitHub Releases and source build instructions. A manual deployment reads the latest stable release. A deployment triggered by Release reads the exact tag just published. Both paths check that every linked file has finished uploading and is nonempty. Immediately before deploying, the workflow checks the latest release again. It skips a stale build, including a retry of an older deployment or a source-only site built before the first release.

For a local preview, open [site/index.html](site/index.html) directly in a browser. Keep the repository folders together so the page can load the screenshots, video and app icon. No build or server is required.

To check the standalone GitHub Pages output, run `java scripts/BuildSite.java` with JDK 25 from the repository root and open `target/site/index.html`. The build checks stylesheet, image and video links in both sets of pages. To preview a published release, pass a text file with its tag on the first line and each uploaded filename on a separate line. After publishing a release, you can get that file with the GitHub CLI.

```sh
mkdir -p target
gh api repos/absketches/gravity/releases/latest \
  --jq '.tag_name, (.assets[] | select(.state == "uploaded" and .size > 0) | .name)' > target/release.txt
java scripts/BuildSite.java target/release.txt
```

Gravity is licensed under [Apache-2.0](LICENSE). The bundled JDK and JavaFX retain their respective licenses.
