package gravity.packaging;

import javafx.animation.AnimationTimer;
import javafx.application.Platform;
import javafx.application.Preloader;
import javafx.collections.ListChangeListener;
import javafx.css.PseudoClass;
import javafx.event.EventType;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.stage.WindowEvent;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;

/** Loaded by JavaFX only when the build launches the packaged application for verification. */
public final class LaunchProbe extends Preloader {
    @Override
    public void init() {
        log("Probe started, PID " + ProcessHandle.current().pid() + ", Java " + Runtime.version()
                + ", JavaFX " + System.getProperty("javafx.runtime.version"));
        Path failure = fixture().resolveSibling("failed");
        // A dispatcher thread can fail during shutdown even after the table was verified.
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            try {
                Files.writeString(failure, thread.getName() + ": " + error);
            } catch (IOException writeFailure) {
                error.addSuppressed(writeFailure);
            }
            System.err.println("Uncaught exception on " + thread.getName());
            error.printStackTrace();
        });
    }

    private static void log(String message) {
        System.out.println(Instant.now() + " " + message);
    }

    @Override
    public void handleStateChangeNotification(StateChangeNotification change) {
        log("JavaFX " + change.getType());
    }

    private Path fixture() {
        return Path.of(getParameters().getRaw().getFirst());
    }

    @Override
    public void start(Stage unused) {
        Path result = fixture().resolveSibling("verified");
        log("Waiting for the packaged app to display the fixture");
        Window.getWindows().addListener(LaunchProbe::observeWindows);
        new AnimationTimer() {
            @Override
            public void handle(long now) {
                for (Window window : Window.getWindows()) {
                    if (window instanceof Stage stage && ready(stage.getScene())) {
                        stop();
                        verifyRendering(stage, result);
                        return;
                    }
                }
            }
        }.start();
    }

    private static void observeWindows(ListChangeListener.Change<? extends Window> change) {
        while (change.next()) {
            for (Window window : change.getAddedSubList()) {
                if (window instanceof Stage stage) {
                    log("Opening stage " + stage.getTitle());
                    stage.addEventHandler(WindowEvent.WINDOW_SHOWN, _ -> log("Stage shown at "
                            + stage.getWidth() + " x " + stage.getHeight() + ", scale " + stage.getOutputScaleX()));
                }
            }
        }
    }

    private static boolean ready(Scene scene) {
        return scene != null && scene.lookup("#contents") instanceof TableView<?> table
                && table.getItems().size() == 2 && scene.lookup(".warning") == null;
    }

    private static void verifyRendering(Stage stage, Path result) {
        log("Fixture loaded, waiting for the next frame");
        stage.getScene().snapshot(snapshot -> {
            // Let the render pulse finish before the last window closes, even if a check fails.
            Platform.runLater(stage::close);
            if (snapshot.getImage().getWidth() > 0) {
                verifyPlanetMap(stage.getScene());
                try {
                    Files.createFile(result);
                } catch (IOException failure) {
                    throw new UncheckedIOException(failure);
                }
                log("Fixture rendered, closing the window");
            }
            return null;
        }, null);
    }

    private static void verifyPlanetMap(Scene scene) {
        var table = (TableView<?>) scene.lookup("#contents");
        var details = scene.lookup(".planet-details");
        var path = (Label) scene.lookup(".planet-path");
        var summary = (Label) scene.lookup(".planet-summary");
        // Isolate one fixture entry so the map center is deterministic on every display.
        ((TextField) scene.lookup(".search .text-field")).setText("example");
        scene.getRoot().layout();
        var row = table.lookupAll(".table-row-cell").stream()
                .filter(node -> node instanceof TableRow<?> r && r.getIndex() == 0 && !r.isEmpty())
                .findFirst().orElseThrow();
        if (table.getItems().size() != 1 || !scene.lookup(".size-legend").isVisible()) {
            throw new AssertionError("Expected a filtered map with a visible size scale");
        }
        mouse(row, MouseEvent.MOUSE_ENTERED);
        scene.getRoot().layout();
        if (!details.isVisible() || !path.getText().startsWith("example.") || !summary.getText().contains("1 entry")) {
            throw new AssertionError("Hovering the table did not identify the matching planet");
        }
        if (!path.isTextTruncated() || summary.isTextTruncated() || summary.getHeight() == 0) {
            throw new AssertionError("The full size summary must remain visible for long paths");
        }
        mouse(row, MouseEvent.MOUSE_EXITED);
        if (details.isVisible()) {
            throw new AssertionError("Planet details remained visible after leaving the table");
        }
        var map = scene.lookup("#planet-map");
        var hover = PseudoClass.getPseudoClass("map-hover");
        int selected = table.getSelectionModel().getSelectedIndex();
        mouse(map, MouseEvent.MOUSE_MOVED);
        if (!details.isVisible() || !row.getPseudoClassStates().contains(hover)
                || table.getSelectionModel().getSelectedIndex() != selected) {
            throw new AssertionError("Hovering the planet should highlight its row without selecting it");
        }
        mouse(map, MouseEvent.MOUSE_EXITED);
        if (details.isVisible() || row.getPseudoClassStates().contains(hover)) {
            throw new AssertionError("Map hover remained active after leaving the map");
        }
        log("Verified the size scale, filtering and hover in both directions");
    }

    private static void mouse(Node target, EventType<MouseEvent> type) {
        var bounds = target.localToScene(target.getBoundsInLocal());
        double x = bounds.getCenterX();
        double y = bounds.getCenterY();
        target.fireEvent(new MouseEvent(type, x, y, x, y, MouseButton.NONE, 0,
                false, false, false, false, false, false, false, false, false, true,
                new PickResult(target, x, y)));
    }
}
