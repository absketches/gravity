package gravity.core;

import gravity.core.ContentIndex.Entry;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

import static gravity.core.ScanContext.checkCancelled;

/** Only verified entries participate. One entry may belong to both kinds of group. */
public record DuplicateReport(ContentIndex index, int verified, int total,
                              List<Group> identical, List<Group> conflicts) {
    public record Group(String key, List<Entry> members) {
        public Group {
            members = List.copyOf(members);
        }
    }

    public DuplicateReport {
        identical = List.copyOf(identical);
        conflicts = List.copyOf(conflicts);
    }

    public static DuplicateReport find(ContentIndex index) {
        return find(index, () -> false);
    }

    public static DuplicateReport find(ContentIndex index, BooleanSupplier cancelled) {
        checkCancelled(cancelled);
        var byHash = new LinkedHashMap<String, List<Entry>>();
        var byPath = new LinkedHashMap<String, List<Entry>>();
        int total = 0;
        int verified = 0;
        var entries = index.root().allEntries().iterator();
        while (entries.hasNext()) {
            checkCancelled(cancelled);
            Entry entry = entries.next();
            total++;
            if (entry.sha256().isPresent()) {
                verified++;
                String hash = entry.sha256().orElseThrow();
                byHash.computeIfAbsent(hash, _ -> new ArrayList<>(1)).add(entry);
                byPath.computeIfAbsent(entry.location().logicalPath(), _ -> new ArrayList<>(1)).add(entry);
            }
        }

        var identical = repeatedGroups(byHash, _ -> true, cancelled);
        var conflicts = repeatedGroups(byPath, members -> hasDifferentContents(members, cancelled), cancelled);
        checkCancelled(cancelled);
        return new DuplicateReport(index, verified, total, identical, conflicts);
    }

    private static List<Group> repeatedGroups(Map<String, List<Entry>> groups, Predicate<List<Entry>> include,
                                               BooleanSupplier cancelled) {
        var repeated = new ArrayList<Group>();
        groups.forEach((key, members) -> {
            checkCancelled(cancelled);
            if (members.size() > 1 && include.test(members)) {
                repeated.add(new Group(key, members));
            }
        });
        return repeated;
    }

    private static boolean hasDifferentContents(List<Entry> members, BooleanSupplier cancelled) {
        var firstHash = members.getFirst().sha256();
        for (int i = 1; i < members.size(); i++) {
            checkCancelled(cancelled);
            if (!firstHash.equals(members.get(i).sha256())) {
                return true;
            }
        }
        return false;
    }
}
