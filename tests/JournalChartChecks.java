package au.equinoxsolstice.enchiridion.dev;

import java.util.Collections;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;
import static au.equinoxsolstice.enchiridion.dev.JournalData.*;

/** Synthetic daily records for the Android weekly and monthly charts. */
public final class JournalChartChecks {
    private static int checks;

    private static void check(boolean condition, String name) {
        if (!condition) throw new AssertionError(name);
        checks++;
    }

    private static JSONObject day(String key, String... values) throws Exception {
        JSONArray logs = new JSONArray();
        for (String value : values) logs.put(new JSONObject().put(key.equals("Food") ? "kind" : "value", value));
        return new JSONObject().put(key, logs);
    }

    public static void main(String[] args) throws Exception {
        JSONObject blank = new JSONObject();
        JSONObject zero = day("Exercise", "0");
        ChartPoint empty = new ChartPoint(Collections.nCopies(7, blank), "Exercise", "", 10, false);
        check(Double.isNaN(empty.amount) && empty.coverage().equals("0 of 7 days logged"), "empty week");
        ChartPoint rest = new ChartPoint(List.of(zero), "Exercise", "", 10, false);
        check(rest.amount == 0 && rest.logged == 1 && rest.met == 0, "zero is a recorded day");
        check(rest.coverage().equals("1 of 1 day logged"), "one-day group");

        List<JSONObject> partial = List.of(zero, day("Exercise", "10", "20"), blank);
        ChartPoint exercise = new ChartPoint(partial, "Exercise", "", 20, false);
        check(exercise.amount == 15 && exercise.met == 1, "sum per day before averaging");
        check(exercise.coverage().equals("2 of 3 days logged"), "partial week includes a zero and excludes a gap");
        ChartPoint limited = new ChartPoint(partial, "Exercise", "", 0, true);
        check(limited.met == 1 && limited.logged == 2, "upper target ignores missing days");
        ChartPoint mood = new ChartPoint(List.of(day("Mood", "1", "3"), day("Mood", "4"), day("Mood", "invalid")),
            "Mood", "", Double.NaN, false);
        check(mood.amount == 3 && mood.logged == 2, "each recorded day carries equal weight");

        List<JSONObject> food = List.of(day("Food", "Meal", "Meal"), day("Food", "Meal", "Snack"), blank);
        ChartPoint meals = new ChartPoint(food, "Food", "Meal", 2, false);
        ChartPoint snacks = new ChartPoint(food, "Food", "Snack", 0, true);
        check(meals.amount == 3 && meals.logged == 2 && meals.met == 1, "meal total and target");
        check(snacks.amount == 1 && snacks.logged == 2 && snacks.met == 1, "snack total on food days");

        JSONObject yes = new JSONObject().put("social", new JSONObject().put("yes", true));
        JSONObject no = new JSONObject().put("social", new JSONObject().put("yes", false));
        ChartPoint social = new ChartPoint(List.of(yes, blank, no), "Socialising", "", Double.NaN, false);
        check(social.amount == .5 && social.total == 1 && social.logged == 2, "No counts, missing stays unknown");
        System.out.println("PASS " + checks + " Android chart checks");
    }
}
