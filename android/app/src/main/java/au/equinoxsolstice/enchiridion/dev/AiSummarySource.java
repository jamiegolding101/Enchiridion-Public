package au.equinoxsolstice.enchiridion.dev;

import java.time.LocalDate;
import java.util.Iterator;
import java.util.HashMap;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/** Builds the exact prompt the user can review before sharing it with ChatGPT. */
final class AiSummarySource {
    private static final String[] HABIT_KEYS = {"Water", "Exercise", "Sleep", "Energy", "Mood", "Meditation"};
    private static final String[] HABIT_LABELS = {
        "Water (litres)", "Exercise (minutes)", "Sleep (hours)",
        "Energy (out of 10)", "Mood (out of 5)", "Meditation (minutes)"
    };
    private static final String[][] WRITING_FIELDS = {
        {"intention", "Daily intention"}, {"goals", "Earlier daily goals"}, {"step", "Small step"},
        {"body", "Free writing"}, {"feel", "How the day went"}, {"thanks", "Gratitude"},
        {"happened", "What happened"}, {"well", "What went well"}, {"challenge", "Challenges"},
        {"nourish", "Movement, food, water and rest"}, {"connect", "Connections"},
        {"notice", "What I noticed"}, {"learn", "Learning and practice"}, {"give", "Kindness and help"},
        {"helped", "What helped or got in the way"}, {"support", "Support, rest and boundaries"},
        {"tomorrow", "What might help tomorrow"}
    };

    static final class Preview {
        final String prompt;
        final LocalDate start, end;
        final int dayCount, reviewCount;
        final JournalRequests requests;
        final String discovery;
        final JournalQuestion question;
        final boolean fictional;

        Preview(Discovery finding) { this(finding, false); }

        Preview(Discovery finding, boolean example) {
            fictional = example;
            question = null;
            requests = new JournalRequests(finding);
            prompt = requests.prompt;
            start = finding.start;
            end = finding.end;
            dayCount = finding.pairs.size();
            reviewCount = 0;
            discovery = (example ? "Fictional example · " : "") + finding.kind.title;
        }

        private Preview(String records, LocalDate start, LocalDate end, int dayCount, int reviewCount, JournalQuestion question) {
            this.question = question;
            fictional = false;
            discovery = null;
            this.requests = question == null ? new JournalRequests(records) : question.requests();
            this.prompt = requests.prompt;
            this.start = start;
            this.end = end;
            this.dayCount = dayCount;
            this.reviewCount = reviewCount;
        }
    }

    private AiSummarySource() {}

    static Preview create(JournalData data, LocalDate end, boolean fullHistory,
                          boolean includeHabits, boolean includeWriting) {
        return selected(data, end, fullHistory ? 0 : 30, includeHabits, includeWriting, null, "");
    }

    // A quick summary never widens the date range or adds writing when logs are sparse.
    static Preview recentHabits(JournalData data, LocalDate end, int days) {
        if (days != 7 && days != 30) throw new IllegalArgumentException("Choose 7 or 30 days.");
        return selected(data, end, days, true, false, null, "");
    }

    static Preview question(JournalData data, LocalDate end, int days, boolean trackers, boolean writing,
                            String question, String context) {
        if (!trackers && !writing && !context.isEmpty()) {
            JournalQuestion follow = new JournalQuestion(question, "Previous exchange only. No new entries.",
                "No new records. Discuss the previous answer and its limitations only.", context);
            return new Preview("", end, end, 0, 0, follow);
        }
        return selected(data, end, days, trackers, writing, question, context);
    }

