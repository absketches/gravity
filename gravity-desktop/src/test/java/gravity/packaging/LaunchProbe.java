package gravity.packaging;

import javafx.animation.AnimationTimer;
import javafx.application.Platform;
import javafx.application.Preloader;
import javafx.scene.Scene;
import javafx.scene.control.TableView;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Loaded by JavaFX only when the build launches the packaged application for verification. */
public final class LaunchProbe extends Preloader {
    @Override
    public void init() {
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

    private Path fixture() {
        return Path.of(getParameters().getRaw().getFirst());
    }

    @Override
    public void start(Stage unused) {
        Path result = fixture().resolveSibling("verified");
        System.out.println("Waiting for the packaged app to display the fixture");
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

    private static boolean ready(Scene scene) {
        return scene != null && scene.lookup("#contents") instanceof TableView<?> table
                && table.getItems().size() == 2 && scene.lookup(".warning") == null;
    }

    private static void verifyRendering(Stage stage, Path result) {
        System.out.println("Fixture loaded, waiting for the next frame");
        stage.getScene().snapshot(snapshot -> {
            if (snapshot.getImage().getWidth() > 0) {
                try {
                    Files.createFile(result);
                } catch (IOException failure) {
                    throw new UncheckedIOException(failure);
                }
                System.out.println("Fixture rendered, closing the window");
            }
            // Let the render pulse finish before the last window closes and JavaFX shuts down.
            Platform.runLater(stage::close);
            return null;
        }, null);
    }
}
