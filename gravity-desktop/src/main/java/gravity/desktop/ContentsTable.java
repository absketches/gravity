package gravity.desktop;

import javafx.geometry.Pos;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.Tooltip;
import javafx.scene.shape.Circle;

import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;

final class ContentsTable extends ResultTable<EntryRow> {
    ContentsTable(Consumer<EntryRow> inspect, Runnable back) {
        setId("contents");
        setAccessibleText("Contents. Press Enter to inspect a row, or Backspace to go up.");
        onInspect(inspect, back);

        var bySize = Comparator.comparingLong(EntryRow::bytes);
        var entries = fixedColumn("Entries", 74,
                Comparator.comparingInt((EntryRow row) -> row.node().metrics().entries()),
                row -> Format.count(row.node().metrics().entries()));
        var size = fixedColumn("Size", 101, bySize, row -> Format.size(row.bytes()));
        var share = fixedColumn("Share", 76, bySize, EntryRow::share);
        getColumns().addAll(List.of(nameColumn(), entries, size, share));
        size.setSortType(TableColumn.SortType.DESCENDING);
        getSortOrder().add(size);
    }

    private static TableColumn<EntryRow, EntryRow> nameColumn() {
        var column = column("Name", Comparator.comparing((EntryRow row) -> row.node().name(), String.CASE_INSENSITIVE_ORDER));
        column.getStyleClass().add("names");
        column.setCellFactory(_ -> new NameCell());
        return column;
    }

    private static final class NameCell extends TableCell<EntryRow, EntryRow> {
        private final Circle marker = new Circle(4.5);
        private final Tooltip tooltip = new Tooltip();

        NameCell() {
            setAlignment(Pos.CENTER_LEFT);
            setGraphicTextGap(10);
            tooltip.setMaxWidth(460);
            tooltip.setWrapText(true);
        }

        @Override
        protected void updateItem(EntryRow row, boolean empty) {
            super.updateItem(row, empty);
            if (empty) {
                setText(null);
                setGraphic(null);
                setTooltip(null);
                return;
            }

            var node = row.node();
            marker.setFill(PlanetPainter.color(row.rank()));
            tooltip.setText(node.kind() + "   ·   " + row.description());
            setGraphic(marker);
            setText(node.name() + (node.expandable() ? "  ›" : ""));
            setTooltip(tooltip);
        }
    }
}
