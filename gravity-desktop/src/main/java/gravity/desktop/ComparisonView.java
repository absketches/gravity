package gravity.desktop;

import gravity.core.ArtifactComparison;
import gravity.core.ArtifactComparison.Change;
import gravity.core.ArtifactComparison.Status;
import gravity.core.ContentIndex;
import gravity.core.ContentIndex.Entry;
import gravity.core.SizeMetric;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Function;

import static gravity.desktop.ResultTable.fixedColumn;
import static gravity.desktop.ResultTable.pathColumn;
import static gravity.desktop.ResultTable.valueColumn;
import static gravity.desktop.Ui.label;
import static gravity.desktop.Ui.row;

final class ComparisonView extends AnalysisView {
    private final ArtifactComparison comparison;
    private final ResultTable<Change> table = new ResultTable<>();
    private final CheckBox includeNested = new CheckBox("Include nested entries");
    private final Label visibleCount = label("", "badge");
    private final ToggleButton changesOnly = Ui.option("Changes");
    private SizeMetric metric = SizeMetric.COMPRESSED;
    private final TableColumn<Change, Change> beforeColumn = sizeColumn("Before", Change::before);
    private final TableColumn<Change, Change> afterColumn = sizeColumn("After", Change::after);
    private final TableColumn<Change, Change> deltaColumn = fixedColumn("Delta", 122, byDelta(metric),
            change -> Format.delta(change.delta(metric)));

    ComparisonView(ArtifactComparison comparison, Runnable back) {
        this.comparison = comparison;
        var header = new VBox(statistics(), filters());
        Ui.showWarnings(header, warnings(comparison.before(), comparison.after()));
        setTop(header);
        setCenter(table);

        configureTable(back);
        setBottom(statusBar("Sizes apply within each ZIP. Double-click a row or press Enter "
                + "for exact bytes and SHA-256."));
        refreshChanges();
    }

    private void configureTable(Runnable back) {
        table.setAccessibleText("Entry changes. Press Enter for sizes and SHA-256.");
        table.onInspect(this::showChangeDetails, back);
        var path = pathColumn("Entry path", (Change change) -> change.location().displayPath());
        var status = valueColumn("Change", 155, Comparator.comparing(Change::status),
                change -> titleOf(change.status()), change -> change.status().name().toLowerCase(Locale.ROOT));
        table.getColumns().addAll(List.of(path, status, beforeColumn, afterColumn, deltaColumn));
    }

    @Override
    String title() {
        return "Artifact comparison";
    }

    private HBox statistics() {
        var change = label(Format.delta(comparison.diskDelta()), "stat-value");
        change.setTooltip(new Tooltip(Format.count(comparison.diskDelta()) + " bytes"));
        var delta = new VBox(4, label("Change on disk", "stat-name"), change);
        var toggle = Ui.metricSelector(selected -> {
            metric = selected;
            beforeColumn.setComparator(bySize(selected, Change::before));
            afterColumn.setComparator(bySize(selected, Change::after));
            deltaColumn.setComparator(byDelta(selected));
            table.refresh();
        });
        var stats = row(28, artifact("Before", comparison.before()), artifact("After", comparison.after()),
                delta, toggle);
        stats.getStyleClass().add("stats");
        return stats;
    }

    private static VBox artifact(String title, ContentIndex index) {
        var name = label(title + "   ·   " + index.file().getFileName(), "stat-name");
        name.setTooltip(new Tooltip(index.file().toString()));
        var size = label(Format.size(index.diskBytes()), "stat-value");
        size.setTooltip(new Tooltip(Format.count(index.diskBytes()) + " bytes on disk"));
        var box = new VBox(4, name, size);
        box.setPrefWidth(240);
        HBox.setHgrow(box, Priority.ALWAYS);
        return box;
    }

    private HBox filters() {
        var allEntries = Ui.option("All entries");
        var scope = Ui.optionBar(changesOnly, allEntries, this::refreshChanges);
        includeNested.setSelected(true);
        includeNested.setOnAction(_ -> refreshChanges());
        var search = searchBox("Search entry paths", this::refreshChanges, table);
        var filters = row(20, scope, includeNested, search, visibleCount);
        filters.getStyleClass().add("navigation");
        return filters;
    }

    private void refreshChanges() {
        String query = query();
        boolean hideUnchanged = changesOnly.isSelected();
        boolean showNested = includeNested.isSelected();
        List<Change> changes = comparison.changes();
        String emptyMessage = hideUnchanged && query.isEmpty()
                ? "No entry changes in this view" : "No matching entries";
        visibleCount.setText("…");
        table.showRows(changes.size(), () -> matchingChanges(changes, query, hideUnchanged, showNested),
                emptyMessage, rows -> visibleCount.setText(Format.entryCount(rows.size())));
    }

    private static List<Change> matchingChanges(List<Change> changes, String query,
                                                 boolean hideUnchanged, boolean showNested) {
        return changes.stream()
                .filter(change -> !hideUnchanged || change.status() != Status.UNCHANGED)
                .filter(change -> showNested || change.location().parent().isEmpty())
                .filter(change -> matches(change.location(), query))
                .toList();
    }

    private static Comparator<Change> byDelta(SizeMetric metric) {
        return Comparator.comparingLong(change -> change.delta(metric).orElse(Long.MIN_VALUE));
    }

    private static Comparator<Change> bySize(SizeMetric metric, Function<Change, Optional<Entry>> selectEntry) {
        return Comparator.comparingLong(change -> {
            var entry = selectEntry.apply(change);
            return entry.isPresent() ? metric.bytes(entry.get().metrics()) : -1;
        });
    }

    private TableColumn<Change, Change> sizeColumn(String title, Function<Change, Optional<Entry>> selectEntry) {
        return fixedColumn(title, 116, bySize(metric, selectEntry), change -> {
            var entry = selectEntry.apply(change);
            return entry.isPresent() ? Format.size(metric.bytes(entry.get().metrics())) : "—";
        });
    }

    private void showChangeDetails(Change change) {
        String before = change.before().map(AnalysisView::describe).orElse("No entry listed");
        String after = change.after().map(AnalysisView::describe).orElse("No entry listed");
        String delta = Format.exactDelta(change.delta(metric));
        String metricName = metric.name().toLowerCase(Locale.ROOT);
        String details = "Before   ·   " + before + "\n\nAfter   ·   " + after
                + "\n\n" + metricName + " delta      " + delta;
        Ui.details(this, titleOf(change.status()), details);
    }

    private static String titleOf(Status status) {
        return switch (status) {
            case ADDED -> "Added";
            case REMOVED -> "Removed";
            case CONTENT_CHANGED -> "Content changed";
            case SIZE_ONLY -> "Size only";
            case UNCHANGED -> "Unchanged";
            case UNVERIFIED -> "Unverified";
        };
    }
}
