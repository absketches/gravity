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
    public void start(Stage unused) {
        var result = Path.of(getParameters().getRaw().getFirst()).resolveSibling("verified");
        new AnimationTimer() {
            @Override
            public void handle(long now) {
                for (Window window : Window.getWindows()) {
                    if (window instanceof Stage && ready(window.getScene())) {
                        stop();
                        try {
                            Files.createFile(result);
                        } catch (IOException failure) {
                            throw new UncheckedIOException(failure);
                        } finally {
                            Platform.exit();
                        }
                        return;
                    }
                }
            }
        }.start();
    }

    private static boolean ready(Scene scene) {
        return scene != null && scene.lookup("#contents") instanceof TableView<?> table
                && table.getItems().size() == 2 && scene.lookup(".warning") == null
                && scene.snapshot(null).getWidth() > 0;
    }
}
