package au.equinoxsolstice.enchiridion.dev;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Bundle;
import java.time.LocalDate;
import org.json.JSONArray;
import org.json.JSONObject;
import static au.equinoxsolstice.enchiridion.dev.JournalData.*;

/** Non-launchable, offline package only. The second phase never reseeds. */
public final class UpgradeChecks extends Instrumentation {
    private int checks;
    private void require(boolean valid, String description) {
        if (!valid) throw new AssertionError(description);
        checks++;
    }
    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }
    @Override public void onStart() {
        Bundle report = new Bundle();
        try {
            Context c = getTargetContext();
            String pkg = c.getPackageName();
            require(pkg.equals("au.equinoxsolstice.enchiridion.upgradeqa"), "upgrade sandbox only");
            require(c.checkSelfPermission("android.permission.INTERNET") == PackageManager.PERMISSION_DENIED, "offline only");
            int code = c.getPackageManager().getPackageInfo(pkg, 0).versionCode;
            require(code == 12 || code == 13 || code == 14 || code == 15, "known versions");
            JournalData data = new JournalData(c);
            SharedPreferences ai = c.getSharedPreferences("ai-summaries", Context.MODE_PRIVATE);
            LocalDate dec = LocalDate.of(2026,12,31), jan = dec.plusDays(1);
            if (code == 12) {
                require(data.notes.getAll().isEmpty() && ai.getAll().isEmpty(), "fresh 0.12 fixture");
                JSONObject note = new JSONObject().put("body", "Synthetic December reflection")
                    .put("Water", new JSONArray().put(new JSONObject().put("value", "250").put("unit", "mL")))
                    .put("tasks", new JSONArray().put(item("Synthetic year boundary goal", "")));
                require(data.save(Period.DAY, dec, note), "save December");
                require(data.save(Period.WEEK, dec, new JSONObject().put("body", "Synthetic shared week")), "save week");
                require(data.save(Period.MONTH, dec, new JSONObject().put("body", "Synthetic December review")), "save month");
                require(data.notes.edit().putString("draft/" + Period.DAY.key(jan),
                    new JSONObject().put("body", "Synthetic unsaved January draft").toString()).commit(), "save draft");
                require(data.settings.edit().putString("waterUnit", "mL").commit(), "save preference");
                JSONArray archive = new JSONArray().put(new JSONObject().put("text", "Synthetic manual reply").put("date", dec.toString()));
                require(ai.edit().putBoolean("enabled", true).putString("summaries", archive.toString()).commit(), "save 0.12 reply");
            }
            JSONObject source = data.read(Period.DAY, dec);
            require("Synthetic December reflection".equals(source.optString("body")), "December journal intact");
            require(value(source, "Water", "") == .25, "water converted to litres");
            require(data.hasDraft(Period.DAY, jan) && data.read(Period.DAY, jan).optString("body").equals("Synthetic unsaved January draft"),
                "draft retained on next year");
            require(data.goals(Period.DAY, jan).size() == 1 && "Synthetic year boundary goal".equals(data.goals(Period.DAY, jan).get(0).optString("text")),
                "unfinished goal carried into next year");
            require(data.read(Period.WEEK, jan).optString("body").equals("Synthetic shared week"), "week spans the year boundary");
            require(data.read(Period.MONTH, jan).length() == 0 && data.read(Period.MONTH, dec).optString("body").equals("Synthetic December review"),
                "month transition preserves prior review");
            require(Period.YEAR.shift(dec, 1).equals(jan) && Period.QUARTER.shift(dec, 1).equals(jan), "year and quarter advance");
            require(data.settings.getString("waterUnit", "").equals("mL"), "stored units");
            require(ai.getBoolean("enabled", false) && new JSONArray(ai.getString("summaries", "[]")).getJSONObject(0)
                .getString("text").equals("Synthetic manual reply"), "existing consent and manual reply");
            require(c.getSharedPreferences("chatgpt-accounts", Context.MODE_PRIVATE).getAll().isEmpty(), "no implicit account");
            String preview = AiSummarySource.create(data, jan, false, true, false).prompt;
            require(!preview.contains("December reflection") && !preview.contains("January draft"), "default preview excludes private writing");
            if (code == 15) {
                String history = AiSummarySource.create(data, jan, true, true, true).prompt;
                require(history.contains("Synthetic December reflection") && history.contains("Synthetic unsaved January draft"),
                    "both years in the full selection");
                require(history.contains("Synthetic shared week") && history.contains("Synthetic December review"),
                    "period reflections retained");
                require(history.contains("Synthetic year boundary goal") && !history.contains("Synthetic manual reply"),
                    "goal included and prior AI reply excluded");
                String earlier = AiSummarySource.create(data, dec, true, true, true).prompt;
                require(!earlier.contains("Synthetic unsaved January draft"), "future draft excluded");
            }
            report.putString("checks", "Passed " + checks + " synthetic upgrade checks, version " + code);
            finish(Activity.RESULT_OK, report);
        } catch (Throwable problem) {
            report.putString("failure", android.util.Log.getStackTraceString(problem));
            finish(Activity.RESULT_CANCELED, report);
        }
    }
}
