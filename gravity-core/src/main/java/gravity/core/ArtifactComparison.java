package gravity.core;

import gravity.core.ContentIndex.Entry;
import gravity.core.ContentIndex.Location;
import gravity.core.ContentIndex.Scope;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

/** Entry deltas belong to the containing ZIP. Only the on-disk delta applies to the whole artifact. */
public record ArtifactComparison(ContentIndex before, ContentIndex after, List<Change> changes) {
    public enum Status { ADDED, REMOVED, CONTENT_CHANGED, SIZE_ONLY, UNCHANGED, UNVERIFIED }

    public record Change(Optional<Entry> before, Optional<Entry> after, Status status) {
        public Location location() {
            if (after.isPresent()) {
                return after.get().location();
            }
            return before.orElseThrow().location();
        }

        public OptionalLong delta(SizeMetric metric) {
            if (status == Status.UNVERIFIED && (before.isEmpty() || after.isEmpty())) {
                return OptionalLong.empty();
            }
            long oldSize = before.isPresent() ? metric.bytes(before.get().metrics()) : 0;
            long newSize = after.isPresent() ? metric.bytes(after.get().metrics()) : 0;
            return OptionalLong.of(newSize - oldSize);
        }
    }

    public ArtifactComparison {
        changes = List.copyOf(changes);
    }

    public long diskDelta() {
        return after.diskBytes() - before.diskBytes();
    }

    public static ArtifactComparison compare(ContentIndex before, ContentIndex after) {
        return compare(before, after, () -> false);
    }

    public static ArtifactComparison compare(ContentIndex before, ContentIndex after, BooleanSupplier cancelled) {
        var comparison = new ComparisonContext(new ArrayList<>(), cancelled);
        compareScope(before.root(), after.root(), comparison);
        comparison.checkCancelled();
        return new ArtifactComparison(before, after, comparison.changes());
    }

    private record ComparisonContext(List<Change> changes, BooleanSupplier cancelled) {
        void checkCancelled() {
            ScanContext.checkCancelled(cancelled);
        }
    }

    private static void compareScope(Scope before, Scope after, ComparisonContext comparison) {
        comparison.checkCancelled();
        boolean complete = before.complete() && after.complete();
        var unmatchedAfter = groupByPath(after, comparison);
        for (var group : groupByPath(before, comparison).entrySet()) {
            List<Entry> previous = group.getValue();
            List<Entry> current = unmatchedAfter.remove(group.getKey());
            if (current == null) {
                for (Entry entry : previous) {
                    recordRemoval(entry, after.complete(), comparison);
                }
            } else if (previous.size() == 1 && current.size() == 1) {
                comparePair(previous.getFirst(), current.getFirst(), complete, comparison);
            } else {
                compareRepeatedPath(previous, current, complete, comparison);
            }
        }
        for (List<Entry> additions : unmatchedAfter.values()) {
            for (Entry entry : additions) {
                recordAddition(entry, before.complete(), comparison);
            }
        }
    }

    private static Map<String, List<Entry>> groupByPath(Scope scope, ComparisonContext comparison) {
        var groups = new LinkedHashMap<String, List<Entry>>();
        for (Entry entry : scope.entries()) {
            comparison.checkCancelled();
            groups.computeIfAbsent(entry.location().path(), _ -> new ArrayList<>(1)).add(entry);
        }
        return groups;
    }

    private record StoredContent(String sha256, long compressedBytes) {}
    private record Unmatched(List<Entry> before, List<Entry> after) {}

    private static void compareRepeatedPath(List<Entry> previous, List<Entry> current, boolean complete,
                                            ComparisonContext comparison) {
        // An unseen occurrence could be a better match. Only exact copies are certain in that case.
        var remaining = matchVerified(previous, current, ArtifactComparison::storedContent, comparison);
        boolean canPair = complete && canPairRemaining(remaining, comparison);
        if (canPair) {
            remaining = matchVerified(remaining.before(), remaining.after(), Entry::sha256, comparison);
        }

        var oldEntries = remaining.before().iterator();
        var newEntries = remaining.after().iterator();
        while (oldEntries.hasNext() && newEntries.hasNext()) {
            comparePair(oldEntries.next(), newEntries.next(), canPair, comparison);
        }
        while (oldEntries.hasNext()) {
            recordRemoval(oldEntries.next(), canPair, comparison);
        }
        while (newEntries.hasNext()) {
            recordAddition(newEntries.next(), canPair, comparison);
        }
    }

