package gravity.desktop;

import javafx.geometry.VPos;
import javafx.scene.Cursor;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.TextAlignment;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

final class PlanetView extends Region {
    private static final double HORIZONTAL_MARGIN = 0.0575;
    private static final double VERTICAL_MARGIN = 0.065;

    private record Planet(EntryRow entry, CircleLayout.Circle circle) {}

    private final Canvas canvas = new Canvas();
    private final Tooltip tooltip = new Tooltip();
    private List<EntryRow> entries = List.of();
    private List<Planet> planets = List.of();
    private Planet hovered;
    private String emptyMessage = "";

    PlanetView(Consumer<EntryRow> inspect) {
        getChildren().add(canvas);
        setMinSize(0, 0);
        setAccessibleText("Size map. Explore the same entries in the Contents table.");
        tooltip.setShowDelay(Duration.millis(80));
        tooltip.setShowDuration(Duration.INDEFINITE);
        tooltip.setWrapText(true);
        tooltip.setMaxWidth(420);
        Tooltip.install(canvas, tooltip);

        canvas.setOnMouseMoved(event -> highlight(planetAt(event.getX(), event.getY())));
        canvas.setOnMouseExited(_ -> highlight(null));
        canvas.setOnMouseClicked(event -> {
            if (event.getButton() != MouseButton.PRIMARY || event.getClickCount() != 1 || !event.isStillSincePress()) {
                return;
            }
            Planet clicked = planetAt(event.getX(), event.getY());
            if (clicked != null) {
                inspect.accept(clicked.entry());
            }
        });
    }

    int show(List<EntryRow> rows, String emptyMessage) {
        this.emptyMessage = emptyMessage;
        entries = rows.stream()
                .limit(CircleLayout.LIMIT)
                .takeWhile(row -> row.bytes() > 0)
                .toList();
        arrange();
        return entries.size();
    }

    @Override
    protected void layoutChildren() {
        if (canvas.getWidth() != getWidth() || canvas.getHeight() != getHeight()) {
            canvas.setWidth(getWidth());
            canvas.setHeight(getHeight());
            arrange();
        }
    }

    private void arrange() {
        planets = layoutPlanets(entries, canvas.getWidth(), canvas.getHeight());
        hovered = null;
        tooltip.hide();
        tooltip.setText("");
        canvas.setCursor(Cursor.DEFAULT);
        paint();
    }

    private static List<Planet> layoutPlanets(List<EntryRow> entries, double width, double height) {
        double left = width * HORIZONTAL_MARGIN;
        double top = height * VERTICAL_MARGIN;
        var weights = entries.stream().map(EntryRow::bytes).toList();
        var circles = CircleLayout.pack(weights, width - 2 * left, height - 2 * top);
        var planets = new ArrayList<Planet>(circles.size());
        for (int index = 0; index < circles.size(); index++) {
            var circle = circles.get(index).translate(left, top);
            planets.add(new Planet(entries.get(index), circle));
        }
        return planets;
    }

    private Planet planetAt(double x, double y) {
        for (Planet planet : planets) {
            if (planet.circle().contains(x, y)) {
                return planet;
            }
        }
        return null;
    }

    private void highlight(Planet planet) {
        if (hovered == planet) {
            return;
        }
        hovered = planet;
        canvas.setCursor(planet == null ? Cursor.DEFAULT : Cursor.HAND);
        tooltip.setText(planet == null ? "" : planet.entry().description());
        if (planet == null) {
            tooltip.hide();
        }
        paint();
    }

    private void paint() {
        var graphics = canvas.getGraphicsContext2D();
        double width = canvas.getWidth();
        double height = canvas.getHeight();
        PlanetPainter.drawSky(graphics, width, height);
        graphics.setTextAlign(TextAlignment.CENTER);
        graphics.setTextBaseline(VPos.CENTER);
        if (planets.isEmpty()) {
            graphics.setFill(Color.web("#99aabd"));
            graphics.setFont(Font.font(15));
            graphics.fillText(emptyMessage, width / 2, height / 2);
        }
        for (var planet : planets) {
            PlanetPainter.drawEntry(graphics, planet.circle(), planet.entry(), planet == hovered);
        }
    }
}
