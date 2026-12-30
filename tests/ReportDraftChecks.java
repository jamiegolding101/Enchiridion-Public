package au.equinoxsolstice.enchiridion.dev;

/** Fictional snapshots only. A stale selection must never replace a newer draft. */
public final class ReportDraftChecks {
    private static void check(boolean result, String detail) {
        if (!result) throw new AssertionError(detail);
    }

    public static void main(String[] args) {
        ReportDraft selected = ReportDraft.create("Visit", "Question\nSecond line");
        check(selected.matchesStored(" " + selected.json()), "formatted snapshot");
        check(!selected.matchesStored(null), "deleted since listing");
        check(!selected.matchesStored("{}"), "missing fields");
        check(!selected.matchesStored("invalid"), "unreadable snapshot");
        ReportDraft edited = selected.edit("Revised question");
        check(!selected.matchesStored(edited.json()), "newer edit");
        check(edited.key.equals(selected.key), "edit keeps the original identity");
        check(ReportDraft.read(edited.key, edited.json()).text.equals("Revised question"), "saved edits reopen");
        ReportDraft renamed = new ReportDraft(selected.key, "New visit", selected.text, selected.updated);
        check(!selected.matchesStored(renamed.json()), "title changed");
        ReportDraft revised = new ReportDraft(selected.key, selected.title, selected.text, "2020-01-01T00:00:00Z");
        check(!selected.matchesStored(revised.json()), "timestamp changed");
        ReportDraft relabelled = edited.edit("  Follow-up  ", edited.text);
        check(relabelled.title.equals("Follow-up") && relabelled.key.equals(edited.key), "rename in place");
        check(relabelled.text.equals(edited.text), "private name stays out of the reviewed copy");
        check(!edited.matchesStored(relabelled.json()), "old snapshot invalid after rename");
        // Exercise separate private drafts through a save and reload cycle.
        ReportDraft gp = ReportDraft.create("GP private", "Discuss daily routines");
        ReportDraft psychologist = ReportDraft.create("Psychologist private", "Ask about sleep");
        java.util.Map<String,String> stored = new java.util.HashMap<>();
        stored.put(gp.key, gp.json());
        stored.put(psychologist.key, psychologist.json());
        ReportDraft reopened = ReportDraft.read(gp.key, stored.get(gp.key));
        stored.put(reopened.key, reopened.edit("Next GP", "Revised routines").json());
        check(stored.size() == 2, "separate appointments");
        check(psychologist.matchesStored(stored.get(psychologist.key)), "other appointment untouched");
        check(!gp.matchesStored(stored.get(gp.key)), "stale edit refused after reload");
        check(ReportDraft.read(gp.key, stored.get(gp.key)).text.equals("Revised routines"), "no private label in text");
        System.out.println("ReportDraftChecks passed 16 snapshot checks");
    }
}