    private static boolean canPairRemaining(Unmatched entries, ComparisonContext comparison) {
        // With a complete listing, a leftover copy on just one side needs no digest to prove its presence.
        if (entries.before().isEmpty() || entries.after().isEmpty()) {
            return true;
        }
        return allVerified(entries.before(), comparison) && allVerified(entries.after(), comparison);
    }

    private static boolean allVerified(List<Entry> entries, ComparisonContext comparison) {
        for (Entry entry : entries) {
            comparison.checkCancelled();
            if (entry.sha256().isEmpty()) {
                return false;
            }
        }
        return true;
    }

    private static StoredContent storedContent(Entry entry) {
        return new StoredContent(entry.sha256().orElseThrow(), entry.metrics().compressed());
    }

    private static <K> Unmatched matchVerified(List<Entry> previous, List<Entry> current,
                                               Function<Entry, K> key, ComparisonContext comparison) {
        if (previous.isEmpty() || current.isEmpty()) {
            return new Unmatched(previous, current);
        }
        var positions = new HashMap<K, ArrayDeque<Integer>>();
        for (int i = 0; i < current.size(); i++) {
            comparison.checkCancelled();
            Entry entry = current.get(i);
            if (entry.sha256().isPresent()) {
                positions.computeIfAbsent(key.apply(entry), _ -> new ArrayDeque<>()).addLast(i);
            }
        }

        var matched = new boolean[current.size()];
        var unmatchedBefore = new ArrayList<Entry>();
        for (Entry entry : previous) {
            comparison.checkCancelled();
            var candidates = entry.sha256().isPresent() ? positions.get(key.apply(entry)) : null;
            if (candidates == null || candidates.isEmpty()) {
                unmatchedBefore.add(entry);
            } else {
                int position = candidates.removeFirst();
                matched[position] = true;
                comparePair(entry, current.get(position), true, comparison);
            }
        }
        var unmatchedAfter = new ArrayList<Entry>();
        for (int i = 0; i < current.size(); i++) {
            comparison.checkCancelled();
            if (!matched[i]) {
                unmatchedAfter.add(current.get(i));
            }
        }
        return new Unmatched(unmatchedBefore, unmatchedAfter);
    }

    private static void comparePair(Entry before, Entry after, boolean canPair, ComparisonContext comparison) {
        comparison.checkCancelled();
        Status status = classify(before, after);
        boolean ambiguous = !canPair && status != Status.UNCHANGED;
        comparison.changes().add(new Change(Optional.of(before), Optional.of(after),
                ambiguous ? Status.UNVERIFIED : status));

        if (ambiguous) {
            // Comparing children of the wrong two containers would invent further changes.
            for (Entry child : before.contents().entries()) {
                recordRemoval(child, false, comparison);
            }
            for (Entry child : after.contents().entries()) {
                recordAddition(child, false, comparison);
            }
        } else if (!before.contents().entries().isEmpty() || !after.contents().entries().isEmpty()) {
            compareScope(before.contents(), after.contents(), comparison);
        }
    }

    private static Status classify(Entry before, Entry after) {
        if (before.sha256().isEmpty() || after.sha256().isEmpty()) {
            return Status.UNVERIFIED;
        }
        if (!before.sha256().equals(after.sha256())) {
            return Status.CONTENT_CHANGED;
        }
        return before.metrics().equals(after.metrics()) ? Status.UNCHANGED : Status.SIZE_ONLY;
    }

    private static void recordAddition(Entry entry, boolean beforeComplete, ComparisonContext comparison) {
        comparison.checkCancelled();
        var status = beforeComplete ? Status.ADDED : Status.UNVERIFIED;
        comparison.changes().add(new Change(Optional.empty(), Optional.of(entry), status));
        for (Entry child : entry.contents().entries()) {
            recordAddition(child, beforeComplete, comparison);
        }
    }

    private static void recordRemoval(Entry entry, boolean afterComplete, ComparisonContext comparison) {
        comparison.checkCancelled();
        var status = afterComplete ? Status.REMOVED : Status.UNVERIFIED;
        comparison.changes().add(new Change(Optional.of(entry), Optional.empty(), status));
        for (Entry child : entry.contents().entries()) {
            recordRemoval(child, afterComplete, comparison);
        }
    }
}
