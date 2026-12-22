package gravity.desktop;

import javafx.geometry.VPos;
import javafx.scene.Cursor;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.TextAlignment;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

final class PlanetView extends Region {
    private static final double HORIZONTAL_MARGIN = 0.0575;
    private static final double VERTICAL_MARGIN = 0.065;

    private final Canvas canvas = new Canvas();
    private final Canvas highlight = new Canvas();
    private final SizeLegend legend = new SizeLegend();
    private final Label path = Ui.label("", "planet-path");
    private final Label summary = Ui.label("", "planet-summary");
    private final VBox details = new VBox(3, path, summary);
    private final Consumer<EntryRow> onHover;
    private List<EntryRow> entries = List.of();
    private List<Planet> planets = List.of();
    private Planet pointed;
    private Planet active;
    private String emptyMessage = "";

    PlanetView(Consumer<EntryRow> inspect, Consumer<EntryRow> onHover) {
        this.onHover = onHover;
        getChildren().addAll(canvas, highlight, legend, details);
        setMinSize(0, 0);
        setAccessibleText("Planet area represents file size. Explore the same entries in the Contents table.");
        highlight.setMouseTransparent(true);
        path.setTextOverrun(OverrunStyle.CENTER_ELLIPSIS);
        path.setEllipsisString("…");
        summary.setWrapText(true);
        details.getStyleClass().add("planet-details");
        details.setMouseTransparent(true);
        details.setVisible(false);

        canvas.setId("planet-map");
        canvas.setOnMouseMoved(event -> pointAt(Planet.at(planets, event.getX(), event.getY())));
        canvas.setOnMouseExited(_ -> pointAt(null));
        canvas.setOnMouseClicked(event -> {
            if (event.getButton() != MouseButton.PRIMARY || event.getClickCount() != 1 || !event.isStillSincePress()) {
                return;
            }
            Planet clicked = Planet.at(planets, event.getX(), event.getY());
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
        if (canvas.getWidth() != getWidth() || canvas.getHeight() != plotHeight()) {
            arrange();
        }
        legend.resizeRelocate(0, canvas.getHeight(), getWidth(), SizeLegend.HEIGHT);
        if (active != null) {
            positionDetails(active.circle(), canvas.getHeight());
        }
    }

    private double plotHeight() {
        return entries.isEmpty() ? getHeight() : Math.max(0, getHeight() - SizeLegend.HEIGHT);
    }

    private void arrange() {
        pointAt(null);
        showHighlight(null);
        canvas.setWidth(getWidth());
        canvas.setHeight(plotHeight());
        planets = layoutPlanets(entries, canvas.getWidth(), canvas.getHeight());
        legend.setVisible(!planets.isEmpty());
        if (!planets.isEmpty()) {
            var largest = planets.getFirst();
            legend.show(new CircleLayout.Scale(largest.entry().bytes(), largest.circle().radius()));
        }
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

    private void pointAt(Planet planet) {
        if (pointed == planet) {
            return;
        }
        pointed = planet;
        canvas.setCursor(planet == null ? Cursor.DEFAULT : Cursor.HAND);
        onHover.accept(planet == null ? null : planet.entry());
        showHighlight(planet);
    }

    void highlight(EntryRow entry) {
        // The table also contains zero-byte entries and rows beyond the map limit.
        for (var planet : planets) {
            if (planet.entry() == entry) {
                showHighlight(planet);
                return;
            }
        }
        showHighlight(null);
    }

    private void showHighlight(Planet planet) {
        if (planet == active) {
            return;
        }
        active = planet;
        canvas.setOpacity(planet == null ? 1 : 0.55);
        highlight.setVisible(planet != null);
        details.setVisible(planet != null);
        if (planet == null) {
            return;
        }
        // Keep the packed map cached. Only the active planet needs repainting on hover.
        highlight.setWidth(canvas.getWidth());
        highlight.setHeight(canvas.getHeight());
        var graphics = highlight.getGraphicsContext2D();
        graphics.clearRect(0, 0, highlight.getWidth(), highlight.getHeight());
        graphics.setTextAlign(TextAlignment.CENTER);
        graphics.setTextBaseline(VPos.CENTER);
        PlanetPainter.drawEntry(graphics, planet.circle(), planet.entry(), true);
        path.setText(planet.entry().path().replace('\n', ' ').replace('\r', ' '));
        summary.setText(planet.entry().summary());
        requestLayout();
    }

    private void positionDetails(CircleLayout.Circle circle, double height) {
        double width = Math.min(details.prefWidth(-1), Math.min(420, getWidth() - 16));
        double boxHeight = details.prefHeight(width);
        double x = Math.clamp(circle.x() - width / 2, 8, getWidth() - width - 8);
        double y = circle.y() - circle.radius() - boxHeight - 10;
        if (y < 8) {
            y = Math.min(circle.y() + circle.radius() + 10, height - boxHeight - 8);
        }
        details.resizeRelocate(Math.round(x), Math.round(y), width, boxHeight);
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
            PlanetPainter.drawEntry(graphics, planet.circle(), planet.entry(), false);
        }
    }
}
