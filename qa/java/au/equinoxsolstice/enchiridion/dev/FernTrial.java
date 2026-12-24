package au.equinoxsolstice.enchiridion.dev;

import android.app.Instrumentation;
import android.content.Intent;
import android.os.SystemClock;
import org.json.JSONArray;
import org.json.JSONObject;

/** Runs on the instrumentation worker. Only the activity renders or handles taps. */
final class FernTrial {
    private final Instrumentation runner;
    private final FernTrialActivity screen;
    private final JSONObject trial;
    private final boolean automated;
    private final String name, question, report, code;
    private final long deadline;
    private String token;

    private FernTrial(Instrumentation runner, JSONObject trial) throws Exception {
        this.runner = runner;
        this.trial = trial;
        automated = trial.getBoolean("check");
        deadline = trial.getLong("deadline");
        code = trial.getString("pairCode");
        String id = trial.getJSONObject("account").getString("id");
        FernExample example = new FernExample(id);
        name = example.name;
        question = example.question;
        report = example.report;
        Intent intent = new Intent(runner.getTargetContext(), FernTrialActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        screen = (FernTrialActivity) runner.startActivitySync(intent);
    }

    private JSONObject send(String action, JSONObject body) throws Exception {
        return BackendChecks.post(trial, action, body, token, 200);
    }

    private boolean active() {
        return !screen.isFinishing() && !screen.isDestroyed() && System.currentTimeMillis() < deadline;
    }

    private void showPreview(JSONObject recipient) throws Exception {
        if (!"Sam Reed".equals(recipient.getString("name")) || !"fern".equals(recipient.getString("practice"))
            || !"Appointment preparation".equals(recipient.getString("purpose")))
            throw new Exception("Unexpected recipient");
        runner.runOnMainSync(() -> {
            screen.preview(name, code, question, report, deadline);
            if (!automated) return;
            if (screen.action.isEnabled() || screen.confirm.isChecked()) throw new AssertionError("Preset approval");
            screen.confirm.performClick();
            screen.include.performClick();
            if (screen.action.isEnabled() || screen.confirm.isChecked()) throw new AssertionError("Stale approval");
            if (trial.optBoolean("questionOnly")) screen.include.performClick();
            screen.confirm.performClick();
            screen.action.performClick();
        });
    }

    private JSONObject share(JSONObject recipient) throws Exception {
        JSONObject approval = new JSONObject().put("recipient", "sam").put("approved", true)
            .put("alerts", true).put("minutes", 5).put("report", screen.approvedCopy);
        for (String key : new String[]{"practice", "membership", "purpose"})
            approval.put(key, recipient.getString(key));
        JSONObject created = send("create", approval);
        long until = created.getLong("expires");
        if (until > deadline) throw new Exception("Unexpected deadline");
        runner.runOnMainSync(() -> screen.receipt(name, code, until));
        return new JSONObject().put("link", created.getString("link"));
    }

    private void monitor(JSONObject invitation) throws Exception {
        boolean opened = false;
        while (active() && !screen.revoke) {
            if (send("consent", invitation).getBoolean("ended")) break;
            JSONArray history = send("history", invitation).getJSONArray("events");
            if (!opened && history.join(",").contains("opened")) {
                opened = true;
                runner.runOnMainSync(() -> {
                    screen.opened();
                    if (!automated) return;
                    if (!screen.showsOpened() || screen.action.isEnabled()) throw new AssertionError("Invalid receipt");
                    screen.confirm.performClick();
                    screen.action.performClick();
                });
            }
            if (!screen.revoke) SystemClock.sleep(automated ? 250 : 1500);
        }
        // Never claim revocation succeeded until the service confirms it.
        if (!send("consent", invitation).getBoolean("ended")) send("revoke", invitation);
        if (!send("consent", invitation).getBoolean("ended")) throw new Exception("Still active");
        JSONArray events = send("history", invitation).getJSONArray("events");
        if (automated && (!opened || !"[\"approved\",\"opened\",\"revoked\"]".equals(events.toString())))
            throw new Exception("Unexpected access history");
        if (!automated && active()) {
            String reason = screen.revoke ? "Access withdrawn" : "Access ended";
            runner.runOnMainSync(() -> screen.message(reason, "Sam can no longer open this copy. Close to finish."));
            while (active()) SystemClock.sleep(200);
        }
    }

    private void exercise() throws Exception {
        token = send("login", trial.getJSONObject("account")).getString("token");
        JSONObject recipient = send("review", new JSONObject().put("recipient", "sam"));
        showPreview(recipient);
        while (active() && screen.approvedCopy == null) SystemClock.sleep(100);
        if (active() && screen.approvedCopy != null) monitor(share(recipient));
        else if (automated) throw new Exception("Trial closed before approval");
        send("logout", new JSONObject());
    }

    static void run(Instrumentation runner, JSONObject config) throws Exception {
        FernTrial session = new FernTrial(runner, config);
        try {
            session.exercise();
        } catch (Exception failure) {
            if (!session.automated && session.active()) {
                runner.runOnMainSync(() -> session.screen.message("USB connection interrupted",
                    "Access status is uncertain. End the trial on the computer before starting again."));
                for (int i = 0; i < 50 && session.active(); i++) SystemClock.sleep(100);
            }
            // Report only a category, never a token, invitation or report.
            throw new Exception("Fern trial failed: " + failure.getClass().getSimpleName());
        } finally {
            runner.runOnMainSync(session.screen::finish);
        }
    }
}
