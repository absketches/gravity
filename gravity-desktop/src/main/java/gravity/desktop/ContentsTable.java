package gravity.desktop;

import javafx.animation.PauseTransition;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.value.ObservableValue;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.Tooltip;
import javafx.scene.control.skin.VirtualFlow;
import javafx.scene.shape.Circle;
import javafx.util.Duration;

import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;

final class ContentsTable extends ResultTable<EntryRow> {
    private static final PseudoClass ON_MAP = PseudoClass.getPseudoClass("map-hover");
    private final ObjectProperty<TableRow<EntryRow>> hoveredRow = new SimpleObjectProperty<>();
    private final ObjectProperty<EntryRow> mapEntry = new SimpleObjectProperty<>();
    private final PauseTransition reveal = new PauseTransition(Duration.millis(180));

    ContentsTable(Consumer<EntryRow> inspect, Runnable back) {
        setId("contents");
        setAccessibleText("Contents. Press Enter to inspect a row, or Backspace to go up.");
        onInspect(inspect, back);
        reveal.setOnFinished(_ -> revealMapEntry());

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

    @Override
    TableRow<EntryRow> createRow() {
        var row = new TableRow<EntryRow>();
        row.hoverProperty().addListener((_, _, inside) -> {
            if (inside) {
                hoveredRow.set(row);
            } else if (hoveredRow.get() == row) {
                hoveredRow.set(null);
            }
        });
        // Virtual rows change items as the table scrolls. Match the exact ZIP occurrence.
        row.itemProperty().flatMap(item -> mapEntry.map(entry -> entry == item))
                .orElse(false).when(row.sceneProperty().isNotNull())
                .subscribe(active -> row.pseudoClassStateChanged(ON_MAP, active));
        return row;
    }

    ObservableValue<EntryRow> hoveredEntry() {
        return hoveredRow.flatMap(TableRow::itemProperty);
    }

    void highlight(EntryRow entry) {
        mapEntry.set(entry);
        reveal.stop();
        if (entry != null) {
            // Don't chase the pointer as it crosses several planets.
            reveal.playFromStart();
        }
    }

    private void revealMapEntry() {
        // VirtualFlow scrolls only as far as necessary, preserving selection and keyboard focus.
        if (lookup(".virtual-flow") instanceof VirtualFlow<?> flow) {
            for (int i = 0; i < getItems().size(); i++) {
                if (getItems().get(i) == mapEntry.get()) {
                    flow.scrollTo(i);
                    return;
                }
            }
        }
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
