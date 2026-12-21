package gravity.desktop;

import gravity.core.ContentIndex.Entry;
import gravity.core.DuplicateReport;
import gravity.core.DuplicateReport.Group;
import javafx.geometry.Insets;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.Comparator;
import java.util.List;

import static gravity.desktop.ResultTable.fixedColumn;
import static gravity.desktop.ResultTable.pathColumn;
import static gravity.desktop.Ui.label;
import static gravity.desktop.Ui.row;

final class DuplicateView extends AnalysisView {
    private final DuplicateReport report;
    private final ResultTable<Group> groups = new ResultTable<>();
    private final ResultTable<Entry> members = new ResultTable<>();
    private final Label explanation = label("", "subtle");
    private final Label groupCount = label("", "badge");
    private final Label fileCount = label("", "badge");
    private final ToggleButton identicalContent;

    DuplicateView(DuplicateReport report, Runnable back) {
        this.report = report;
        identicalContent = Ui.option("Identical content   " + Format.count(report.identical().size()));
        var header = new VBox(filters());
        Ui.showWarnings(header, warnings(report.index()));
        setTop(header);
        setLeft(groupPanel());
        setCenter(memberPanel(back));
        setBottom(statusBar("Identical files can serve different purposes. "
                + "Check paths and loading order before removing anything."));
        configureGroupColumns();
    }

    @Override
    String title() {
        return "Duplicates   ·   " + report.index().file().getFileName();
    }

    private HBox filters() {
        var conflicts = Ui.option("Name conflicts   " + Format.count(report.conflicts().size()));
        var modes = Ui.optionBar(identicalContent, conflicts, this::configureGroupColumns);
        var search = searchBox("Search group paths", this::refreshGroups, groups);
        String coverage = Format.count(report.verified()) + " of " + Format.entryCount(report.total()) + " verified";
        var controls = row(18, modes, search, label(coverage, "scope"));
        controls.getStyleClass().add("navigation");
        return controls;
    }

    private VBox groupPanel() {
        groups.setAccessibleText("Select a group to view its files");
        groups.getSelectionModel().selectedItemProperty().addListener((_, _, group) -> showMembers(group));
        var panel = panel("Groups", groupCount, explanation, groups);
        panel.prefWidthProperty().bind(widthProperty().multiply(0.37));
        panel.setMinWidth(338);
        return panel;
    }

    private VBox memberPanel(Runnable back) {
        members.setAccessibleText("Files in selected group. Press Enter for full path and SHA-256.");
        members.onInspect(entry -> Ui.details(this, "Entry details", describe(entry)), back);
        var path = pathColumn("Entry path", (Entry entry) -> entry.location().displayPath());
        var size = fixedColumn("Uncompressed", 126, Comparator.comparingLong(DuplicateView::uncompressedBytes),
                entry -> Format.size(uncompressedBytes(entry)));
        var hash = fixedColumn("SHA-256 prefix", 131, Comparator.comparing(DuplicateView::verifiedHash),
                entry -> verifiedHash(entry).substring(0, 12));
        members.getColumns().addAll(List.of(path, size, hash));
        var hint = label("Double-click a row or press Enter for its full path and SHA-256.", "subtle");
        return panel("Files in group", fileCount, hint, members);
    }

    private static VBox panel(String title, Label count, Label caption, ResultTable<?> table) {
        var heading = new VBox(7, row(9, label(title, "title"), count), caption);
        heading.setPadding(new Insets(20, 20, 16, 20));
        var panel = new VBox(heading, table);
        panel.getStyleClass().add("panel");
        VBox.setVgrow(table, Priority.ALWAYS);
        return panel;
    }

    private void configureGroupColumns() {
        groups.getSortOrder().clear();
        var fileCountColumn = fixedColumn("Files", 72, Comparator.comparingInt((Group group) -> group.members().size()),
                group -> Format.count(group.members().size()));

        if (identicalContent.isSelected()) {
            explanation.setText("Matching SHA-256 across any paths.");
            var name = pathColumn("Example file", DuplicateView::exampleFileName);
            var size = fixedColumn("Size each", 108, Comparator.comparingLong(DuplicateView::bytesPerCopy),
                    group -> Format.size(bytesPerCopy(group)));
            groups.getColumns().setAll(List.of(name, size, fileCountColumn));
            size.setSortType(TableColumn.SortType.DESCENDING);
            groups.getSortOrder().add(size);
        } else {
            explanation.setText("Same class or resource path, different bytes.");
            var path = pathColumn("Logical path", Group::key);
            groups.getColumns().setAll(List.of(path, fileCountColumn));
            groups.getSortOrder().add(path);
        }
        refreshGroups();
    }

    private void refreshGroups() {
        String query = query();
        var source = identicalContent.isSelected() ? report.identical() : report.conflicts();
        String emptyMessage = query.isEmpty() ? "No groups among verified entries" : "No matching groups";
        groupCount.setText("…");
        groups.showRows(report.total(), () -> matchingGroups(source, query), emptyMessage, this::showGroupCount);
    }

    private void showGroupCount(List<Group> visible) {
        groupCount.setText(Format.count(visible.size()));
        if (visible.isEmpty()) {
            showMembers(null);
        } else if (groups.getSelectionModel().isEmpty()) {
            groups.getSelectionModel().selectFirst();
        }
    }

    private static List<Group> matchingGroups(List<Group> groups, String query) {
        if (query.isEmpty()) {
            return groups;
        }
        return groups.stream()
                .filter(group -> group.members().stream().anyMatch(entry -> matches(entry.location(), query)))
                .toList();
    }

    private void showMembers(Group group) {
        List<Entry> entries = group == null ? List.of() : group.members();
        fileCount.setText(Format.count(entries.size()));
        members.showRows(entries, "Select a group to inspect its files");
    }

    private static String exampleFileName(Group group) {
        return group.members().getFirst().location().fileName();
    }

    private static long bytesPerCopy(Group group) {
        return uncompressedBytes(group.members().getFirst());
    }

    private static long uncompressedBytes(Entry entry) {
        return entry.metrics().uncompressed();
    }

    private static String verifiedHash(Entry entry) {
        return entry.sha256().orElseThrow();
    }
}
