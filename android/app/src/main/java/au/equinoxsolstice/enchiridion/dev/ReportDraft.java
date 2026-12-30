package au.equinoxsolstice.enchiridion.dev;

import java.time.Instant;
import java.util.UUID;
import org.json.JSONObject;

/** Separate, explicitly saved report snapshots; no automatic journal text extraction. */
final class ReportDraft {
    static final String PREFIX = "report/";
    static final int MAX_TEXT = 25000;
    final String key, title, text, updated;
    ReportDraft(String key, String title, String text, String updated) {
        if (!key.startsWith(PREFIX) || !key.equals(PREFIX + UUID.fromString(key.substring(PREFIX.length()))))
            throw new IllegalArgumentException("Invalid report ID");
        if (title.trim().isEmpty() || title.length() > 1500 || text.trim().isEmpty() || text.length() > MAX_TEXT)
            throw new IllegalArgumentException("Invalid report length");
        Instant.parse(updated);
        this.key = key; this.title = title; this.text = text; this.updated = updated;
    }
    static ReportDraft create(String title, String text) {
        return new ReportDraft(PREFIX + UUID.randomUUID(), title.trim(), text, Instant.now().toString());
    }
    ReportDraft edit(String text) { return edit(title, text); }

    // The private label is independent of the reviewed report and never changes its identity.
    ReportDraft edit(String newTitle, String newText) {
        return new ReportDraft(key, newTitle.trim(), newText, Instant.now().toString());
    }
    static ReportDraft read(String key, String json) {
        JSONObject obj = JournalData.parse(json);
        if (!(obj.opt("title") instanceof String) || !(obj.opt("text") instanceof String) || !(obj.opt("updated") instanceof String))
            throw new IllegalArgumentException("Invalid report fields");
        return new ReportDraft(key, obj.optString("title"), obj.optString("text"), obj.optString("updated"));
    }
    // The list can outlive the snapshot it displayed. Compare the actual fields
    // so that harmless changes to JSON formatting do not hide a valid draft.
    boolean matchesStored(String stored) {
        if (stored == null) return false;
        try {
            ReportDraft current = read(key, stored);
            return title.equals(current.title) && text.equals(current.text) && updated.equals(current.updated);
        } catch (RuntimeException invalidDraft) {
            return false;
        }
    }

    String json() {
        JSONObject obj = new JSONObject();
        JournalData.put(obj, "title", title);
        JournalData.put(obj, "text", text);
        JournalData.put(obj, "updated", updated);
        return obj.toString();
    }
}
