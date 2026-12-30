package au.equinoxsolstice.enchiridion.dev;

import android.content.Context;
import android.content.SharedPreferences;
import java.time.LocalDate;
import java.time.DayOfWeek;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;
import java.time.temporal.WeekFields;
import java.util.ArrayList;
import java.util.TreeSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

final class JournalData {
    enum Period {
        DAY("Daily"), WEEK("Weekly"), MONTH("Monthly"), QUARTER("Quarterly"), YEAR("Yearly");

        private static final WeekFields WEEKS = WeekFields.of(DayOfWeek.MONDAY, 1);
        final String label;
        Period(String label) { this.label = label; }

        LocalDate start(LocalDate date) {
            switch (this) {
                case WEEK: return date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
                case MONTH: return date.withDayOfMonth(1);
                case QUARTER: return date.withDayOfMonth(1).minusMonths((date.getMonthValue() - 1) % 3);
                case YEAR: return date.withDayOfYear(1);
                default: return date;
            }
        }

        LocalDate shift(LocalDate date, int amount) {
            date = start(date);
            switch (this) {
                case WEEK: return date.plusWeeks(amount);
                case MONTH: return date.plusMonths(amount);
                case QUARTER: return date.plusMonths(amount * 3L);
                case YEAR: return date.plusYears(amount);
                default: return date.plusDays(amount);
            }
        }

        int weekNumber(LocalDate date) { return date.get(WEEKS.weekOfWeekBasedYear()); }

        String title(LocalDate date) {
            switch (this) {
                case WEEK:
                    return "Week " + weekNumber(date)
                        + " · " + date.get(WEEKS.weekBasedYear());
                case MONTH: return date.format(DateTimeFormatter.ofPattern("MMMM uuuu"));
                case QUARTER: return "Q" + ((date.getMonthValue() - 1) / 3 + 1) + " · " + date.getYear();
                case YEAR: return Integer.toString(date.getYear());
                default: return date.format(DateTimeFormatter.ofPattern("EEEE, d MMMM"));
            }
        }

        String key(LocalDate date) {
            LocalDate start = start(date);
            // Keep the 0.5 Sunday storage key for the corresponding Monday-to-Sunday review.
            if (this == WEEK) start = start.minusDays(1);
            return name().toLowerCase(Locale.ROOT) + "/" + start;
        }
    }

    static final String[] BUILT_INS = {"Food", "Water", "Exercise", "Sleep", "Energy", "Mood", "Meditation", "Socialising"};
    static final String[] WATER_UNITS = {"mL", "L", "US fl oz", "Imperial fl oz"};
    final SharedPreferences notes;
    final SharedPreferences settings;

    JournalData(Context context) {
        notes = context.getSharedPreferences("native-journal", Context.MODE_PRIVATE);
        settings = context.getSharedPreferences("journal-settings", Context.MODE_PRIVATE);
    }

    static JSONObject parse(String text) {
        try { return new JSONObject(text); }
        catch (JSONException error) { throw new IllegalArgumentException("Unreadable entry", error); }
    }

    static void put(JSONObject object, String key, Object value) {
        try { object.put(key, value); }
        catch (JSONException error) { throw new IllegalArgumentException(error); }
    }

    static JSONArray array(JSONObject object, String key) {
        JSONArray values = object.optJSONArray(key);
        return values == null ? new JSONArray() : values;
    }

    static List<JSONObject> objects(JSONArray values) {
        List<JSONObject> items = new ArrayList<>();
        for (int index = 0; index < values.length(); index++) {
            JSONObject item = values.optJSONObject(index);
            if (item != null) items.add(item);
        }
        return items;
    }

    static final class UnreadableEntry extends IllegalArgumentException {
        UnreadableEntry(Period period, LocalDate date) {
            super("Could not read the entry for " + period.title(date) + ".");
        }
    }

    JSONObject read(Period period, LocalDate date) {
        String key = period.key(date);
        try {
            return parse(notes.getString("draft/" + key, notes.getString(key, "{}")));
        } catch (IllegalArgumentException | ClassCastException unreadable) {
            // Never substitute an empty entry or an older saved copy for a damaged draft.
            throw new UnreadableEntry(period, date);
        }
    }

    boolean hasDraft(Period period, LocalDate date) { return notes.contains("draft/" + period.key(date)); }

