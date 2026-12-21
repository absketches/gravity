package gravity.packaging;

import javafx.animation.AnimationTimer;
import javafx.application.Platform;
import javafx.application.Preloader;
import javafx.collections.ListChangeListener;
import javafx.scene.Scene;
import javafx.scene.control.TableView;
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
            if (snapshot.getImage().getWidth() > 0) {
                try {
                    Files.createFile(result);
                } catch (IOException failure) {
                    throw new UncheckedIOException(failure);
                }
                log("Fixture rendered, closing the window");
            }
            // Let the render pulse finish before the last window closes and JavaFX shuts down.
            Platform.runLater(stage::close);
            return null;
        }, null);
    }
}
