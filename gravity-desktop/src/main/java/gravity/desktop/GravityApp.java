package gravity.desktop;

import gravity.core.ArchiveScanner;
import gravity.core.ArtifactComparison;
import gravity.core.ArtifactReport;
import gravity.core.ContentIndex;
import gravity.core.DuplicateReport;
import gravity.core.ScanOptions;
import javafx.application.Application;
import javafx.concurrent.Task;
import javafx.css.PseudoClass;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.stage.FileChooser;
import javafx.stage.Stage;

import java.io.IOException;
import java.nio.file.Path;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

public final class GravityApp extends Application {
    private static final PseudoClass DRAG = PseudoClass.getPseudoClass("drag");

    private final BorderPane root = new BorderPane();
    private Inspector inspector;
    private AnalysisView analysis;
    private Task<?> activeScan;

    @Override
    public void start(Stage stage) {
        showWindow(stage);
        var arguments = getParameters().getRaw();
        if (!arguments.isEmpty()) {
            load(Path.of(arguments.getLast()));
        }
    }

    private void showWindow(Stage stage) {
        var scene = new Scene(root, 1190, 770);
        scene.getStylesheets().add(GravityApp.class.getResource("/styles.css").toExternalForm());
        installShortcuts(scene);
        installFileDrop(scene);
        showContent();

        stage.setTitle("Gravity");
        stage.setMinWidth(940);
        stage.setMinHeight(620);
        stage.setScene(scene);
        stage.show();
    }

    private void installShortcuts(Scene scene) {
        var shortcuts = scene.getAccelerators();
        shortcuts.put(Ui.OPEN_FILE, this::chooseFile);
        shortcuts.put(new KeyCodeCombination(KeyCode.F, KeyCombination.SHORTCUT_DOWN), this::focusSearch);
        shortcuts.put(new KeyCodeCombination(KeyCode.ESCAPE), this::goBackOrCancel);
    }

    private void focusSearch() {
        if (activeScan != null) {
            return;
        }
        if (analysis != null) {
            analysis.focusSearch();
        } else if (inspector != null) {
            inspector.focusSearch();
        }
    }

    private void goBackOrCancel() {
        if (activeScan != null) {
            cancelScan();
        } else if (analysis != null) {
            showInspector();
        } else if (inspector != null) {
            inspector.back();
        }
    }

    private void installFileDrop(Scene scene) {
        scene.setOnDragOver(event -> {
            if (event.getDragboard().hasFiles()) {
                event.acceptTransferModes(TransferMode.COPY);
                root.pseudoClassStateChanged(DRAG, true);
            }
            event.consume();
        });
        scene.setOnDragExited(_ -> root.pseudoClassStateChanged(DRAG, false));
        scene.setOnDragDropped(event -> {
            root.pseudoClassStateChanged(DRAG, false);
            var files = event.getDragboard().getFiles();
            if (files.size() == 1) {
                load(files.getFirst().toPath());
            } else {
                showError("Drop one JAR, WAR or EAR file at a time.");
            }
            event.setDropCompleted(files.size() == 1);
            event.consume();
        });
    }

    private void chooseFile() {
        chooseArchive("Open a Java archive", this::load);
    }

    private void chooseArchive(String title, Consumer<Path> open) {
        var chooser = new FileChooser();
        chooser.setTitle(title);
        chooser.getExtensionFilters().addAll(
                new FileChooser.ExtensionFilter("Java archives", "*.jar", "*.war", "*.ear", "*.JAR", "*.WAR", "*.EAR"),
                new FileChooser.ExtensionFilter("All files", "*.*"));
        var file = chooser.showOpenDialog(root.getScene().getWindow());
        if (file != null) {
            open.accept(file.toPath());
        }
    }

    private void load(Path path) {
        runScan("Scanning " + path.getFileName(),
                cancelled -> ArchiveScanner.scan(path, ScanOptions.DEFAULT, cancelled), this::displayArchive);
    }

    private void displayArchive(ArtifactReport report) {
        inspector = new Inspector(report);
        analysis = null;
    }

