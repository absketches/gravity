package gravity.desktop;

import gravity.core.EntryMetrics;
import org.junit.jupiter.api.Test;

import java.util.OptionalLong;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FormatTest {
    @Test
    void exactBytesUseSingularForOneByteInEitherDirection() {
        assertEquals("0 bytes", Format.byteCount(0));
        assertEquals("1 byte", Format.byteCount(1));
        assertEquals("1,024 bytes", Format.byteCount(1024));
        assertEquals("+1 byte", Format.exactDelta(OptionalLong.of(1)));
        assertEquals("-1 byte", Format.exactDelta(OptionalLong.of(-1)));
        assertEquals("Compressed      1 byte\nUncompressed      2 bytes",
                Format.entrySizes(new EntryMetrics(1, 2, 1)));
    }

    @Test
    void scaleLabelsUseWholeIecUnitsWithoutRounding() {
        assertEquals("1 B", Format.exactSize(1));
        assertEquals("128 KiB", Format.exactSize(128L << 10));
        assertEquals("1 MiB", Format.exactSize(1L << 20));
        assertEquals("1025 B", Format.exactSize(1025));
        assertEquals("4 EiB", Format.exactSize(1L << 62));
    }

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
