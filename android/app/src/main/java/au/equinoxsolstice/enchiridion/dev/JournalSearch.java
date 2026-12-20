package au.equinoxsolstice.enchiridion.dev;

import static au.equinoxsolstice.enchiridion.dev.JournalData.*;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.regex.*;
import org.json.JSONObject;

/** Read through the journal's normal draft and period rules. No separate index or search history. */
final class JournalSearch {
    private static final String[] WRITING = {"body", "intention", "step", "goals", "feel", "thanks", "happened",
        "well", "challenge", "nourish", "connect", "notice", "learn", "give", "helped", "support", "tomorrow",
        "plan", "improved", "how", "amount", "further", "better", "monthReview", "differences", "mitigate",
        "quarterReview", "best", "learnt", "next"};
    private static final String[] GOALS = {"tasks", "currentGoals", "goals", "intentions", "monthlyGoals"};

    static final class Hit {
        final Period period;
        final LocalDate date;
        final String field, excerpt;
        final int offset;
        Hit(Period p, LocalDate day, String key, String text, Matcher match) {
            period = p; date = day; field = key; offset = match.start();
            int left = Math.max(0, offset - 34), right = Math.min(text.length(), match.end() + 64);
            if (left > 0 && Character.isLowSurrogate(text.charAt(left))) left--;
            if (right < text.length() && Character.isLowSurrogate(text.charAt(right))) right++;
            excerpt = (left > 0 ? "…" : "") + text.substring(left, right).trim() + (right < text.length() ? "…" : "");
        }
        String heading() {
            return period.label + " · " + (period == Period.DAY ? date.format(DateTimeFormatter.ofPattern("d MMM uuuu")) : period.title(date));
        }
        boolean prompt() {
            return !field.isEmpty() && !field.equals("body") && !field.equals("intention") && !field.equals("step") && !field.equals("goals");
        }
    }

    final List<Hit> hits = new ArrayList<>();
    final Pattern phrase;
    int unreadable;

    JournalSearch(String query) {
        phrase = Pattern.compile(Pattern.quote(query), Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    }

    void scan(JournalData journal, Period type, LocalDate from, LocalDate to) {
        for (Period p : Period.values()) {
            if (type != null && p != type) continue;
            for (LocalDate day : journal.dates(p)) {
                if (Thread.currentThread().isInterrupted()) return;
                if (to != null && day.isAfter(to)) break;
                if (from != null && !p.shift(day, 1).isAfter(from)) continue;
                try {
                    Hit hit = match(p, day, journal.read(p, day));
                    if (hit != null) hits.add(hit);
                } catch (UnreadableEntry e) { unreadable++; }
            }
        }
        hits.sort(Comparator.comparing((Hit hit) -> hit.date).reversed());
    }

    // Only text that people entered, never raw JSON, hidden IDs, timestamps or model metadata.
    private Hit match(Period p, LocalDate day, JSONObject record) {
        for (String key : WRITING) {
            Object value = record.opt(key);
            if (!(value instanceof String)) continue;
            Hit hit = find(p, day, key, (String)value);
            if (hit != null) return hit;
        }
        for (JSONObject event : objects(array(record, "milestones"))) {
            Hit title = find(p, day, "", event.optString("title"));
            if (title != null) return title;
            Hit note = find(p, day, "", event.optString("note"));
            if (note != null) return note;
        }
        for (String key : GOALS) {
            for (JSONObject goal : objects(array(record, key))) {
                Hit hit = find(p, day, "", goal.optString("text"));
                if (hit != null) return hit;
            }
        }
        for (JSONObject meal : objects(array(record, "Food"))) {
            Hit hit = find(p, day, "", meal.optString("value"));
            if (hit != null) return hit;
        }
        JSONObject contact = record.optJSONObject("social");
        return contact == null ? null : find(p, day, "", contact.optString("who"));
    }

    private Hit find(Period p, LocalDate day, String key, String value) {
        Matcher match = phrase.matcher(value);
        return match.find() ? new Hit(p, day, key, value, match) : null;
    }
}
