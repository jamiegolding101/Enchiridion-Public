package au.equinoxsolstice.enchiridion.dev;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** These examples use fictional private names and never open a journal. */
public final class DraftListChecks {
    private static void check(boolean passed, String example) {
        if (!passed) throw new AssertionError(example);
    }

    private static ReportDraft example(int id, String name, String saved) {
        String key = ReportDraft.PREFIX + "00000000-0000-0000-0000-00000000000" + id;
        return new ReportDraft(key, name, "Body only", saved);
    }

    public static void main(String[] args) {
        String time = "2026-12-29T23:00:00Z";
        ReportDraft first = example(1, "GP [2]", time);
        ReportDraft second = example(2, "GP [2]", time);
        ReportDraft newest = example(3, "Café visit", "2026-12-29T23:00:00.150Z");
        List<ReportDraft> list = new ArrayList<>(Arrays.asList(second, newest, first));
        list.sort(DraftListItem.NEWEST_FIRST);
        check(list.get(0) == newest, "fractional second is newer");
        check(list.get(1) == first && list.get(2) == second, "deterministic order for ties");

        ZoneId local = ZoneId.of("Australia/Sydney");
        DraftListItem visit = new DraftListItem(newest, 1, local);
        DraftListItem gp = new DraftListItem(first, 2, local);
        DraftListItem other = new DraftListItem(second, 3, local);
        check(visit.matches("  CAFE\u0301  "), "accent composed differently by the keyboard");
        check(gp.matches("p [2]") && !gp.matches(".*"), "literal partial search");
        check(!gp.matches("Body only") && !gp.matches("Draft 2"), "only private names match");
        check(!gp.matches("absent") && gp.matches("  "), "clearing a miss restores the row");
        check(!gp.description.equals(other.description), "same-minute copies stay distinct");
        check(gp.description.contains(first.title) && gp.description.contains(gp.saved), "confirm the chosen row");
        check(!gp.description.contains(first.text) && !gp.description.contains(first.key), "no body or key in prompt");
        check(!gp.saved.equals(new DraftListItem(first, 2, ZoneId.of("UTC")).saved), "local time");
        java.util.Set<String> repeated = DraftListItem.repeatedNames(list);
        check(gp.hasDuplicate(repeated) && other.hasDuplicate(repeated), "both duplicates identified");
        check(!visit.hasDuplicate(repeated), "unrelated name is distinct");
        check(gp.number == 2 && other.number == 3, "numbers match the unfiltered list");
        check(visit.hasDuplicate(DraftListItem.repeatedNames(Arrays.asList(newest,
            example(4, "  CAFE\u0301 VISIT  ", time)))), "case and accent equivalent duplicates");
        check(!gp.hasDuplicate(DraftListItem.repeatedNames(Arrays.asList(newest, second))),
            "no stale duplicate warning after removal");
        check(gp.actionName(true).equals("draft 2 · GP [2]"), "number before repeated private name");
        check(other.actionName(true).equals("draft 3 · GP [2]"), "same name, distinct open buttons");
        check(visit.actionName(false).equals(newest.title), "unique button keeps its short name");
        check(visit.actionDescription(false).equals(visit.description), "unique speech unchanged");
        String longName = "A".repeat(1500);
        DraftListItem longCopy = new DraftListItem(example(5, longName, time), 12, local);
        String spoken = longCopy.actionDescription(true);
        check(spoken.startsWith("draft 12 · " + longName), "number heard before a long name");
        check(!spoken.contains("Body only") && !spoken.contains(ReportDraft.PREFIX), "no body or key read aloud");
        System.out.println("DraftListChecks passed 21 private list checks");
    }
}