    // Saves and restore must not overlap, including between the final check and commit.
    static final java.util.concurrent.atomic.AtomicBoolean writing=new java.util.concurrent.atomic.AtomicBoolean();
    static boolean writePreference(java.util.function.BooleanSupplier write) {
        if (!writing.compareAndSet(false,true)) return false;
        try { return write.getAsBoolean(); }
        finally { writing.set(false); }
    }
    boolean save(Period period, LocalDate date, JSONObject value) {
        if (!writing.compareAndSet(false,true)) return false;
        try {
            String key = period.key(date);
            String previous = notes.getString(key, null);
            String json = value.toString();
            notes.edit().putString("draft/" + key, json).commit();
            if (notes.edit().putString(key, json).remove("draft/" + key).commit()) return true;

            // A failed commit still changed the in-memory preferences. Restore the
            // pending draft so a recreated activity retries instead of showing Saved.
            notes.edit().putString(key, previous).putString("draft/" + key, json).commit();
            return false;
        } finally { writing.set(false); }
    }

    boolean hasEntry(Period period, LocalDate date) {
        if (!notes.contains(period.key(date)) && !hasDraft(period, date)) return false;
        try {
            return hasContent(read(period, date));
        } catch (IllegalArgumentException unreadable) {
            return true; // Keep an existing unreadable entry discoverable.
        }
    }

    static boolean hasContent(JSONObject day) {
        java.util.Iterator<String> keys = day.keys();
        while (keys.hasNext()) {
            Object value = day.opt(keys.next());
            if (value instanceof String && !((String) value).trim().isEmpty()) return true;
            if (value instanceof JSONArray && ((JSONArray) value).length() > 0) return true;
            if (value instanceof JSONObject && ((JSONObject) value).length() > 0) return true;
        }
        return false;
    }

    List<LocalDate> dates(Period period) {
        String prefix = period.name().toLowerCase(Locale.ROOT) + "/";
        TreeSet<LocalDate> dates = new TreeSet<>();
        for (String raw : notes.getAll().keySet()) {
            String key = raw.startsWith("draft/") ? raw.substring(6) : raw;
            if (!key.startsWith(prefix)) continue;
            LocalDate date = LocalDate.parse(key.substring(prefix.length()));
            if (period == Period.WEEK) date = date.plusDays(1);
            dates.add(date);
        }
        return new ArrayList<>(dates);
    }

    static JSONObject item(String title, String parent) {
        JSONObject item = new JSONObject();
        put(item, "id", UUID.randomUUID().toString());
        put(item, "text", title);
        put(item, "parent", parent);
        return item;
    }

    List<JSONObject> goals(Period period, LocalDate date) {
        LocalDate end = period.start(date);
        List<LocalDate> dates = dates(period);
        Map<String, JSONObject> active = new LinkedHashMap<>();
        for (LocalDate source : dates) {
            if (source.isAfter(end)) break;
            JSONObject entry = read(period, source);
            if (period == Period.DAY || source.isBefore(end)) {
                for (JSONObject item : objects(array(entry, period == Period.DAY ? "tasks" : "goals"))) active.put(item.optString("id"), item);
            }
            if (period == Period.WEEK) {
                for (JSONObject item : objects(array(entry, "currentGoals"))) active.put(item.optString("id"), item);
            }
            if (source.isBefore(end)) {
                JSONObject done = entry.optJSONObject("done");
                if (done != null) active.keySet().removeIf(id -> done.optBoolean(id));
            }
        }
        if (period == Period.WEEK && !active.isEmpty()) {
            for (LocalDate month : dates(Period.MONTH)) {
                if (!month.isBefore(Period.MONTH.start(end))) break;
                JSONObject outcomes = read(Period.MONTH, month).optJSONObject("weeklyAchievements");
                if (outcomes != null) active.keySet().removeIf(id -> outcomes.optBoolean(id));
            }
        }
        return new ArrayList<>(active.values());
    }

    List<JSONObject> intentions(LocalDate week) {
        LocalDate first = Period.WEEK.start(week);
        LocalDate last = first.plusDays(6);
        List<JSONObject> result = objects(array(read(Period.MONTH, first), "intentions"));
        if (first.getMonth() != last.getMonth()) result.addAll(objects(array(read(Period.MONTH, last), "intentions")));
        return result;
    }

