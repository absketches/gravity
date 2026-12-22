package gravity.desktop;

import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
    void legendUsesTheFittedPlanetRadii() {
        var weights = List.of(4L << 20, 1L << 20, 256L << 10, 64L << 10);
        for (var subset : List.of(weights, weights.subList(1, weights.size()))) {
            for (double width : List.of(360.0, 980.0)) {
                var packed = CircleLayout.pack(subset, width, 460);
                var scale = new CircleLayout.Scale(subset.getFirst(), packed.getFirst().radius());
                var marks = scale.legend(28);
                assertEquals(4, marks.size());
                assertEquals(marks, scale.legend(28));
                assertTrue(marks.getLast().radius() <= 28);
                assertTrue(marks.getLast().radius() * Math.sqrt(2) > 28);
                for (int i = 0; i < packed.size(); i++) {
                    for (var mark : marks) {
                        double ratio = mark.radius() / packed.get(i).radius();
                        assertEquals((double) mark.bytes() / subset.get(i), ratio * ratio, EPSILON);
                    }
                }
            }
        }
    }

    @Test
    void legendDoublesRadiusForEachFourfoldIncreaseInBytes() {
        var scale = new CircleLayout.Scale(4L << 20, 40);
        var marks = scale.legend(40);
        assertEquals(List.of(
                new CircleLayout.Scale(64L << 10, 5),
                new CircleLayout.Scale(256L << 10, 10),
                new CircleLayout.Scale(1L << 20, 20),
                new CircleLayout.Scale(4L << 20, 40)), marks);
    }

    @Test
    void legendNeverRoundsUpOrDrawsFractionalBytes() {
        var scale = new CircleLayout.Scale(3, 32);
        assertEquals(List.of(new CircleLayout.Scale(2, scale.radiusFor(2))), scale.legend(28));
        assertTrue(new CircleLayout.Scale(1, 200).legend(28).isEmpty());
        var huge = new CircleLayout.Scale(Long.MAX_VALUE, 100);
        assertEquals(4, huge.legend(28).size());
        assertTrue(huge.legend(28).getLast().radius() <= 28);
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
}