    static Preview yearQuestion(JournalData data, YearHistory.Year year, String summary,
                                YearHistory.Year earlier, String earlierSummary,
                                java.util.Set<LocalDate> selected, String text) {
        StringBuilder evidence = new StringBuilder(summary);
        LocalDate start = year.span.start;
        if (earlier != null) {
            if (!earlier.span.end.isBefore(start)) throw new IllegalArgumentException("Choose an earlier year.");
            evidence.append("\n").append(earlierSummary);
            start = earlier.span.start;
        }
        for (LocalDate date : new java.util.TreeSet<>(selected)) {
            if (!year.writing.contains(date)) throw new IllegalArgumentException("Check the selected writing dates.");
            String body = data.read(JournalData.Period.DAY,date).optString("body","").trim();
            if (body.isEmpty()) throw new IllegalArgumentException("Writing changed. Reopen Insights to refresh.");
            evidence.append("\n").append(date).append(" · Free writing · ").append(JSONObject.quote(body));
            if (evidence.length() > 48000) throw new IllegalArgumentException("Choose fewer writing dates. Nothing was sent.");
        }
        String scope = year.span.start.getYear() + (earlier == null ? "" : " and " + earlier.span.start.getYear())
            + " · " + (selected.isEmpty() ? "Figures only" : selected.size() + " selected free-writing dates")
            + " · No milestone details";
        JournalQuestion question = new JournalQuestion(text,scope,evidence.toString(),"");
        return new Preview("",start,year.span.end,selected.size(),0,question);
    }

    static Preview question(Discovery finding, String text) {
        JournalQuestion question = new JournalQuestion(text, finding.kind.title + " · group statistics only",
            finding.aggregateEvidence(), "");
        return new Preview("", finding.start, finding.end, 0, 0, question);
    }

    private static Preview selected(JournalData data, LocalDate end, int days, boolean includeHabits,
                                    boolean includeWriting, String question, String context) {
        boolean fullHistory = days == 0;
        if (!includeHabits && !includeWriting) {
            throw new IllegalArgumentException("Choose habits, daily writing, or both.");
        }

        LocalDate recentStart = fullHistory ? end : end.minusDays(days - 1L);
        LocalDate firstIncluded = null;
        JSONObject customHabits = includeHabits
            ? JournalData.parse(data.settings.getString("habits", "{}")) : new JSONObject();
        StringBuilder records = new StringBuilder();
        int count = 0;
        Map<String, String> names = new HashMap<>();
        for (LocalDate date : data.dates(JournalData.Period.DAY)) {
            if (date.isAfter(end)) break;
            if (!fullHistory && date.isBefore(recentStart)) continue;
            JSONObject entry = data.read(JournalData.Period.DAY, date);
            JSONObject habits = includeHabits ? habits(data, entry, customHabits) : new JSONObject();
            JSONObject writing = includeWriting ? writing(entry) : new JSONObject();
            if (includeWriting) {
                goals(entry, writing, "tasks", "Daily goals", names);
                outcomes(entry, writing, "done", "Goal updates", names);
            }
            if (habits.length() == 0 && writing.length() == 0) continue;

            JSONObject row = new JSONObject();
            JournalData.put(row, "date", date.toString());
            if (habits.length() > 0) JournalData.put(row, "habits", habits);
            if (writing.length() > 0) JournalData.put(row, "writing", writing);
            String encoded = row.toString();
            records.append(encoded).append('\n');
            if (firstIncluded == null) firstIncluded = date;
            count++;
        }
        int reviews = 0;
        if (includeWriting && fullHistory && question == null) {
            for (JournalData.Period period : JournalData.Period.values()) {
                if (period == JournalData.Period.DAY) continue;
                for (LocalDate date : data.dates(period)) {
                    if (date.isAfter(end)) break;
                    JSONObject entry = data.read(period, date);
                    JSONObject fields = writing(entry);
                    for (String key : new String[]{"improved","how","amount","further","better","plan","monthReview",
                            "differences","mitigate","quarterReview","best","learnt","next"}) {
                        Object raw = entry.opt(key);
                        if (raw instanceof String && !((String)raw).trim().isEmpty()) JournalData.put(fields,key,raw);
                    }
                    goals(entry, fields, "currentGoals", "Weekly goals", names);
                    goals(entry, fields, "goals", "Next week's goals", names);
                    goals(entry, fields, "intentions", "Monthly intentions", names);
                    goals(entry, fields, "monthlyGoals", "Monthly goals", names);
                    outcomes(entry, fields, "done", "Goal updates", names);
                    outcomes(entry, fields, "intentionsDone", "Intention updates", names);
                    outcomes(entry, fields, "weeklyAchievements", "Weekly achievements", names);
                    if (fields.length() == 0) continue;
                    JSONObject row = new JSONObject();
                    JournalData.put(row, "review", period.label);
                    JournalData.put(row, "periodStart", date.toString());
                    JournalData.put(row, "writing", fields);
                    records.append(row).append('\n');
                    if (firstIncluded == null || date.isBefore(firstIncluded)) firstIncluded = date;
                    reviews++;
                }
            }
        }
        if (firstIncluded == null) throw new IllegalArgumentException("No journal records match this selection yet.");
        LocalDate start = fullHistory ? firstIncluded : recentStart;
        String categories = includeHabits ? (includeWriting ? "trackers and daily writing" : "trackers") : "daily writing";
        String scope = start + " to " + end + " · " + categories + " · " + count + (count == 1 ? " recorded day" : " recorded days");
        JournalQuestion ask = question == null ? null : new JournalQuestion(question, scope, records.toString(), context);
        return new Preview(records.toString(), start, end, count, reviews, ask);
    }

