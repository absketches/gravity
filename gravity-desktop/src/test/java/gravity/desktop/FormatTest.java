package gravity.desktop;

import org.junit.jupiter.api.Test;

import java.util.OptionalLong;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FormatTest {
    @Test
    void displaysBytesAndIecUnits() {
        assertEquals("0 B", Format.size(0));
        assertEquals("1.00 KiB", Format.size(1024));
        assertEquals("1.00 MiB", Format.size(1L << 20));
        assertEquals("8.00 EiB", Format.size(Long.MAX_VALUE));
    }

    @Test
    void formatsGrowthShrinkageAndZero() {
        assertEquals("+1.00 KiB", Format.delta(1024));
        assertEquals("−3 B", Format.delta(-3));
        assertEquals("0 B", Format.delta(0));
    }

    @Test
    void distinguishesMissingDeltasFromMeasuredZero() {
        assertEquals("—", Format.delta(OptionalLong.empty()));
        assertEquals("Unknown", Format.exactDelta(OptionalLong.empty()));
        assertEquals("0 B", Format.delta(OptionalLong.of(0)));
        assertEquals("+1,024 bytes", Format.exactDelta(OptionalLong.of(1024)));
    }

    @Test
    void separatesTinySharesFromZeroAndMissingTotals() {
        assertEquals("—", Format.share(0, 0));
        assertEquals("0.0%", Format.share(0, 100));
        assertEquals("<0.1%", Format.share(1, 20_000));
    }
}
