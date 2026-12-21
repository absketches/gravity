package gravity.desktop;

import gravity.core.ContentIndex;
import gravity.core.ContentIndex.Entry;
import gravity.core.ContentIndex.Location;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

abstract class AnalysisView extends BorderPane {
    private final TextField search = new TextField();

    abstract String title();

    final void focusSearch() {
        search.requestFocus();
        search.selectAll();
    }

    final HBox searchBox(String prompt, Runnable refresh, ResultTable<?> results) {
        search.setOnAction(_ -> results.focusFirstRow());
        return Ui.searchBox(search, prompt, refresh);
    }

    final String query() {
        return search.getText().strip().toLowerCase(Locale.ROOT);
    }

    static boolean matches(Location location, String query) {
        TableRows.checkCancelled();
        return query.isEmpty() || location.displayPath().toLowerCase(Locale.ROOT).contains(query)
                || location.path().toLowerCase(Locale.ROOT).contains(query);
    }

    static HBox statusBar(String message) {
        var bar = Ui.row(12, Ui.label(message, "subtle"));
        bar.getStyleClass().add("status");
        return bar;
    }

    static List<String> warnings(ContentIndex... indexes) {
        var messages = new ArrayList<String>();
        for (ContentIndex index : indexes) {
            for (String warning : index.warnings()) {
                messages.add(index.file().getFileName() + "   ·   " + warning);
            }
        }
        return messages;
    }

    static String describe(Entry entry) {
        return entry.location().displayPath()
                + "\n" + Format.entrySizes(entry.metrics())
                + "\nSHA-256      " + entry.sha256().orElse("Unverified");
    }
}