    int actionCount(String goalId, LocalDate week) {
        int count = 0;
        for (int offset = 0; offset < 7; offset++) {
            LocalDate date = Period.WEEK.start(week).plusDays(offset);
            for (JSONObject goal : goals(Period.DAY, date)) {
                if (goalId.equals(goal.optString("parent")) && completed(read(Period.DAY, date), goal)) count++;
            }
        }
        return count;
    }

    static boolean completed(JSONObject note, JSONObject item) {
        JSONObject done = note.optJSONObject("done");
        return done != null && done.optBoolean(item.optString("id"));
    }

    static double litres(double amount, String unit) { return amount * waterFactor(unit); }
    static double waterFactor(String unit) {
        switch (unit) {
            case "mL": return .001;
            case "US fl oz": return .0295735295625;
            case "Imperial fl oz": return .0284130625;
            default: return 1;
        }
    }

    static double value(JSONObject entry, String key, String foodKind) {
        if (key.equals("Socialising")) return socialResult(entry);
        List<JSONObject> items = objects(array(entry, key));
        if (items.isEmpty()) return Double.NaN;
        double total = 0;
        int count = 0;
        for (JSONObject item : items) {
            if (key.equals("Food")) {
                String kind = item.optString("kind", "Meal");
                if (kind.equals(foodKind)) total++;
                continue;
            }
            double amount = number(item.optString("value"));
            // Validate individual readings before averaging. For example,
            // an impossible 7 and a valid 1 would otherwise look like mood 4.
            if (!Double.isFinite(amount)) continue;
            if (key.equals("Mood") && (amount < 1 || amount > 5)) continue;
            if (key.equals("Energy") && (amount < 1 || amount > 10)) continue;
            if ((key.equals("Sleep") || key.equals("Exercise")) && amount < 0) continue;
            total += key.equals("Water") ? litres(amount, item.optString("unit")) : amount;
            count++;
        }
        if (key.equals("Food")) return total;
        if (count == 0) return Double.NaN;
        return key.equals("Mood") || key.equals("Energy") ? total / count : total;
    }

    static final class ChartPoint {
        final int days, logged, met;
        final double total, amount;

        ChartPoint(List<JSONObject> entries, String key, String kind, double target, boolean upper) {
            days = entries.size();
            double sum = 0;
            int count = 0, hits = 0;
            for (JSONObject entry : entries) {
                double daily = value(entry, key, kind);
                if (!Double.isFinite(daily)) continue;
                sum += daily;
                count++;
                if (upper ? daily <= target + 1e-9 : daily >= target - 1e-9) hits++;
            }
            total = sum;
            logged = count;
            met = hits;
            amount = logged == 0 ? Double.NaN : key.equals("Food") ? total : total / logged;
        }

        String coverage() {
            return logged + " of " + days + (days == 1 ? " day logged" : " days logged");
        }
    }

    static double socialResult(JSONObject entry) {
        JSONObject log = entry.optJSONObject("social");
        if (log != null) {
            // A missing answer must stay unknown instead of counting as no contact.
            Object answer = log.opt("yes");
            return answer instanceof Boolean ? ((Boolean) answer ? 1 : 0) : Double.NaN;
        }
        double result = Double.NaN;
        for (JSONObject old : objects(array(entry, "Socialising"))) {
            double minutes = number(old.optString("value"));
            if (minutes > 0) return 1;
            if (minutes == 0) result = 0;
        }
        return result;
    }

    static Map<String, Integer> socialContacts(List<List<JSONObject>> groups) {
        Map<String, String> spelling = new LinkedHashMap<>();
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (List<JSONObject> days : groups) {
            for (JSONObject entry : days) {
                JSONObject log = entry.optJSONObject("social");
                if (log == null || !log.optBoolean("yes")) continue;
                java.util.Set<String> seen = new java.util.HashSet<>();
                for (String raw : log.optString("who").split(",")) {
                    String name = raw.trim();
                    String key = name.toLowerCase(Locale.ROOT);
                    if (key.isEmpty() || !seen.add(key)) continue;
                    spelling.putIfAbsent(key, name);
                    counts.merge(key, 1, Integer::sum);
                }
            }
        }
        Map<String, Integer> recurring = new LinkedHashMap<>();
        counts.forEach((key, count) -> {
            if (count > 1) recurring.put(spelling.get(key), count);
        });
        return recurring;
    }

    static double number(String text) {
        try { return Double.parseDouble(text.trim().replace(',', '.')); }
        catch (NumberFormatException error) { return Double.NaN; }
    }
}