    private void compareWith(Path newFile) {
        Path originalFile = inspector.file();
        String message = "Comparing " + originalFile.getFileName() + " and " + newFile.getFileName();
        runScan(message, cancelled -> compareFiles(originalFile, newFile, cancelled),
                comparison -> analysis = new ComparisonView(comparison, this::showInspector));
    }

    private static ArtifactComparison compareFiles(Path originalFile, Path newFile, BooleanSupplier cancelled)
            throws IOException {
        var before = ContentIndex.read(originalFile, ScanOptions.COMPARISON, cancelled);
        var after = ContentIndex.read(newFile, ScanOptions.COMPARISON, cancelled);
        return ArtifactComparison.compare(before, after, cancelled);
    }

    private void findDuplicates() {
        Path file = inspector.file();
        runScan("Checking contents of " + file.getFileName(),
                cancelled -> {
                    var index = ContentIndex.read(file, ScanOptions.DEFAULT, cancelled);
                    return DuplicateReport.find(index, cancelled);
                },
                result -> analysis = new DuplicateView(result, this::showInspector));
    }

    @FunctionalInterface
    private interface Scan<T> {
        T execute(BooleanSupplier cancelled) throws IOException;
    }

    private static <T> Task<T> scanTask(Scan<T> scan) {
        return new Task<>() {
            @Override
            protected T call() throws IOException {
                return scan.execute(this::isCancelled);
            }
        };
    }

    private <T> void runScan(String message, Scan<T> work, Consumer<T> display) {
        if (activeScan != null) {
            activeScan.cancel();
        }
        root.setTop(Ui.header());
        root.setCenter(Ui.progress(message, this::cancelScan));

        var scan = scanTask(work);
        activeScan = scan;
        // A replaced task may already have queued a completion on the JavaFX thread.
        scan.setOnSucceeded(_ -> {
            if (activeScan != scan) {
                return;
            }
            activeScan = null;
            display.accept(scan.getValue());
            showContent();
        });
        scan.setOnFailed(_ -> {
            if (activeScan != scan) {
                return;
            }
            activeScan = null;
            showContent();
            showError(scan.getException().getMessage());
        });
        // Allow cancellation to close ZIP files and delete temporary files before shutdown.
        Thread.ofPlatform().name("archive-scan").start(scan);
    }

    private void showInspector() {
        analysis = null;
        showContent();
    }

    private void showContent() {
        if (inspector == null) {
            root.setTop(Ui.header());
            root.setCenter(Ui.welcome(this::chooseFile));
        } else if (analysis != null) {
            root.setTop(analysisHeader());
            root.setCenter(analysis);
        } else {
            root.setTop(inspectorHeader());
            root.setCenter(inspector);
        }
    }

    private HBox inspectorHeader() {
        var compare = Ui.button("Compare…", "secondary",
                () -> chooseArchive("Choose the new artifact", this::compareWith));
        var duplicates = Ui.button("Duplicates", "secondary", this::findDuplicates);
        return Ui.header(inspector.file().getFileName().toString(), this::chooseFile, compare, duplicates);
    }

    private HBox analysisHeader() {
        var back = Ui.button("Back to inspector", "secondary", this::showInspector);
        back.setGraphic(Ui.icon(Ui.BACK_ICON_PATH));
        return Ui.header(analysis.title(), this::chooseFile, back);
    }

    private void cancelScan() {
        if (activeScan != null) {
            activeScan.cancel();
            activeScan = null;
            showContent();
        }
    }

    private void showError(String message) {
        var dialog = new Alert(Alert.AlertType.ERROR, message == null
                ? "Unable to read this file. Check its format and permissions." : message, ButtonType.OK);
        dialog.initOwner(root.getScene().getWindow());
        dialog.setTitle("Gravity");
        dialog.setHeaderText("Couldn’t open this archive");
        dialog.show();
    }

    @Override
    public void stop() {
        if (activeScan != null) {
            activeScan.cancel();
        }
    }

    public static void main(String[] args) {
        launch(args);
    }
}
