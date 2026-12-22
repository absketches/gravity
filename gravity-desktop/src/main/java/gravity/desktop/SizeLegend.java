package gravity.desktop;

import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.shape.Circle;

import java.util.Locale;

/** Reference circles use the same local coordinates as the map. */
final class SizeLegend extends HBox {
    static final double HEIGHT = 76;
    private static final double MAX_RADIUS = (HEIGHT - 20) / 2;
    private final Label[] labels = new Label[CircleLayout.Scale.MARK_COUNT];
    private final Label singleByte = Ui.label("", "scope");

    SizeLegend() {
        super(20);
        getStyleClass().add("size-legend");
        setAlignment(Pos.CENTER_LEFT);
        getChildren().add(Ui.label("Size scale", "subtle"));
        for (int i = 0; i < labels.length; i++) {
            var circle = new Circle();
            circle.getStyleClass().add("scale-circle");
            var label = Ui.label("", "scope");
            label.setGraphic(circle);
            label.setGraphicTextGap(8);
            labels[i] = label;
            getChildren().add(label);
        }
        getChildren().add(singleByte);
    }

    void show(CircleLayout.Scale scale) {
        var marks = scale.legend(MAX_RADIUS);
        for (int i = 0; i < labels.length; i++) {
            var label = labels[i];
            label.setVisible(i < marks.size());
            label.setManaged(label.isVisible());
            if (label.isVisible()) {
                var mark = marks.get(i);
                ((Circle) label.getGraphic()).setRadius(mark.radius());
                label.setText(Format.exactSize(mark.bytes()));
            }
        }
        // Even a single byte can be too large to draw here at the map's scale.
        singleByte.setVisible(marks.isEmpty());
        singleByte.setManaged(marks.isEmpty());
        if (marks.isEmpty()) {
            singleByte.setText(String.format(Locale.ROOT, "1 B ≈ %.1f px radius", scale.radiusFor(1)));
        }
    }
}
