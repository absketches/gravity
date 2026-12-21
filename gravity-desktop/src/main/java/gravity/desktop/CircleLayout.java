package gravity.desktop;

import java.util.ArrayList;
import java.util.List;

/** Packs descending weights by testing tangent positions around each placed circle. */
final class CircleLayout {
    static final int LIMIT = 80;
    private static final int ANGLE_STEPS = 36;
    private static final int START_ANGLE_STEP = -3; // Begin 30 degrees above the horizontal.
    private static final double GAP = 0.068;
    private static final double TOLERANCE = 0.001;

    private CircleLayout() {}

    record Circle(double x, double y, double radius) {
        boolean contains(double pointX, double pointY) {
            return Math.hypot(pointX - x, pointY - y) <= radius;
        }

        Circle translate(double dx, double dy) {
            return new Circle(x + dx, y + dy, radius);
        }
    }

    static List<Circle> pack(List<Long> weights, double width, double height) {
        if (weights.isEmpty() || weights.getFirst() <= 0 || width <= 0 || height <= 0) {
            return List.of();
        }

        // All radii are relative to the largest planet. Scale the entire layout once at the end.
        var circles = new ArrayList<Circle>();
        circles.add(new Circle(0, 0, 1));
        double largest = weights.getFirst();
        for (int index = 1; index < Math.min(LIMIT, weights.size()); index++) {
            long weight = weights.get(index);
            if (weight <= 0) {
                break;
            }
            circles.add(nextCircle(circles, Math.sqrt(weight / largest), width / height));
        }
        return fitToCanvas(circles, width, height);
    }

    private static Circle nextCircle(List<Circle> placed, double radius, double aspectRatio) {
        double bestScore = Double.POSITIVE_INFINITY;
        double bestX = 0;
        double bestY = 0;
        for (Circle anchor : placed) {
            double distance = radius + anchor.radius + GAP;
            for (int step = 0; step < ANGLE_STEPS; step++) {
                double angle = (step + START_ANGLE_STEP) * Math.TAU / ANGLE_STEPS;
                double x = anchor.x + distance * Math.cos(angle);
                double y = anchor.y + distance * Math.sin(angle);
                double score = x * x / (aspectRatio * aspectRatio) + y * y;
                if (score < bestScore && hasClearance(placed, radius, x, y)) {
                    bestX = x;
                    bestY = y;
                    bestScore = score;
                }
            }
        }
        if (!Double.isFinite(bestScore)) {
            throw new IllegalStateException("No tangent position found");
        }
        return new Circle(bestX, bestY, radius);
    }

    private static boolean hasClearance(List<Circle> placed, double radius, double x, double y) {
        for (var circle : placed) {
            double dx = x - circle.x;
            double dy = y - circle.y;
            double clearance = radius + circle.radius + GAP - TOLERANCE;
            if (dx * dx + dy * dy < clearance * clearance) {
                return false;
            }
        }
        return true;
    }

    private static List<Circle> fitToCanvas(List<Circle> circles, double width, double height) {
        double left = 0;
        double right = 0;
        double top = 0;
        double bottom = 0;
        for (var circle : circles) {
            left = Math.min(left, circle.x - circle.radius);
            right = Math.max(right, circle.x + circle.radius);
            top = Math.min(top, circle.y - circle.radius);
            bottom = Math.max(bottom, circle.y + circle.radius);
        }
        double scale = Math.min(width / (right - left), height / (bottom - top));
        double dx = (width - (right + left) * scale) / 2;
        double dy = (height - (bottom + top) * scale) / 2;
        return circles.stream()
                .map(circle -> new Circle(dx + scale * circle.x, dy + scale * circle.y, scale * circle.radius))
                .toList();
    }
}
