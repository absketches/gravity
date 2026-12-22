package gravity.desktop;

import gravity.core.ArchiveNode;
import gravity.core.ArtifactReport;
import gravity.core.SizeMetric;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.OptionalLong;

import static gravity.desktop.Ui.button;
import static gravity.desktop.Ui.icon;
import static gravity.desktop.Ui.label;
import static gravity.desktop.Ui.row;
import static gravity.desktop.Ui.space;

final class Inspector extends BorderPane {
    private final ArtifactReport report;
    private Inspection inspection;

    private final TextField search = new TextField();
    private final Label visibleCount = label("", "badge");
    private final Label sizeSummary = label("", "scope");
    private final Label mapCaption = label("", "subtle");
    private final ContentsTable table = new ContentsTable(this::inspectEntry, this::back);
    private final PlanetView planets = new PlanetView(this::inspectEntry, table::highlight);
    private final HBox breadcrumbs = row(9);
    private final Button back = button("", "square", this::back);

    Inspector(ArtifactReport report) {
        this.report = report;
        inspection = Inspection.start(report.root());
        table.hoveredEntry().subscribe(planets::highlight);

        setTop(header());
        setRight(contentsPanel());
        setCenter(planets);
        setBottom(statusBar(mapCaption, report.overhead()));
        refreshBreadcrumbs();
        refreshSizeSummary();
        refreshContents();
    }

    Path file() {
        return report.file();
    }

    void focusSearch() {
        search.requestFocus();
        search.selectAll();
    }

    void back() {
        int parentLevel = inspection.trail().size() - 2;
        if (parentLevel >= 0) {
            navigate(inspection.ancestor(parentLevel));
        }
    }

    private VBox header() {
        var toggle = Ui.metricSelector(metric -> {
            inspection = inspection.withMetric(metric);
            refreshSizeSummary();
            refreshContents();
        });
        var diskSize = statistic("On disk", Format.size(report.diskBytes()));
        diskSize.setAccessibleText(Format.byteCount(report.diskBytes()) + " on disk");
        var stats = row(36, diskSize,
                statistic("Class files", Format.count(report.classFiles())),
                statistic("Resources", Format.count(report.resources())),
                statistic("Bundled JARs", Format.count(report.bundledJars())), space(), toggle);
        stats.getStyleClass().add("stats");

        var header = new VBox(stats);
        Ui.showWarnings(header, report.warnings());
        back.setGraphic(icon(Ui.BACK_ICON_PATH));
        back.setAccessibleText("Back to parent");
        var navigation = row(12, back, breadcrumbs, space(), sizeSummary);
        navigation.getStyleClass().add("navigation");
        header.getChildren().add(navigation);
        return header;
    }

    private static VBox statistic(String name, String value) {
        var box = new VBox(4, label(name, "stat-name"), label(value, "stat-value"));
        box.setMinWidth(Region.USE_PREF_SIZE);
        return box;
    }

    private VBox contentsPanel() {
        var searchBox = Ui.searchBox(search, "Search this level", this::refreshContents);
        search.setOnAction(_ -> table.focusFirstRow());
        var heading = row(9, label("Contents", "title"), visibleCount);
        var controls = new VBox(15, heading, searchBox);
        controls.setPadding(new Insets(20, 20, 16, 20));

        var hint = label("Hover to match. Click a planet, double-click a row or press Enter.", "subtle");
        hint.setWrapText(true);
        hint.setPadding(new Insets(12, 16, 12, 20));
        VBox.setVgrow(table, Priority.ALWAYS);
        var panel = new VBox(controls, table, hint);
        panel.getStyleClass().add("panel");
        panel.prefWidthProperty().bind(widthProperty().multiply(0.405));
        panel.setMinWidth(400);
        panel.setMaxWidth(620);
        return panel;
    }

    private static HBox statusBar(Label caption, OptionalLong overhead) {
        var status = row(12, caption, space());
        overhead.ifPresent(bytes -> {
            var size = label("ZIP overhead   " + Format.size(bytes), "subtle");
            size.setTooltip(new Tooltip("On-disk size minus outer non-directory compressed entry bytes."));
            status.getChildren().add(size);
        });
        status.getStyleClass().add("status");
        return status;
    }

    private void refreshSizeSummary() {
        SizeMetric metric = inspection.metric();
        long total = inspection.totalBytes();
        String scope = inspection.insideArchive() ? "  internal " : "  ";
        sizeSummary.setText(Format.size(total) + scope + metric.name().toLowerCase(Locale.ROOT) + " in view");
        sizeSummary.setTooltip(new Tooltip(Format.byteCount(total) + " across this level, before filtering"));
    }

    private void refreshBreadcrumbs() {
        List<ArchiveNode> trail = inspection.trail();
        back.setDisable(trail.size() == 1);
        var links = breadcrumbs.getChildren();
        links.setAll(breadcrumb(0));
        if (trail.size() > 3) {
            links.addAll(label("›", "separator"), label("…", "subtle"));
        }
        for (int level = Math.max(1, trail.size() - 2); level < trail.size(); level++) {
            links.addAll(label("›", "separator"), breadcrumb(level));
        }

        var coordinates = inspection.current().coordinates();
        if (!coordinates.isEmpty()) {
            links.add(button("Maven info", "crumb", () -> Ui.details(this, "Maven metadata found",
                    "Possible coordinates from pom.properties. Individual classes may have other origins.\n\n"
                            + String.join("\n", coordinates))));
        }
    }

    private Button breadcrumb(int level) {
        var trail = inspection.trail();
        String title = trail.get(level).name();
        String style = level == trail.size() - 1 ? "here" : "crumb";
        var link = button(title, style, () -> navigate(inspection.ancestor(level)));
        link.setMinWidth(40);
        link.setMaxWidth(215);
        link.setTooltip(new Tooltip(title));
        return link;
    }

    private void refreshContents() {
        Inspection level = inspection;
        String query = search.getText();
        table.showRows(level.rowCount(), () -> level.matching(query), emptyMessage(), this::showPlanets);
        if (table.isUpdating()) {
            visibleCount.setText("…");
            planets.show(List.of(), "Updating…");
            mapCaption.setText("");
        }
    }

    private void showPlanets(List<EntryRow> visible) {
        String emptyMessage = visible.isEmpty() ? emptyMessage() : "No bytes in this metric";
        visibleCount.setText(Format.count(visible.size()));
        int shown = planets.show(visible, emptyMessage);
        mapCaption.setText(Format.count(shown) + " of " + Format.count(inspection.rowCount())
                + " shown on map     ·     Area shows file size     ·     Share of all bytes at this level");
    }

    private String emptyMessage() {
        if (inspection.rowCount() == 0) {
            return inspection.current().directoryComplete() ? "This archive is empty" : "No entries available";
        }
        return "No matching entries";
    }

    private void navigate(Inspection next) {
        inspection = next;
        refreshBreadcrumbs();
        refreshSizeSummary();
        if (search.getText().isEmpty()) {
            refreshContents();
        } else {
            search.clear(); // The text listener refreshes the new level.
        }
        table.focusFirstRow();
    }

    private void inspectEntry(EntryRow row) {
        var node = row.node();
        if (node.expandable()) {
            navigate(inspection.enter(node));
            return;
        }
        String details = node.path() + "\n\n" + Format.entrySizes(node.metrics());
        if (node.kind() == ArchiveNode.Kind.ARCHIVE) {
            details += "\n\nContents unavailable. See the scan warnings for details.";
        }
        Ui.details(this, node.name(), details);
    }
}
