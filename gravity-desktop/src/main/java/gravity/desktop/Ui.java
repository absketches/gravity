package gravity.desktop;

import gravity.core.SizeMetric;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.SVGPath;

import java.util.List;
import java.util.ResourceBundle;
import java.util.function.Consumer;

final class Ui {
    static final KeyCombination OPEN_FILE = new KeyCodeCombination(KeyCode.O, KeyCombination.SHORTCUT_DOWN);
    private static final ResourceBundle ICON_PATHS = ResourceBundle.getBundle("icons");
    private static final String FOLDER_ICON_PATH = ICON_PATHS.getString("folder");
    private static final String FILE_ICON_PATH = ICON_PATHS.getString("file");
    static final String BACK_ICON_PATH = ICON_PATHS.getString("back");
    private static final String SEARCH_ICON_PATH = ICON_PATHS.getString("search");

    private Ui() {}

    static HBox header() {
        var bar = row(10, PlanetPainter.logo(40), label("Gravity", "brand"));
        bar.getStyleClass().add("header");
        return bar;
    }

    static HBox header(String filename, Runnable chooseFile, Node... actions) {
        var bar = header();
        var title = label(filename, "file");
        title.setTooltip(new Tooltip(filename));
        bar.getChildren().addAll(label("   │   ", "separator"), icon(FILE_ICON_PATH), title, space());
        bar.getChildren().addAll(actions);
        bar.getChildren().add(openButton("secondary", chooseFile));
        return bar;
    }

    private static Button openButton(String style, Runnable chooseFile) {
        var open = button("Open File", style, chooseFile);
        open.setGraphic(icon(FOLDER_ICON_PATH));
        open.setGraphicTextGap(10);
        open.setTooltip(new Tooltip("Open File   " + OPEN_FILE.getDisplayText()));
        return open;
    }

    static StackPane welcome(Runnable chooseFile) {
        var open = openButton("primary", chooseFile);
        VBox.setMargin(open, new Insets(16, 0, 4, 0));
        var card = new VBox(14, PlanetPainter.logo(158), label("Drop a Java archive here", "hero"),
                label("See what weighs your Java application down.", "tagline"), open,
                label("JAR    /    WAR    /    EAR", "formats"));
        card.setAlignment(Pos.CENTER);
        card.setMaxSize(616, 438);
        card.getStyleClass().add("drop-zone");

        var sky = new Canvas();
        sky.setManaged(false);
        return new StackPane(sky, card) {
            @Override
            protected void layoutChildren() {
                super.layoutChildren();
                sky.setWidth(getWidth());
                sky.setHeight(getHeight());
                PlanetPainter.drawSky(sky.getGraphicsContext2D(), getWidth(), getHeight());
            }
        };
    }

    static VBox progress(String message, Runnable cancel) {
        var indicator = new ProgressIndicator();
        indicator.setMaxSize(44, 44);
        var loading = new VBox(22, indicator, label(message, "title"),
                button("Cancel", "secondary", cancel));
        loading.setAlignment(Pos.CENTER);
        return loading;
    }

    static HBox metricSelector(Consumer<SizeMetric> onChange) {
        var compressed = option("Compressed");
        var uncompressed = option("Uncompressed");
        return optionBar(compressed, uncompressed, () -> {
            SizeMetric selected = compressed.isSelected() ? SizeMetric.COMPRESSED : SizeMetric.UNCOMPRESSED;
            onChange.accept(selected);
        });
    }

    static ToggleButton option(String text) {
        var option = new ToggleButton(text);
        option.getStyleClass().addAll("button", "option");
        option.setMinWidth(Region.USE_PREF_SIZE);
        return option;
    }

    static HBox optionBar(ToggleButton initial, ToggleButton alternative, Runnable onChange) {
        var group = new ToggleGroup();
        for (var option : List.of(initial, alternative)) {
            option.setToggleGroup(group);
            option.setOnAction(_ -> {
                if (!option.isSelected()) {
                    option.setSelected(true); // Clicking the active option must leave one option selected.
                    return;
                }
                onChange.run();
            });
        }
        initial.setSelected(true);
        var bar = row(2, initial, alternative);
        bar.getStyleClass().add("switch");
        return bar;
    }

    static HBox searchBox(TextField field, String prompt, Runnable refresh) {
        field.setPromptText(prompt);
        field.setAccessibleText(prompt);
        field.textProperty().addListener(_ -> refresh.run());
        HBox.setHgrow(field, Priority.ALWAYS);
        var box = row(9, icon(SEARCH_ICON_PATH), field);
        box.getStyleClass().add("search");
        HBox.setHgrow(box, Priority.ALWAYS);
        return box;
    }

    static void showWarnings(VBox header, List<String> warnings) {
        if (!warnings.isEmpty()) {
            header.getChildren().add(button("Partial results   ·   View warnings", "warning",
                    () -> details(header, "Scan warnings", String.join("\n\n", warnings))));
        }
    }

    static void details(Node owner, String title, String body) {
        var dialog = new Alert(Alert.AlertType.NONE, "", ButtonType.CLOSE);
        dialog.initOwner(owner.getScene().getWindow());
        dialog.setTitle(title);
        var text = new TextArea(body);
        text.setEditable(false);
        text.setWrapText(true);
        text.setPrefRowCount(11);
        text.setPrefColumnCount(62);
        dialog.getDialogPane().setContent(text);
        dialog.show();
    }

    static SVGPath icon(String path) {
        var svg = new SVGPath();
        svg.setContent(path);
        svg.getStyleClass().add("icon");
        return svg;
    }

    static Button button(String text, String style, Runnable action) {
        var button = new Button(text);
        button.getStyleClass().add(style);
        button.setOnAction(_ -> action.run());
        button.setMinWidth(Region.USE_PREF_SIZE);
        return button;
    }

    static Label label(String text, String style) {
        var label = new Label(text);
        label.getStyleClass().add(style);
        return label;
    }

    static HBox row(double gap, Node... nodes) {
        var box = new HBox(gap, nodes);
        box.setAlignment(Pos.CENTER_LEFT);
        return box;
    }

    static Region space() {
        var spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        return spacer;
    }
}
