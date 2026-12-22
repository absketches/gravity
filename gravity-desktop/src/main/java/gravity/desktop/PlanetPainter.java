package gravity.desktop;

import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.RadialGradient;
import javafx.scene.paint.Stop;
import javafx.scene.shape.ArcType;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;

import java.util.List;
import java.util.Random;

import static gravity.desktop.Planet.LOCATOR_RADIUS;

final class PlanetPainter {
    private static final double[] ORBIT_SCALES = {0.33, 0.53, 0.75, 0.79};
    private static final double[] BAND_OFFSETS = {-0.8, -0.75, -0.62, 0.24, 0.33, 0.57};
    private static final double MIN_LABEL_RADIUS = 30;
    private static final double MIN_SIZE_RADIUS = 41;
    private static final List<Color> PALETTE = List.of(
            Color.web("#54ead1"), Color.web("#9e98ff"), Color.web("#f5a66f"),
            Color.web("#6ebaff"), Color.web("#e888ba"), Color.web("#a3da8b"),
            Color.web("#73d0e6"), Color.web("#edc881")
    );

    private PlanetPainter() {}

    static Color color(int rank) {
        return PALETTE.get(rank % PALETTE.size());
    }

    static void drawEntry(GraphicsContext graphics, CircleLayout.Circle circle, EntryRow entry, boolean highlight) {
        double radius = circle.radius();
        drawPlanet(graphics, circle.x(), circle.y(), radius, color(entry.rank()), highlight);
        if (radius < MIN_LABEL_RADIUS) {
            return;
        }

        double fontSize = Math.clamp(radius / 6, 11, 18);
        boolean showSize = radius >= MIN_SIZE_RADIUS;
        String name = entry.node().name();
        int maxChars = (int) (1.55 * radius / (fontSize * 0.55));
        String label = name.length() <= maxChars ? name : name.substring(0, maxChars - 1) + "…";
        graphics.setFont(Font.font("System", FontWeight.BOLD, fontSize));
        graphics.setFill(Color.WHITE);
        double baseline = circle.y() - (showSize ? fontSize * 0.52 : 0);
        graphics.fillText(label, circle.x(), baseline, 1.65 * radius);
        if (showSize) {
            graphics.setFill(Color.web("#eff9ff"));
            graphics.setFont(Font.font("System", FontWeight.MEDIUM, fontSize * 0.84));
            graphics.fillText(Format.size(entry.bytes()), circle.x(), circle.y() + fontSize * 0.88, 1.55 * radius);
        }
    }

    static void drawSky(GraphicsContext graphics, double width, double height) {
        if (width <= 0 || height <= 0) {
            return;
        }
        graphics.setFill(new RadialGradient(0, 0, width * 0.5, height * 0.48,
                Math.max(width, height) * 0.72, false, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web("#142338")), new Stop(1, Color.web("#090e19"))));
        graphics.fillRect(0, 0, width, height);
        // Keep the star positions stable as the canvas repaints.
        Random random = new Random(710);
        for (int i = 0; i < width * height / 1150; i++) {
            double diameter = 0.5 + 1.45 * random.nextDouble();
            graphics.setFill(Color.rgb(167, 202, 244, random.nextDouble(0.13, 0.62)));
            graphics.fillOval(width * random.nextDouble(), height * random.nextDouble(), diameter, diameter);
        }
        graphics.save();
        graphics.translate(width * 0.48, height * 0.49);
        graphics.rotate(-27);
        graphics.setLineWidth(1);
        graphics.setStroke(Color.web("#92bbf2", 0.10));
        for (double scale : ORBIT_SCALES) {
            graphics.strokeOval(-scale * width, -scale * height * 0.68, 2 * scale * width, 1.36 * scale * height);
        }
        graphics.restore();
    }

    private static void drawPlanet(GraphicsContext graphics, double x, double y, double radius,
                               Color color, boolean highlight) {
        graphics.save();
        graphics.translate(x, y);
        if (radius > 7) {
            graphics.setFill(new RadialGradient(0, 0, 0, 0, radius * 1.27, false, CycleMethod.NO_CYCLE,
                    new Stop(0.73, color.deriveColor(0, 1, 1, highlight ? 0.4 : 0.13)),
                    new Stop(1, Color.TRANSPARENT)));
            graphics.fillOval(-1.27 * radius, -1.27 * radius, 2.54 * radius, 2.54 * radius);
        }
        graphics.setFill(new RadialGradient(-125, 0.78, 0, 0, radius, false, CycleMethod.NO_CYCLE,
                new Stop(0, color.interpolate(Color.WHITE, 0.28)),
                new Stop(0.26, color),
                new Stop(0.48, color.deriveColor(0, 1.16, 0.57, 1)),
                new Stop(0.84, color.deriveColor(0, 1, 0.33, 1)),
                new Stop(0.97, color.deriveColor(0, 1.12, 0.22, 1)),
                new Stop(1, color.deriveColor(0, 1, 0.58, 1))));
        graphics.fillOval(-radius, -radius, 2 * radius, 2 * radius);
        if (radius >= 18) {
            drawBands(graphics, radius);
        }
        graphics.setLineWidth(highlight ? 2 : 1);
        graphics.setStroke(highlight ? Color.WHITE : color.deriveColor(0, 1, 1, 0.85));
        graphics.strokeOval(-radius, -radius, 2 * radius, 2 * radius);
        if (highlight && radius < LOCATOR_RADIUS - 2) {
            // A locator ring keeps subpixel entries visible without inflating their area.
            graphics.setLineWidth(1);
            graphics.strokeOval(-LOCATOR_RADIUS, -LOCATOR_RADIUS, 2 * LOCATOR_RADIUS, 2 * LOCATOR_RADIUS);
        }
        graphics.restore();
    }

    private static void drawBands(GraphicsContext graphics, double radius) {
        graphics.save();
        graphics.beginPath();
        graphics.arc(0, 0, radius - 1, radius - 1, 0, 360);
        graphics.clip();
        graphics.rotate(-24);
        graphics.setStroke(Color.rgb(255, 255, 255, 0.055));
        for (double band : BAND_OFFSETS) {
            graphics.setLineWidth(band == 0.24 ? radius * 0.12 : radius * 0.025);
            graphics.strokeOval(-1.3 * radius, (band - 0.67) * radius, 2.6 * radius, 0.78 * radius);
        }
        graphics.restore();
    }

    static Canvas logo(double width) {
        var canvas = new Canvas(width, width * 0.8);
        var graphics = canvas.getGraphicsContext2D();
        double radius = width * 0.29;
        graphics.translate(width / 2, width * 0.4);
        graphics.rotate(-25);
        graphics.setLineWidth(width * 0.035);
        graphics.setStroke(Color.web("#97b6ff"));
        graphics.strokeOval(-1.65 * radius, -0.4 * radius, 3.3 * radius, 0.8 * radius);
        drawPlanet(graphics, 0, 0, radius, Color.web("#53efda"), false);
        graphics.strokeArc(-1.65 * radius, -0.4 * radius, 3.3 * radius, 0.8 * radius, 180, 180, ArcType.OPEN);
        return canvas;
    }
}
