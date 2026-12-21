package gravity.desktop;

import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CircleLayoutTest {
    private static final double EPSILON = 1e-8;

    @Test
    void deterministicAndProportional() {
        var weights = List.of(81L, 36L, 9L, 4L, 1L, 0L);
        var result = CircleLayout.pack(weights, 620, 480);
        assertEquals(result, CircleLayout.pack(weights, 620, 480));
        assertEquals(5, result.size());
        for (int index = 0; index < result.size(); index++) {
            double ratio = result.get(index).radius() / result.getFirst().radius();
            assertEquals(weights.get(index) / 81.0, ratio * ratio, EPSILON);
        }
    }

    @Test
    void circlesFitWithoutOverlapAcrossAspectRatios() {
        var randomWeights = new Random(5).longs(150, 1, 1_000_000)
                .boxed().sorted(Comparator.reverseOrder()).toList();
        var equalWeights = Collections.nCopies(100, 1L);
        for (var weights : List.of(randomWeights, equalWeights)) {
            for (double width : List.of(200.0, 900.0, 1300.0)) {
                assertLayout(weights, width, 460);
            }
        }
    }

    private static void assertLayout(List<Long> weights, double width, double height) {
        var layout = CircleLayout.pack(weights, width, height);
        assertEquals(CircleLayout.LIMIT, layout.size());
        for (int index = 0; index < layout.size(); index++) {
            var circle = layout.get(index);
            assertTrue(circle.x() - circle.radius() >= -EPSILON && circle.x() + circle.radius() <= width + EPSILON);
            assertTrue(circle.y() - circle.radius() >= -EPSILON && circle.y() + circle.radius() <= height + EPSILON);
            for (var other : layout.subList(0, index)) {
                double distance = Math.hypot(circle.x() - other.x(), circle.y() - other.y());
                assertTrue(distance >= circle.radius() + other.radius());
            }
        }
    }

    @Test
    void noPositiveSizes() {
        assertTrue(CircleLayout.pack(List.of(), 500, 300).isEmpty());
        assertTrue(CircleLayout.pack(List.of(0L), 500, 300).isEmpty());
    }

    @Test
    void hitTestIncludesTheBoundaryAfterTranslation() {
        var circle = new CircleLayout.Circle(5, 7, 3).translate(10, 20);
        assertTrue(circle.contains(18, 27));
        assertFalse(circle.contains(18.01, 27));
    }
}
