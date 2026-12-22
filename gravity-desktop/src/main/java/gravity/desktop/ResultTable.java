package gravity.desktop;

import javafx.animation.PauseTransition;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.concurrent.Task;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.util.Duration;

import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

import static gravity.desktop.Ui.label;

class ResultTable<T> extends TableView<T> {
    private static final int INLINE_ROW_LIMIT = 2_000;

    private final PauseTransition searchDelay = new PauseTransition(Duration.millis(150));
    private Task<TableRows<T>> pending;
    private Runnable sortRows = () -> {};
    private boolean focusWhenReady;

    ResultTable() {
        setColumnResizePolicy(CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        setFixedCellSize(42);
        setSortPolicy(_ -> {
            sortRows.run();
            return true;
        });
    }

    TableRow<T> createRow() {
        return new TableRow<>();
    }

    void onInspect(Consumer<T> inspect, Runnable back) {
        setRowFactory(_ -> {
            var row = createRow();
            row.setOnMouseClicked(event -> {
                if (!row.isEmpty() && event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 2) {
                    inspect.accept(row.getItem());
                }
            });
            return row;
        });
        setOnKeyPressed(event -> {
            var selected = getSelectionModel().getSelectedItem();
            if (event.getCode() == KeyCode.ENTER && selected != null) {
                inspect.accept(selected);
                event.consume();
            } else if (event.getCode() == KeyCode.BACK_SPACE) {
                back.run();
                event.consume();
            }
        });
    }

    boolean isUpdating() {
        return pending != null;
    }

    void showRows(List<T> rows, String emptyMessage) {
        showRows(rows.size(), () -> rows, emptyMessage, _ -> {});
    }

    void showRows(int sourceSize, Supplier<List<T>> select, String emptyMessage, Consumer<List<T>> onDisplay) {
        sortRows = () -> refresh(sourceSize, select, emptyMessage, onDisplay, false);
        refresh(sourceSize, select, emptyMessage, onDisplay, true);
    }

    private void refresh(int sourceSize, Supplier<List<T>> select, String emptyMessage,
                         Consumer<List<T>> onDisplay, boolean newQuery) {
        searchDelay.stop();
        searchDelay.setOnFinished(null);
        if (pending != null) {
            pending.cancel();
            pending = null;
        }
        Comparator<T> order = columnOrder();
        if (sourceSize <= INLINE_ROW_LIMIT) {
            display(TableRows.order(select.get(), order), emptyMessage, onDisplay);
            return;
        }

        var task = new Task<TableRows<T>>() {
            @Override
            protected TableRows<T> call() {
                return TableRows.order(select.get(), order);
            }
        };
        pending = task;
        task.setOnSucceeded(_ -> {
            if (pending == task) {
                pending = null;
                display(task.getValue(), emptyMessage, onDisplay);
            }
        });
        task.setOnFailed(_ -> {
            if (pending == task) {
                pending = null;
                display(new TableRows<>(List.of(), List.of()), "Could not update results", onDisplay);
                System.getLogger(ResultTable.class.getName()).log(System.Logger.Level.ERROR,
                        "Could not update results", task.getException());
            }
        });
        if (newQuery) {
            // Clearing rows inside the sort policy disrupts JavaFX's selection update.
            getItems().clear();
            setPlaceholder(label("Updating…", "subtle"));
            searchDelay.setOnFinished(_ -> {
                searchDelay.setOnFinished(null);
                Thread.ofVirtual().name("table-search").start(task);
            });
            searchDelay.playFromStart();
        } else {
            Thread.ofVirtual().name("table-sort").start(task);
        }
    }

    // Snapshot the column state on the JavaFX thread. All columns in this table compare whole rows.
    @SuppressWarnings("unchecked")
    private Comparator<T> columnOrder() {
        Comparator<T> order = null;
        for (var column : getSortOrder()) {
            var next = (Comparator<T>) column.getComparator();
            if (column.getSortType() == TableColumn.SortType.DESCENDING) {
                next = next.reversed();
            }
            order = order == null ? next : order.thenComparing(next);
        }
        return order;
    }

    private void display(TableRows<T> rows, String emptyMessage, Consumer<List<T>> onDisplay) {
        // Changing the column order does not require another pass through the original report.
        List<T> ranked = rows.ranked();
        sortRows = () -> refresh(ranked.size(), () -> ranked, emptyMessage, onDisplay, false);
        setPlaceholder(label(emptyMessage, "subtle"));
        int selectedIndex = rows.indexOfSelection(getSelectionModel().getSelectedItem());
        getItems().setAll(rows.displayed());
        if (selectedIndex >= 0) {
            getSelectionModel().clearAndSelect(selectedIndex);
            scrollTo(selectedIndex);
        } else {
            scrollTo(0);
        }
        onDisplay.accept(ranked);
        if (focusWhenReady) {
            focusWhenReady = false;
            focusFirstRow();
        }
    }

    void focusFirstRow() {
        if (pending != null) {
            focusWhenReady = true;
            return;
        }
        if (!getItems().isEmpty()) {
            getSelectionModel().selectFirst();
        }
        requestFocus();
    }

    // Sort on the underlying data even when different values round to the same display text.
    static <T> TableColumn<T, T> column(String title, Comparator<T> order) {
        var column = new TableColumn<T, T>(title);
        column.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue()));
        column.setComparator(order);
        column.setReorderable(false);
        return column;
    }

    static <T> TableColumn<T, T> fixedColumn(String title, int width, Comparator<T> order,
                                              Function<T, String> format) {
        return valueColumn(title, width, order, format, _ -> "");
    }

    static <T> TableColumn<T, T> valueColumn(String title, int width, Comparator<T> order,
                                             Function<T, String> format, Function<T, String> style) {
        var column = column(title, order);
        column.setMinWidth(width);
        column.setMaxWidth(width);
        column.setCellFactory(_ -> new TableCell<>() {
            private String currentStyle = "";

            @Override
            protected void updateItem(T row, boolean empty) {
                super.updateItem(row, empty);
                setText(empty ? null : format.apply(row));
                if (!currentStyle.isEmpty()) {
                    getStyleClass().remove(currentStyle);
                }
                currentStyle = empty ? "" : style.apply(row);
                if (!currentStyle.isEmpty()) {
                    getStyleClass().add(currentStyle);
                }
            }
        });
        return column;
    }

    static <T> TableColumn<T, T> pathColumn(String title, Function<T, String> path) {
        var column = column(title, Comparator.comparing(path));
        column.getStyleClass().add("names");
        column.setCellFactory(_ -> new TableCell<>() {
            private final Tooltip tooltip = new Tooltip();

            @Override
            protected void updateItem(T row, boolean empty) {
                super.updateItem(row, empty);
                setText(empty ? null : path.apply(row));
                tooltip.setText(getText());
                tooltip.setWrapText(true);
                tooltip.setMaxWidth(620);
                setTooltip(empty ? null : tooltip);
            }
        });
        return column;
    }
}
