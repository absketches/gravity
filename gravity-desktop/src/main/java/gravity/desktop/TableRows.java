package gravity.desktop;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CancellationException;

/** Column sorting must not change the order used to rank planets on the map. */
record TableRows<T>(List<T> ranked, List<T> displayed) {
    static <T> TableRows<T> order(List<T> rows, Comparator<T> order) {
        List<T> displayed = rows;
        if (order != null && rows.size() > 1) {
            displayed = new ArrayList<>(rows);
            displayed.sort(interruptible(order));
        }
        return new TableRows<>(rows, displayed);
    }

    int indexOfSelection(T selection) {
        if (selection == null) {
            return -1;
        }
        // Sorting keeps the original objects. Equal rows can represent distinct ZIP occurrences.
        for (int index = 0; index < displayed.size(); index++) {
            if (displayed.get(index) == selection) {
                return index;
            }
        }
        return -1;
    }

    static <T> Comparator<T> interruptible(Comparator<T> order) {
        return (left, right) -> {
            checkCancelled();
            return order.compare(left, right);
        };
    }

    static void checkCancelled() {
        if (Thread.currentThread().isInterrupted()) {
            throw new CancellationException();
        }
    }
}
