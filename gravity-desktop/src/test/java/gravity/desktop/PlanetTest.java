package gravity.desktop;

import gravity.core.ArchiveNode;
import gravity.core.EntryMetrics;
import gravity.desktop.CircleLayout.Circle;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

class PlanetTest {
    private static Planet planet(String name, Circle circle, long bytes) {
        var node = new ArchiveNode(name, "assets/" + name, ArchiveNode.Kind.RESOURCE,
                new EntryMetrics(bytes, bytes, 1), EntryMetrics.ZERO, List.of(), List.of());
        return new Planet(new EntryRow(node, bytes, 4L << 20, 0), circle);
    }

    @Test
    void subpixelPlanetCanBePickedFromAWholePixelWithoutChangingItsRadius() {
        var tiny = planet("tiny", new Circle(560.54, 416.80, 0.095), 1);
        assertSame(tiny, Planet.at(List.of(tiny), 561, 417));
        assertSame(tiny, Planet.at(List.of(tiny), 555, 415));
        assertNull(Planet.at(List.of(tiny), 568, 417));
        assertEquals(0.095, tiny.circle().radius());
        assertEquals("assets/tiny\n1 byte  ·  <0.1%  ·  1 entry", tiny.entry().description());
    }

    @Test
    void directHitsWinAndOverlappingTargetsUseTheClosestCenter() {
        var large = planet("large", new Circle(0, 0, 20), 400);
        var first = planet("first", new Circle(22, 0, 1), 1);
        var second = planet("second", new Circle(30, 0, 1), 1);
        var planets = List.of(first, second, large);
        assertSame(large, Planet.at(planets, 20, 0));
        assertSame(first, Planet.at(planets, 25, 0));
        assertSame(first, Planet.at(planets, 26, 0));
        assertSame(second, Planet.at(planets, 27, 0));
        assertNull(Planet.at(planets, -21, 0));
    }

    @Test
    void hitTestIncludesTheBoundaryAfterTranslation() {
        var translated = planet("file", new Circle(5, 7, 8).translate(10, 20), 64);
        assertSame(translated, Planet.at(List.of(translated), 23, 27));
        assertNull(Planet.at(List.of(translated), 23.01, 27));
    }
}