    private static void goals(JSONObject note, JSONObject dest, String key, String label, Map<String, String> names) {
        JSONArray values = new JSONArray();
        for (JSONObject task : JournalData.objects(JournalData.array(note, key))) {
            String text = task.optString("text").trim();
            if (text.isEmpty()) continue;
            if (!task.optString("id").isEmpty()) names.put(task.optString("id"), text);
            values.put(text);
        }
        if (values.length() > 0) JournalData.put(dest, label, values);
    }

    private static void outcomes(JSONObject note, JSONObject dest, String key, String label, Map<String, String> names) {
        JSONObject states = note.optJSONObject(key);
        if (states == null) return;
        JSONArray values = new JSONArray();
        for (Iterator<String> keys = states.keys(); keys.hasNext();) {
            String id = keys.next();
            if (names.containsKey(id)) values.put(names.get(id) + (states.optBoolean(id) ? " (completed)" : " (unfinished)"));
        }
        if (values.length() > 0) JournalData.put(dest, label, values);
    }

    private static JSONObject habits(JournalData data, JSONObject entry, JSONObject customHabits) {
        JSONObject values = new JSONObject();
        if (data.settings.getBoolean("enabled/Food", true)) {
            addValue(values, "Meals (count)", JournalData.value(entry, "Food", "Meal"));
            addValue(values, "Snacks (count)", JournalData.value(entry, "Food", "Snack"));
        }
        for (int index = 0; index < HABIT_KEYS.length; index++) {
            String key = HABIT_KEYS[index];
            if (data.settings.getBoolean("enabled/" + key, true)) {
                addValue(values, HABIT_LABELS[index], JournalData.value(entry, key, ""));
            }
        }
        if (data.settings.getBoolean("enabled/Socialising", true)) {
            double social = JournalData.socialResult(entry);
            if (Double.isFinite(social)) JournalData.put(values, "Socialised", social == 1);
        }

        JSONObject custom = new JSONObject();
        for (Iterator<String> keys = customHabits.keys(); keys.hasNext();) {
            String key = keys.next();
            if (!key.startsWith("habit-") || !data.settings.getBoolean("enabled/" + key, true)) continue;
            String unit = data.settings.getString("unit/" + key, "count");
            addValue(custom, customHabits.optString(key) + " (" + unit + ")", JournalData.value(entry, key, ""));
        }
        if (custom.length() > 0) JournalData.put(values, "Custom habits", custom);
        return values;
    }

    private static void addValue(JSONObject target, String label, double value) {
        if (Double.isFinite(value)) JournalData.put(target, label, value);
    }

    private static JSONObject writing(JSONObject entry) {
        JSONObject selected = new JSONObject();
        for (String[] field : WRITING_FIELDS) {
            Object recorded = entry.opt(field[0]);
            if (recorded instanceof String && !((String) recorded).trim().isEmpty()) {
                JournalData.put(selected, field[1], recorded);
            }
        }
        return selected;
    }
}
