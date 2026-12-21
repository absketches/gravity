package gravity.desktop;

import org.junit.jupiter.api.Test;

import java.util.Comparator;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class TableRowsTest {
    private record Row(String name) {}

    @Test
    void sortingRetainsTheSelectedOccurrenceAndTheOriginalRanking() {
        var selected = new Row("a");
        var ranked = List.of(new Row("b"), new Row("a"), selected);

        var sorted = TableRows.order(ranked, Comparator.comparing(Row::name));

        assertEquals(1, sorted.indexOfSelection(selected));
        assertEquals(0, sorted.indexOfSelection(ranked.get(1)));
        assertSame(selected, sorted.ranked().getLast());
        assertEquals(2, TableRows.order(ranked, null).indexOfSelection(selected));
    }

    @Test
    void filteringOutTheSelectionDoesNotSelectAnEqualRow() {
        var rows = TableRows.order(List.of(new Row("a")), null);
        assertEquals(-1, rows.indexOfSelection(new Row("a")));
    }
}
