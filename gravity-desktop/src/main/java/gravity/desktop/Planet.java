package gravity.desktop;

import java.util.List;

/** A fitted map entry. Its pointer target can be larger than its measured disk. */
record Planet(EntryRow entry, CircleLayout.Circle circle) {
    static final double LOCATOR_RADIUS = 7;

    static Planet at(List<Planet> planets, double x, double y) {
        Planet nearest = null;
        double closest = Double.POSITIVE_INFINITY;
        for (Planet planet : planets) {
            var circle = planet.circle();
            double distance = Math.hypot(x - circle.x(), y - circle.y());
            // A direct hit wins, even inside another planet's locator.
            if (distance <= circle.radius()) {
                return planet;
            }
            if (distance <= LOCATOR_RADIUS && distance < closest) {
                nearest = planet;
                closest = distance;
            }
        }
        return nearest;
    }
}
