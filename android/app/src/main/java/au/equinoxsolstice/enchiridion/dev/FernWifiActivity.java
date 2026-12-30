package au.equinoxsolstice.enchiridion.dev;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.widget.*;
import org.json.JSONObject;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Fictional pilot only. Builds that register this screen need the paired public certificate. */
public final class FernWifiActivity extends Activity {
    private ScrollView page;
    private LinearLayout content;
    private FernWifi link;
    private int generation;
    private TextView receipt;
    private FernExample example;
    private LinearLayout choices;
    private String preparationHistory = "";
    private boolean ending;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        page = new ScrollView(this);
        page.setBackgroundColor(0xfff7f6f0);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(22),dp(48),dp(22),dp(52));
        page.addView(content);
        setContentView(page);
        choose();
    }

    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }

    private TextView label(String text, int size) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(0xff173d33);
        view.setPadding(0,dp(6),0,dp(8));
        content.addView(view);
        return view;
    }

    private TextView panel(String text, int size) {
        TextView view = label(text, size);
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(0xffe4eee5);
        shape.setCornerRadius(dp(15));
        view.setPadding(dp(15),dp(14),dp(15),dp(14));
        view.setBackground(shape);
        view.setTextIsSelectable(false);
        return view;
    }

    private Button button(String text, Runnable action) {
        Button view = new Button(this);
        view.setAllCaps(false);
        view.setText(text);
        view.setTextColor(0xffffffff);
        view.setMinHeight(dp(54));
        view.setBackgroundTintList(new ColorStateList(
            new int[][] {new int[]{-android.R.attr.state_enabled}, new int[]{}},
            new int[] {0xff61736c, 0xff205844}));
        view.setOnClickListener(ignored -> action.run());
        content.addView(view);
        return view;
    }

    private CheckBox option(String text) {
        CheckBox box = new CheckBox(this);
        box.setSaveEnabled(false);
        box.setText(text);
        box.setTextColor(0xff173d33);
        box.setButtonTintList(ColorStateList.valueOf(0xff24644f));
        box.setMinHeight(dp(48));
        content.addView(box);
        return box;
    }

    private void header(String title) {
        content.removeAllViews();
        label("ENCHIRIDION   /   WI-FI TRIAL", 13).setTypeface(Typeface.DEFAULT_BOLD);
        label(title, 30).setTypeface(Typeface.SERIF);
        label("Sam Reed  ·  Fern Practice", 18).setTypeface(Typeface.DEFAULT_BOLD);
        label("Fictional patients only  ·  Appointment preparation", 14);
        page.post(() -> page.scrollTo(0, 0));
    }

    private void disconnect() {
        generation++;
        if (link != null) link.close();
        link = null;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    @Override protected void onStop() {
        super.onStop();
        if (link != null) ended("Wi-Fi session closed when you left this screen.");
    }

    @Override protected void onDestroy() {
        disconnect();
        super.onDestroy();
    }

    private void choose() {
        disconnect();
        header("Fern Practice");
        panel("Start Fern Wi-Fi on the computer and open the Android inbox. Connect both devices to the same Wi-Fi.", 16);
        label("Choose a fictional patient", 21).setTypeface(Typeface.SERIF);
        button("Maya Chen  ·  Sleep", () -> start("maya"));
        button("Noah Bell  ·  Walking", () -> start("noah"));
        button("Riley Hart  ·  Eight weeks", () -> start("riley"));
        label("You’ll review a sample before sharing. Your journal and saved reports stay separate.", 15);
        button("Back to journal", this::finish);
    }

    private void start(String patient) {
        disconnect();
        preparationHistory = "";
        ending = false;
        example = new FernExample(patient);
        header(example.name);
        label("Getting a pairing code…", 17);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        int current = generation;
        link = new FernWifi(this, new FernWifi.Screen() {
            private void update(Runnable task) {
                runOnUiThread(() -> {
                    if (current == generation && !isFinishing() && !isDestroyed()) task.run();
                });
            }
            public void waiting(String digits) { update(() -> pairing(digits)); }
            public void paired() { update(() -> preview()); }
            public void shared(long seconds) { update(() -> showReceipt(seconds)); }
            public void opened() { update(() -> receipt.setText("Sam Reed opened this report at Fern Practice.")); }
            public void visit(JSONObject state, boolean conflict) { update(() -> showVisit(state, conflict)); }
            public void ended(String reason) { update(() -> FernWifiActivity.this.ended(reason)); }
        }, example);
        new Thread(link, "Fern Wi-Fi trial").start();
    }

    private void pairing(String digits) {
        header(example.name);
        label("Enter this code in the computer inbox", 17);
        TextView code = panel(digits, 25);
        code.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        code.setGravity(android.view.Gravity.CENTER);
        label("The code lasts two minutes. Keep this screen open. Pairing alone shares no report.", 16);
        button("Cancel pairing", this::choose);
    }

    private void preview() {
        header(example.name);
        CheckBox include = option(example.id.equals("riley") ?
            "Include both four-week summaries" : "Include the seven-day summary");
        TextView copy = panel(example.question, 16);
        label("How long can Sam open this copy?", 17);
        RadioGroup duration = new RadioGroup(this);
        content.addView(duration);
        for (int minutes : new int[]{60, 15, 5}) {
            RadioButton choice = new RadioButton(this);
            choice.setId(View.generateViewId());
            choice.setTag(minutes);
            choice.setText(minutes + " minutes");
            choice.setTextColor(0xff173d33);
            choice.setMinHeight(dp(48));
            duration.addView(choice);
            if (minutes == 60) duration.check(choice.getId());
        }
        label("Access starts when you share. Leaving this screen or ending the computer trial ends access sooner.", 15);
        CheckBox approve = option("I approve this copy for Sam Reed at Fern Practice");
        duration.setOnCheckedChangeListener((group, id) -> approve.setChecked(false));
        Button share = button("Share with Fern Practice", () -> {
            if (!approve.isChecked() || link == null) return;
            include.setEnabled(false);
            approve.setEnabled(false);
            View selected = duration.findViewById(duration.getCheckedRadioButtonId());
            link.approve(include.isChecked(), (Integer) selected.getTag());
            header(example.name);
            label("Waiting for Fern Practice to confirm…", 16);
        });
        share.setEnabled(false);
        include.setOnCheckedChangeListener((box, chosen) -> {
            approve.setChecked(false);
            copy.setText(chosen ? example.report : example.question);
        });
        approve.setOnCheckedChangeListener((box, checked) -> share.setEnabled(checked));
        button("Cancel without sharing", this::choose);
    }

    private void showReceipt(long seconds) {
        header(example.name);
        label("Report shared", 23).setTypeface(Typeface.SERIF);
        receipt = panel("Waiting for Sam to open this report.", 17);
        receipt.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        label("Access ends by " + localDate(System.currentTimeMillis() + seconds * 1000L, "h:mm:ss a")
            + ". Keep this screen open. Ending access cannot recall a saved copy.", 15);
        button("Back to journal", () -> new android.app.AlertDialog.Builder(this)
            .setTitle("End access and return to your journal?")
            .setMessage("Sam will lose access to this report.")
            .setNegativeButton("Keep sharing", null)
            .setPositiveButton("End access and return", (dialog, which) -> { disconnect(); finish(); })
            .show());
        CheckBox confirm = option("End Sam’s access to this report");
        Button revoke = button("Withdraw access", () -> {
            if (!confirm.isChecked() || link == null) return;
            confirm.setEnabled(false);
            confirm.setChecked(false);
            receipt.setText("Checking that access has ended…");
            ending = true;
            choices.removeAllViews();
            link.end("withdraw");
        });
        revoke.setEnabled(false);
        confirm.setOnCheckedChangeListener((box, checked) -> revoke.setEnabled(checked));
        choices = new LinearLayout(this);
        choices.setOrientation(LinearLayout.VERTICAL);
        content.addView(choices);
    }

    private String localDate(long time, String pattern) {
        return Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH));
    }

    private void decision(String text, String choice, int revision) {
        button(text, () -> {
            if (link == null || ending) return;
            for (int i = 0; i < choices.getChildCount(); i++) choices.getChildAt(i).setEnabled(false);
            link.decide(choice, revision);
        });
    }

    private void showVisit(JSONObject state, boolean conflict) {
        if (ending) return;
        // Only replace the visit panel. Keep the report receipt and withdrawal
        // controls in place when Sam proposes a goal or checks a brief.
        LinearLayout original = content;
        content = choices;
        choices.removeAllViews();
        try {
            if (conflict) panel("The visit changed. Check the latest details before choosing again.", 16);
            int revision = state.getInt("revision");
            boolean paid = state.getBoolean("dashboard");
            label("Shared goal", 22).setTypeface(Typeface.SERIF);
            if (!paid) label("The practice dashboard is off. Sam can still read your approved report.", 15);
            else showGoal(state.optJSONObject("goal"), revision);
            if (paid && state.optBoolean("summary") && !example.id.equals("riley"))
                showComparison(state.optBoolean("compare"), revision);
            showPreparation(state, revision);
            label("Change this fictional visit", 20).setTypeface(Typeface.SERIF);
            label("Either option closes this report and all permissions. No calendar is connected.", 15);
            button("Cancel visit and end access", () -> endVisit("cancelVisit"));
            button("Move visit and end access", () -> endVisit("moveVisit"));
        } catch (org.json.JSONException invalid) {
            choices.removeAllViews();
            label("Could not confirm visit details. End access and try again.", 16);
        } finally {
            content = original;
        }
    }

    private void endVisit(String reason) {
        if (link == null || ending) return;
        ending = true;
        choices.removeAllViews();
        receipt.setText("Checking that access has ended…");
        link.end(reason);
    }

    private void showGoal(JSONObject goal, int revision) throws org.json.JSONException {
        if (goal == null) {
            label("Waiting for Sam to suggest a goal. Progress stays private until you choose to share it.", 15);
            return;
        }
        // Keep the old goal readable but remove decisions that can no longer be accepted.
        if (goal.optBoolean("reviewDue")) {
            panel("Version " + goal.getInt("version") + " · Closed\n" + goal.getString("text"), 16);
            label("Review due. Progress is private. A new proposal needs your agreement.", 15);
            return;
        }
        panel("Version " + goal.getInt("version") + " · Review " +
            localDate(goal.getLong("review"), "d MMM yyyy") + "\n" + goal.getString("text"), 16);
        switch (goal.getString("status")) {
            case "proposed":
                label("Sam’s proposal. Accepting shares no progress.", 15);
                decision("Accept this goal", "accept", revision);
                decision("Suggest twice this week", "counter", revision);
                decision("Decline this goal", "decline", revision);
                break;
            case "counter":
                label("Waiting for Sam to agree to your change.", 16);
                break;
            case "agreed":
                boolean shared = goal.getBoolean("progress");
                label(shared ? "Agreed · Sam can see one completion until access ends."
                    : "Agreed · Progress is private. Only one fictional completion can be shared.", 15);
                if (shared) decision("Stop sharing progress", "stopProgress", revision);
                else decision("Share one completion with Sam", "progress", revision);
                break;
            default: label("Declined. No progress shared.", 16);
        }
    }

    private void showComparison(boolean enabled, int revision) {
        label("Compare two weeks", 22).setTypeface(Typeface.SERIF);
        String prior = example.id.equals("maya") ? "Sleep · 6 h 30 min average, 5 of 7 nights."
            : "Walking · 15 min average, 4 of 7 days.";
        label("Earlier summary, 2–8 Dec 2026\n" + prior + " Sam can compare this with your current week until access ends.", 15);
        if (enabled) decision("Stop the comparison", "stopComparison", revision);
        else decision("Share earlier summary for comparison", "compare", revision);
    }

    private void showPreparation(JSONObject state, int revision) throws org.json.JSONException {
        label("ChatGPT appointment brief", 22).setTypeface(Typeface.SERIF);
        String until = localDate(state.getLong("until"),"h:mm:ss a");
        label("Optional · Until " + until + ", Sam can send the following fictional details to OpenAI using Sam’s ChatGPT plan. Each request appears below. Stopping cannot recall a request already sent.", 15);
        String selected = state.getBoolean("summary") ? example.report : example.question;
        panel(selected.substring(selected.indexOf('\n')+1).split("\n\nUnreadable days")[0],15);
        if (state.optBoolean("chatAllowed")) {
            decision("Stop ChatGPT access", "stopChat", revision);
            if (state.optBoolean("chatPending")) label("ChatGPT request in progress", 15);
            else if (state.optBoolean("chatReviewed")) label("Sam reviewed the ChatGPT brief", 15);
        } else decision("Allow ChatGPT for this visit", "allowChat", revision);
        label("Offline preparation", 22).setTypeface(Typeface.SERIF);
        label("If you allow it, Sam can use this report alone until " + localDate(state.getLong("until"),"h:mm:ss a")
            + ". A model on the computer matches your statement to a discussion question. No external AI receives a copy.", 15);
        if (state.getBoolean("ai")) decision("Withdraw preparation permission", "stopAI", revision);
        else decision("Allow preparation for this visit", "allowAI", revision);
        int uses = state.getInt("uses");
        preparationHistory = uses == 0 ? "No preparation requests." :
            "Sam requested " + uses + (uses == 1 ? " brief" : " briefs") + ". Latest at " +
            localDate(state.getLong("lastUse"), "h:mm:ss a") + ".";
        org.json.JSONArray recent = state.getJSONArray("recent");
        if (uses > recent.length()) preparationHistory += "\nLast five requests";
        for (int i=0; i<recent.length(); i++) {
            JSONObject event = recent.getJSONObject(i);
            String kind = event.getString("choice").equals("priorities") ? "Suggested question" : "Report coverage";
            if (event.getString("choice").equals("chatgpt")) kind = "ChatGPT brief requested";
            preparationHistory += "\n" + localDate(event.getLong("at"), "h:mm:ss a") + " · " + kind;
        }
        panel(preparationHistory, 15);
    }

    private void ended(String reason) {
        disconnect();
        header("Fern Practice");
        panel(reason, 17);
        if (!preparationHistory.isEmpty()) label("Last confirmed activity · " + preparationHistory, 15);
        button("Choose another example", this::choose);
        button("Back to journal", this::finish);
    }
}
