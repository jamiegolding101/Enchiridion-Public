package au.equinoxsolstice.enchiridion.dev;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inspector.WindowInspector;
import android.widget.*;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import org.json.*;
import static au.equinoxsolstice.enchiridion.dev.JournalData.*;

public final class LiveChecks extends Instrumentation {
    private JournalActivity app;
    private JournalData data;
    private int steps;
    private boolean verifyUpdate;
    private boolean verifySharing;
    private boolean verifyHistory;
    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        verifyUpdate = args != null && "verify-update".equals(args.getString("phase"));
        verifySharing = args != null && "verify-sharing".equals(args.getString("phase"));
        verifyHistory = args != null && "verify-history".equals(args.getString("phase"));
        start();
    }
    private void expect(boolean ok, String name) {
        if (!ok) throw new AssertionError(name);
        steps++;
    }
    private void ui(Runnable fn) {
        final Throwable[] failure = {null};
        waitForIdleSync();
        runOnMainSync(() -> {try { fn.run(); } catch(Throwable t) {failure[0]=t;}});
        if (failure[0]!=null) throw new RuntimeException(failure[0]);
        waitForIdleSync();
    }
    private View find(View v, Predicate<View> match) {
        if(v.getVisibility()!=View.VISIBLE) return null;
        if(match.test(v)) return v;
        if(v instanceof ViewGroup) {
            ViewGroup g=(ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++) {
                View result=find(g.getChildAt(i),match);
                if(result!=null) return result;
            }
        }
        return null;
    }
    private View lookup(Predicate<View> match) {
        List<View> windows=WindowInspector.getGlobalWindowViews();
        for(int i=windows.size()-1;i>=0;i--) {
            View v=find(windows.get(i),match);
            if(v!=null) return v;
        }
        return null;
    }
    private View named(String value) {
        return lookup(v -> (v instanceof TextView && ((TextView)v).getText().toString().equals(value))
            || value.contentEquals(v.getContentDescription()==null?"":v.getContentDescription()));
    }
    private void tap(String value) {
        ui(() -> {
            View v=named(value);
            expect(v!=null && v.isEnabled(),"find enabled control "+value);
            v.performClick();
        });
    }
    private void checkHeader() {
        boolean[] laidOut = {false};
        for (int attempt = 0; attempt < 30 && !laidOut[0]; attempt++) {
            ui(() -> {
                TextView title = (TextView) named("Enchiridion");
                laidOut[0] = title != null && title.getLayout() != null && title.getWidth() > 0;
            });
            if (!laidOut[0]) SystemClock.sleep(100);
        }
        expect(laidOut[0], "journal header lays out on the unlocked test device");
        ui(() -> {
            TextView title = (TextView) named("Enchiridion");
            expect(title != null && title.getLayout() != null && title.getLayout().getLineCount() == 1
                && title.getPaint().measureText(title.getText().toString()) <= title.getWidth()
                    - title.getCompoundPaddingLeft() - title.getCompoundPaddingRight(), "full title fits on one line");
            expect(named("Calendar") == null, "calendar is absent from journal header");
        });
    }
    private void launch() {
        Intent intent=new Intent(Intent.ACTION_MAIN).setClassName(getTargetContext().getPackageName(),JournalActivity.class.getName())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        app=(JournalActivity) startActivitySync(intent);
        // Only this synthetic QA activity can be displayed over the device lock screen.
        ui(() -> {
            app.setShowWhenLocked(true);
            app.setTurnScreenOn(true);
            app.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        });
        waitForIdleSync();
    }
    private EditText edit(String description) {
        return (EditText) lookup(v -> v instanceof EditText && description.contentEquals(v.getContentDescription()));
    }
    private void type(String description, String value) {
        ui(() -> {
            EditText input = edit(description);
            expect(input != null, "find input " + description);
            input.setText(value);
        });
    }
    private void checkRules() throws Exception {
        LocalDate leap = LocalDate.of(2024, 2, 29);
        expect(Period.MONTH.shift(leap, 1).equals(LocalDate.of(2024, 3, 1)), "month shift from leap day");
        expect(Period.WEEK.start(LocalDate.of(2027, 1, 3)).equals(LocalDate.of(2026, 12, 28)), "Sunday belongs to Monday week");
        expect(Period.WEEK.title(LocalDate.of(2027, 1, 1)).equals("Week 1 · 2027"), "new-year week numbering");
        expect(Period.WEEK.key(LocalDate.of(2026, 12, 7)).equals("week/2026-12-06"), "legacy weekly storage key retained");
        expect(Period.QUARTER.shift(leap, 1).equals(LocalDate.of(2024, 4, 1)), "quarter shift");
        expect(Period.YEAR.shift(leap, 1).equals(LocalDate.of(2025, 1, 1)), "year shift");
        ZoneId zone = ZoneId.of("Australia/Sydney");
        ZonedDateTime now = ZonedDateTime.of(2026, 12, 10, 20, 0, 0, 0, zone);
        LocalTime time = LocalTime.of(19, 0);
        expect(JournalReminders.next(Period.DAY, now, time).toLocalDate().equals(LocalDate.of(2026,12,11)), "passed daily reminder moves to tomorrow");
        expect(JournalReminders.next(Period.WEEK, now, time).toLocalDate().equals(LocalDate.of(2026,12,13)), "weekly reminder on Sunday");
        expect(JournalReminders.next(Period.MONTH, now, time).toLocalDate().equals(LocalDate.of(2026,12,31)), "month-end reminder");
        expect(JournalReminders.next(Period.QUARTER, now, time).toLocalDate().equals(LocalDate.of(2026,12,31)), "quarter-end reminder");
        expect(JournalReminders.next(Period.YEAR, now, time).toLocalDate().equals(LocalDate.of(2026,12,31)), "year-end reminder");
        ZonedDateTime dst = ZonedDateTime.of(2026, 10, 3, 20, 0, 0, 0, zone);
        expect(JournalReminders.next(Period.DAY, dst, time).getHour() == 19, "reminder preserves local hour across daylight savings");
        expect(Math.abs(litres(1000,"mL") - 1) < 1e-9, "mL conversion");
        expect(Math.abs(litres(1,"US fl oz") - .0295735295625) < 1e-12, "US volume conversion");
        expect(Math.abs(litres(1,"Imperial fl oz") - .0284130625) < 1e-12, "Imperial volume conversion");
        JSONObject sample = new JSONObject();
        expect(Double.isNaN(value(sample,"Water","")), "missing water is unknown");
        put(sample,"Water",new JSONArray().put(parse("{\"value\":\"250\",\"unit\":\"mL\"}")).put(parse("{\"value\":\"0.75\",\"unit\":\"L\"}")));
        expect(value(sample,"Water","") == 1, "mixed water units sum correctly");
        put(sample,"Mood",new JSONArray().put(parse("{\"value\":\"2\"}")).put(parse("{\"value\":\"4\"}")));
        expect(value(sample,"Mood","") == 3, "mood uses average");
        put(sample,"Exercise",new JSONArray().put(parse("{\"value\":\"0\"}")));
        expect(value(sample,"Exercise","") == 0, "explicit zero is a recorded value");
        expect(number("1,5") == 1.5 && Double.isNaN(number("invalid")), "numeric input handles comma and invalid text");
    }
    private void checkDailyFlow() throws Exception {
        tap("Menu"); tap("Daily");
        LocalDate today = LocalDate.now();
        type("What’s on my mind?", "QA persisted reflection");
        tap("Add daily goal"); type("Daily goal", "QA daily action"); tap("Save");
        tap("Next"); tap("QA daily action"); tap("Next");
        ui(() -> expect(named("QA daily action") == null, "completed daily goal stops carrying forward"));
        tap("Previous");
        ui(() -> expect(((CheckBox) named("QA daily action")).isChecked(), "completion retained on its day"));
        tap("Today");
        data.settings.edit().putString("waterUnit","mL").commit(); tap("Today");
        tap("Log Water"); type("Amount (mL)", "0"); tap("Save");
        ui(() -> expect(edit("Amount (mL)").getError() != null, "zero water rejected without dismissing editor"));
        type("Amount (mL)", "250"); tap("Save");
        expect(value(data.read(Period.DAY,today),"Water","") == .25, "water saved in selected unit");
        tap("Log Meal"); type("What did you have?", "QA meal"); tap("Save");
        tap("Log Snack, 0 logged"); type("What did you have?", "QA snack"); tap("Save");
        expect(value(data.read(Period.DAY,today),"Food","Meal") == 1 && value(data.read(Period.DAY,today),"Food","Snack") == 1, "food types counted separately");
        tap("Log Mood"); type("Amount (/ 5)", "6"); tap("Save");
        ui(() -> expect(edit("Amount (/ 5)").getError() != null, "out of range mood rejected"));
        type("Amount (/ 5)", "5"); tap("Save");
        tap("Menu"); tap("Add a custom habit"); type("Habit name", "QA habit");
        type("Unit, such as drinks or cigarettes", "sessions"); tap("Save");
        tap("Log QA habit"); type("Amount (sessions)", "2"); tap("Save");
        ui(() -> app.finish()); launch();
        expect(data.read(Period.DAY,today).optString("body").equals("QA persisted reflection"), "reflection survives activity close and reopen");
        ui(() -> expect(named("Log QA habit, 2 sessions") != null, "custom habit survives reopening"));
        tap("Menu"); tap("Weekly");
        ui(() -> expect(named("QA meal") == null && named("QA snack") == null, "reviews exclude food descriptions"));
        tap("Menu"); tap("Quarterly"); tap("Menu"); tap("Yearly");
        ui(() -> expect(named("Quarterly reviews") != null, "yearly review opens"));
    }
    private void checkPrivateDialog() {
        tap("Menu"); tap("Daily"); tap("Add daily goal");
        ui(() -> {
            EditText input = (EditText) lookup(v -> v instanceof EditText && "Daily goal".contentEquals(v.getContentDescription()));
            expect(input != null, "goal input exists");
            input.setText("QA unsaved goal");
            app.getSharedPreferences("privacy", Context.MODE_PRIVATE).edit().putBoolean("locked", true).commit();
            callActivityOnStop(app);
            expect(named("Unlock Enchiridion") != null, "backgrounding activates app lock");
            expect(named("QA unsaved goal") == null, "private editor is hidden while locked");
            app.onActivityResult(2, Activity.RESULT_CANCELED, null);
            expect(named("Unlock Enchiridion") != null && named("QA unsaved goal") == null, "cancelled authentication keeps editor hidden");
            app.onActivityResult(2, Activity.RESULT_OK, null);
            expect(named("QA unsaved goal") != null, "unsaved editor survives unlock");
            for (View root : WindowInspector.getGlobalWindowViews()) {
                if (!root.isShown()) continue;
                WindowManager.LayoutParams params = (WindowManager.LayoutParams) root.getLayoutParams();
                expect((params.flags & WindowManager.LayoutParams.FLAG_SECURE) != 0, "each journal window blocks screen capture");
            }
            app.getSharedPreferences("privacy", Context.MODE_PRIVATE).edit().putBoolean("locked", false).commit();
        });
        tap("Cancel");
    }
    private boolean enabled(String label) {
        View view = named(label);
        return view != null && view.isEnabled();
    }
    private boolean checked(String label) {
        View view = named(label);
        expect(view instanceof CompoundButton, "find checkbox " + label);
        return ((CompoundButton) view).isChecked();
    }
    private String aiPrompt() {
        View preview = lookup(v -> "ai-prompt-preview".equals(v.getTag()));
        expect(preview instanceof TextView, "show the exact text that can be shared with ChatGPT");
        return ((TextView) preview).getText().toString();
    }
    private void openAiSummaries() {
        tap("Menu");
        tap("AI summaries");
    }
    private void launchAiSummaries() {
        ui(() -> app.finish());
        launch();
        openAiSummaries();
    }
    private void checkSummarySharing(String reply, boolean direct) {
        tap("Share summary");
        ui(() -> {
            EditText copy = edit("Summary to share");
            expect(copy != null && !copy.isSaveEnabled(), "share copy stays out of saved view state");
            String text = copy.getText().toString();
            expect(text.endsWith("\n\n" + reply) && text.contains("Period covered") == direct, "share selected reply and known dates");
            expect(!text.contains("synthetic-2") && !text.contains("QA reflection") && !text.contains("QA Person")
                && !text.contains("QA habit") && !text.contains("Synthetic account"), "no extra journal, account or model data");
        });
        type("Summary to share", "Discarded draft");
        tap("Cancel");
        tap("Share summary");
        ui(() -> expect(edit("Summary to share").getText().toString().endsWith(reply), "cancel discards share edits"));
        ActivityMonitor monitor = new ActivityMonitor() {
            @Override public ActivityResult onStartActivity(Intent intent) {
                if (!Intent.ACTION_CHOOSER.equals(intent.getAction())) return null;
                Intent payload = intent.getParcelableExtra(Intent.EXTRA_INTENT);
                expect(payload != null && Intent.ACTION_SEND.equals(payload.getAction()) && "text/plain".equals(payload.getType()),
                    "share as plain text using system chooser");
                expect(payload.getExtras().size() == 1 && "Edited excerpt only".equals(payload.getStringExtra(Intent.EXTRA_TEXT))
                    && payload.getData() == null && payload.getPackage() == null && payload.getComponent() == null,
                    "only reviewed text leaves the editor and no recipient is preselected");
                return new ActivityResult(Activity.RESULT_CANCELED, null);
            }
        };
        addMonitor(monitor);
        try {
            type("Summary to share", " \n");
            tap("Choose app");
            ui(() -> expect(edit("Summary to share").getError() != null, "empty share rejected"));
            type("Summary to share", "Edited excerpt only");
            tap("Choose app");
            expect(monitor.getHits() == 1, "system chooser intercepted once without sharing externally");
        } finally { removeMonitor(monitor); }
        ui(() -> expect(named(reply) != null, "sharing leaves saved reply unchanged"));
    }

    private void checkAiSummariesFlow() throws JSONException {
        LocalDate today = LocalDate.now();
        LocalDate earlier = today.minusDays(40);
        LocalDate boundary = today.minusDays(29);
        LocalDate future = today.plusDays(1);
        String earlierWriting = "QA reflection outside recent range";
        String boundaryWriting = "QA reflection at recent range start";
        String futureWriting = "QA reflection dated tomorrow";
        String recentWriting = "QA reflection kept in original journal";
        String privateContact = "QA Person Must Stay Private";
        String reply = "QA ChatGPT observation linking recent habits and reflections.";
        JSONObject todayNote = data.read(Period.DAY, today);
        put(todayNote, "body", recentWriting);
        put(todayNote, "social", parse("{\"yes\":true,\"who\":\"" + privateContact + "\"}"));
        expect(data.save(Period.DAY, today, todayNote), "seed recent synthetic reflection and social log");
        Map<LocalDate, String> extraWriting = new LinkedHashMap<>();
        extraWriting.put(earlier, earlierWriting);
        extraWriting.put(boundary, boundaryWriting);
        extraWriting.put(future, futureWriting);
        extraWriting.forEach((day, writing) -> {
            JSONObject entry = data.read(Period.DAY, day);
            put(entry, "body", writing);
            expect(data.save(Period.DAY, day, entry), "seed synthetic reflection on " + day);
        });
        Map<String, ?> sourceJournal = new HashMap<>(data.notes.getAll());
        SharedPreferences ai = getTargetContext().getSharedPreferences("ai-summaries", Context.MODE_PRIVATE);

        launchAiSummaries();
        ui(() -> {
            expect(!enabled("Generate insights"), "insights cannot be generated without consent");
            expect(!enabled("Add ChatGPT reply"), "replies cannot be saved without consent");
        });
        tap("Enable AI summaries");
        tap("Enable");
        expect(ai.getBoolean("enabled", false), "accepting consent is recorded on the phone");
        ui(() -> {
            expect(checked("Include habit logs"), "habit logs are selected by default");
            expect(!checked("Include daily writing"), "daily writing starts excluded");
            expect(!checked("Use full history"), "full history starts excluded");
        });
        tap("Generate insights");
        ui(() -> {
            expect(named("Review what you’ll share") != null, "generation first opens a prompt review");
            String prompt = aiPrompt();
            expect(prompt.contains("QA habit"), "habit-only prompt includes a selected custom habit");
            expect(!prompt.contains(recentWriting), "habit-only prompt excludes journal writing");
            expect(!prompt.contains(privateContact), "habit-only prompt excludes social contact names");
            expect(!prompt.contains("QA meal") && !prompt.contains("QA snack"),
                "habit-only prompt excludes meal and snack descriptions");
            expect(enabled("Copy prompt") && enabled("Open ChatGPT"), "handoff controls are available after review");
            ClipData clip = JournalActivity.createAiPromptClip(prompt);
            expect(clip.getItemCount() == 1 && prompt.contentEquals(clip.getItemAt(0).getText()),
                "the prepared clipboard item contains exactly the reviewed text");
            expect(clip.getDescription().getExtras() != null
                    && clip.getDescription().getExtras().getBoolean(ClipDescription.EXTRA_IS_SENSITIVE),
                "the prepared clipboard item marks journal data as sensitive");
        });
        tap("Close");

        tap("Include habit logs");
        tap("Include daily writing");
        tap("Generate insights");
        ui(() -> {
            String prompt = aiPrompt();
            expect(prompt.contains(recentWriting), "selected writing appears in the preview");
            expect(prompt.contains(boundaryWriting), "recent range includes its first day");
            expect(!prompt.contains(earlierWriting), "recent range excludes older reflections");
            expect(!prompt.contains(futureWriting), "recent range excludes future entries");
            expect(!prompt.contains("QA habit"), "deselecting habit logs excludes custom habit data");
        });
        tap("Close");
        tap("Use full history");
        ui(() -> expect(enabled("Allow full history"), "full history requires separate confirmation"));
        tap("Cancel");
        ui(() -> expect(!checked("Use full history"), "cancelling full-history consent keeps it turned off"));
        tap("Generate insights");
        ui(() -> expect(!aiPrompt().contains(earlierWriting), "cancelled full-history consent never includes older entries"));
        tap("Close");
        tap("Use full history");
        tap("Allow full history");
        tap("Generate insights");
        ui(() -> {
            String prompt = aiPrompt();
            expect(prompt.contains(earlierWriting), "confirmed full history includes older writing");
            expect(!prompt.contains(futureWriting), "full history excludes future entries");
        });
        tap("Close");

        tap("Add ChatGPT reply");
        type("ChatGPT reply", reply);
        tap("Save");
        JSONArray saved = new JSONArray(ai.getString("summaries", "[]"));
        expect(saved.length() == 1 && reply.equals(saved.getJSONObject(0).optString("text")),
            "the copied reply is stored in private AI summary preferences");
        tap("View summary");
        ui(() -> expect(named("Saved summary") != null && named(reply) != null, "saved reply is readable in the app"));
        checkSummarySharing(reply, false);
        tap("Close");

        launchAiSummaries();
        ui(() -> {
            expect(!checked("Use full history"), "full history resets when summaries reopen");
            expect(!checked("Include daily writing"), "daily writing resets when summaries reopen");
        });
        tap("View summary");
        ui(() -> expect(named(reply) != null, "saved reply survives relaunch"));
        tap("Close");
        tap("Withdraw AI consent");
        tap("Cancel");
        ui(() -> expect(enabled("View summary"), "cancelling withdrawal keeps the summary"));
        expect(ai.getBoolean("enabled", false) && ai.contains("summaries"), "cancelling withdrawal keeps stored consent and reply");
        tap("Withdraw AI consent");
        tap("Delete summaries and turn off");
        ui(() -> {
            expect(enabled("Enable AI summaries"), "withdrawal returns to the consent screen");
            expect(!enabled("Generate insights") && !enabled("View summary"),
                "withdrawal disables generation and hides the deleted summary");
        });
        expect(ai.getAll().isEmpty(), "withdrawal deletes saved replies and consent from app storage");
        expect(sourceJournal.equals(data.notes.getAll()), "withdrawal leaves all original journal data intact");

        launchAiSummaries();
        ui(() -> expect(enabled("Enable AI summaries"), "withdrawal survives relaunch"));
        tap("Enable AI summaries");
        tap("Enable");
        ui(() -> {
            expect(!enabled("View summary") && named(reply) == null, "new consent starts with no saved replies");
            expect(!checked("Use full history"), "new consent requires a new full-history choice");
        });
        expect(!ai.contains("summaries"), "renewing consent leaves no stored summaries");
        expect(sourceJournal.equals(data.notes.getAll()), "new consent does not change journal entries");
    }
    private static final class TestPlan extends ChatGptPlanClient {
        static final String REPLY = "Synthetic insight returned directly.";
        volatile int refreshes, sends;
        boolean history;
        volatile int failAt;
        final List<String> sentParts = new ArrayList<>();
        volatile String prompt, model, revoked;
        final CountDownLatch pending = new CountDownLatch(1), release = new CountDownLatch(1),
            returned = new CountDownLatch(1), disconnected = new CountDownLatch(1);
        @Override Credentials refresh(Credentials previous) {
            refreshes++;
            return new Credentials(previous.clientId, previous.subject, "fresh", "rotated", System.currentTimeMillis() + 3_600_000);
        }
        @Override JSONArray models(Credentials credentials) throws Exception {
            if (!credentials.accessToken.equals("fresh")) throw new Exception("stale credentials");
            return new JSONArray().put(new JSONObject().put("slug", "hidden").put("visibility", "hide"))
                .put(new JSONObject().put("slug", "synthetic-1").put("display_name", "First").put("visibility", "list"))
                .put(new JSONObject().put("slug", "synthetic-1").put("visibility", "list"))
                .put(new JSONObject().put("slug", "synthetic-2").put("display_name", "Second").put("visibility", "list"));
        }
        @Override String generate(Credentials credentials, String selected, String text) throws Exception {
            prompt = text;
            model = selected;
            if (history) {
                sentParts.add(text);
                if (++sends == failAt) throw new ChatGptPlanProtocol.Failure("usage_unavailable");
                return REPLY;
            }
            if (++sends == 1) throw new ChatGptPlanProtocol.Failure("usage_unavailable");
            if (sends == 2) return REPLY;
            // Simulate a transport which ignores cancellation and finishes late.
            pending.countDown();
            release.await(15, TimeUnit.SECONDS);
            returned.countDown();
            return "Do not archive this cancelled reply";
        }
        @Override boolean revoke(Credentials credentials) {
            revoked = credentials.refreshToken;
            disconnected.countDown();
            return true;
        }
    }
    private void awaitControl(String value) {
        boolean[] ready = {false};
        for (int i = 0; i < 60 && !ready[0]; i++) {
            ui(() -> ready[0] = enabled(value));
            if (!ready[0]) SystemClock.sleep(100);
        }
        expect(ready[0], "wait for " + value);
    }
    private void launchDirect(TestPlan plan) {
        ui(() -> app.finish());
        launch();
        ui(() -> app.chatFactory = () -> plan);
        openAiSummaries();
    }
    private void checkDirectFlow() throws Exception {
        Context context = getTargetContext();
        SharedPreferences ai = context.getSharedPreferences("ai-summaries", Context.MODE_PRIVATE);
        Map<String, ?> journal = new HashMap<>(data.notes.getAll());
        ChatGptAccountStore store = new ChatGptAccountStore(context);
        expect(store.registrations().length() == 0, "no previous sandbox registrations");
        String id = store.save(new ChatGptPlanClient.Credentials("oaiapp_synthetic", "synthetic-user", "expired", "old", 1),
            "Synthetic account", store.revision());
        TestPlan plan = new TestPlan();
        launchDirect(plan);
        awaitControl("Connected · Synthetic account");
        tap("Generate insights");
        String[] reviewed = {null};
        ui(() -> {
            reviewed[0] = aiPrompt();
            expect(reviewed[0].contains("QA habit") && !reviewed[0].contains("QA reflection")
                && !reviewed[0].contains("QA Person"), "direct preview excludes private text by default");
            expect(!enabled("Send to ChatGPT"), "no send button before model list");
        });
        tap("Load ChatGPT models");
        awaitControl("Send to ChatGPT");
        expect(plan.sends == 0 && plan.refreshes == 1, "refresh and model load send no entries");
        expect(store.load(id).refreshToken.equals("rotated"), "store replacement credential");
        ui(() -> {
            Spinner picker = (Spinner) named("ChatGPT model");
            expect(picker.getCount() == 2 && picker.getItemAtPosition(1).equals("Second"), "visible unique models only");
            picker.setSelection(1);
        });
        tap("Send to ChatGPT");
        awaitControl(JournalChatGpt.explain("usage_unavailable"));
        expect(plan.sends == 1 && !ai.contains("summaries"), "a plan limit neither retries nor saves");
        expect(reviewed[0].equals(plan.prompt) && "synthetic-2".equals(plan.model), "send only the reviewed prompt to the selected model");
        tap("Send to ChatGPT");
        awaitControl("Saved summary");
        ui(() -> expect(named(TestPlan.REPLY) != null, "show direct reply immediately"));
        checkSummarySharing(TestPlan.REPLY, true);
        JSONArray archive = new JSONArray(ai.getString("summaries", "[]"));
        JSONObject entry = archive.getJSONObject(0);
        expect(archive.length() == 1 && entry.getString("text").equals(TestPlan.REPLY)
            && entry.getString("model").equals("synthetic-2") && entry.has("date") && entry.has("start") && entry.has("end")
            && !entry.has("prompt"), "save only response, model and dates");
        tap("Close");
        launchDirect(plan);
        tap("View summary");
        ui(() -> expect(named(TestPlan.REPLY) != null, "direct response survives relaunch"));
        tap("Close");
        tap("Generate insights");
        tap("Load ChatGPT models");
        awaitControl("Send to ChatGPT");
        tap("Send to ChatGPT");
        try {
            expect(plan.pending.await(5, TimeUnit.SECONDS), "third request is pending");
            ui(() -> expect(!enabled("Send to ChatGPT"), "prevent duplicate submission"));
            tap("Cancel request");
            tap("Withdraw AI consent");
            tap("Delete summaries and turn off");
            expect(plan.disconnected.await(5, TimeUnit.SECONDS) && "rotated".equals(plan.revoked), "revoke the rotated credential");
            expect(store.activeId().isEmpty() && !store.connected(id), "remove local access on withdrawal");
        } finally { plan.release.countDown(); }
        expect(plan.returned.await(5, TimeUnit.SECONDS), "late result simulation completed");
        awaitControl("Enable AI summaries");
        expect(ai.getAll().isEmpty() && plan.refreshes == 1 && plan.sends == 3, "no late save, extra refresh or automatic retry");
        expect(journal.equals(data.notes.getAll()), "direct flow preserves all journal entries");
    }

    private String calendarLabel(LocalDate day, boolean saved) {
        return day.format(DateTimeFormatter.ofPattern("EEEE d MMMM uuuu"))+(saved?", entry saved":", empty");
    }
    // Run after reinstalling a newly built sandbox over the completed suite.
    // Locate the synthetic day by its fixture so the check works after midnight.
    private void checkHistory(Context c) throws Exception {
        Map<String, ?> original = new HashMap<>(data.notes.getAll());
        SharedPreferences ai = c.getSharedPreferences("ai-summaries", Context.MODE_PRIVATE);
        ChatGptAccountStore store = new ChatGptAccountStore(c);
        LocalDate old = LocalDate.of(2017, 3, 3);
        Set<String> added = new HashSet<>();
        String id = store.save(new ChatGptPlanClient.Credentials("oaiapp_synthetic", "synthetic-user", "fresh", "rotated",
            System.currentTimeMillis()+3600000), "Synthetic account", store.revision());
        try {
            for (Period p : Period.values()) {
                String key = p.key(old);
                expect(!original.containsKey(key) && !original.containsKey("draft/"+key), "free fixture location");
                added.add(key);
                expect(data.save(p, old, new JSONObject().put("body", "Early "+p.label+" record")), "seed old " + p.label);
            }
            expect(ai.edit().putBoolean("enabled", true).commit(), "synthetic consent");
            TestPlan plan = new TestPlan();
            plan.history = true;
            launch();
            ui(() -> app.chatFactory = () -> plan);
            tap("Insights");
            awaitControl("Send entire journal");
            expect(plan.sends == 0, "opening shortcut never sends");
            tap("Send entire journal");
            awaitControl("Saved summary");
            expect(plan.sends == 1 && "synthetic-1".equals(plan.model), "two taps generate exactly one short request");
            for (Period p : Period.values()) expect(plan.prompt.contains("Early "+p.label+" record"), "covers "+p.label);
            expect(plan.prompt.contains("QA daily action") && plan.prompt.contains("QA habit")
                && plan.prompt.contains("QA reflection kept"), "includes goals, habits and recent writing");
            expect(!plan.prompt.contains("QA Person") && !plan.prompt.contains("QA meal")
                && !plan.prompt.contains("QA snack"), "contact and food details excluded");
            JSONObject entry = new JSONArray(ai.getString("summaries","[]")).getJSONObject(0);
            expect(entry.getBoolean("whole") && entry.getInt("days") >= 2 && entry.getInt("reviews") >= 4
                && entry.getString("start").equals("2017-01-01") && !entry.has("prompt"), "archive coverage without source");
            tap("Close");
            tap("Close");
            tap("Insights");
            awaitControl("Send entire journal");
            tap("Preview exact text");
            ui(() -> expect(aiPrompt().equals(plan.prompt), "exact same full history available for inspection"));
            tap("Hide exact text");
            tap("View latest summary");
            awaitControl("Saved summary");
            expect(plan.sends == 1, "reading saved summary never regenerates");
            tap("Close");
            tap("Close");
            String filler = new String(new char[51000]).replace('\0','a');
            expect(data.save(Period.DAY, old, new JSONObject().put("body", "first marker "+filler+" last marker")),
                "large synthetic entry");
            AiSummarySource.Preview longPreview = AiSummarySource.create(data, LocalDate.now(), true, true, true);
            expect(longPreview.requests.count == 3, "two sections plus one synthesis");
            tap("Insights");
            awaitControl("Send entire journal");
            ui(() -> expect(lookup(v -> v instanceof TextView && ((TextView)v).getText().toString()
                .contains("3 ChatGPT requests")) != null, "request count visible before sending"));
            tap("Preview exact text");
            ui(() -> expect(aiPrompt().contains("first marker"), "preview start of long entry"));
            tap("Next part");
            ui(() -> expect(aiPrompt().contains("last marker"), "preview end of long entry"));
            tap("Hide exact text");
            String archiveBefore = ai.getString("summaries", "");
            plan.failAt = 3;
            tap("Send entire journal");
            awaitControl(JournalChatGpt.explain("usage_unavailable"));
            expect(archiveBefore.equals(ai.getString("summaries","")) && plan.sends == 3, "failed part leaves archive unchanged");
            tap("Send entire journal");
            awaitControl("Saved summary");
            expect(plan.sends == 6 && plan.sentParts.subList(3,5).equals(longPreview.requests.parts),
                "explicit retry submits both previewed parts exactly");
            expect(plan.prompt.indexOf(TestPlan.REPLY) >= 0 && plan.prompt.lastIndexOf(TestPlan.REPLY) > plan.prompt.indexOf(TestPlan.REPLY),
                "synthesis includes both section replies");
            expect(new JSONArray(ai.getString("summaries", "[]")).length() == 2, "one final record added");
            String longEntry = new String(new char[43999]).replace('\0','a') + "🌿" + new String(new char[410000]).replace('\0','z');
            JournalRequests large = new JournalRequests(longEntry);
            expect(large.parts.size() == 11 && large.count == 14, "bounded multi-stage requests");
            StringBuilder recovered = new StringBuilder();
            for (String part : large.parts) {
                expect(part.length() <= 48000 && !Character.isHighSurrogate(part.charAt(part.length()-1)), "safe text boundary");
                recovered.append(part.substring(part.indexOf("\n\n")+2));
            }
            expect(longEntry.contentEquals(recovered), "preserve all long journal text");
            String result = large.run((part, number) -> "part-"+number);
            expect(result.equals("part-14"), "only final synthesis returned");
            try {
                large.run((part, number) -> { if (number == 2) throw new InterruptedException(); return "first"; });
                throw new AssertionError("must stop on interrupted part");
            } catch (InterruptedException expected) { steps++; }
        } finally {
            if (app != null) ui(() -> app.finish());
            store.clear(id);
            ai.edit().remove("enabled").remove("summaries").remove("model/"+id).commit();
            SharedPreferences.Editor edit = data.notes.edit();
            for (String key : added) edit.remove(key).remove("draft/"+key);
            edit.commit();
        }
        expect(original.equals(data.notes.getAll()), "existing journal unchanged");
    }

    private void checkUpdate(Context c) throws Exception {
        LocalDate day = data.dates(Period.DAY).stream()
            .filter(date -> "QA reflection kept in original journal".equals(data.read(Period.DAY, date).optString("body")))
            .findFirst().orElseThrow(() -> new AssertionError("expected completed synthetic journal fixture"));
        JSONObject note = data.read(Period.DAY, day);
        expect(value(note, "Water", "") == .25, "water survives update");
        expect(value(note, "Food", "Meal") == 1 && value(note, "Food", "Snack") == 1, "food counts survive update");
        expect(value(note, "Mood", "") == 5, "rating survives update");
        expect("mL".equals(data.settings.getString("waterUnit", "")), "unit setting survives update");
        expect(data.goals(Period.DAY, day).stream().anyMatch(g -> "QA daily action".equals(g.optString("text"))),
            "daily goal survives update");
        expect(data.goals(Period.DAY, day.plusDays(2)).stream().noneMatch(g -> "QA daily action".equals(g.optString("text"))),
            "goal completion survives update");
        expect(data.read(Period.MONTH, day).getJSONObject("weeklyAchievements").length() == 2, "monthly decisions survive update");
        expect(AiSummarySource.create(data, day, false, true, false).prompt.contains("QA habit"), "custom habit survives update");
        expect(c.getSharedPreferences("ai-summaries", Context.MODE_PRIVATE).getAll().isEmpty(), "consent remains withdrawn");
        ChatGptAccountStore store = new ChatGptAccountStore(c);
        JSONArray registrations = store.registrations();
        expect(registrations.length() == 1 && "Synthetic account".equals(registrations.getJSONObject(0).getString("label")),
            "synthetic client mapping survives update");
        expect(store.activeId().isEmpty() && !store.connected(registrations.getJSONObject(0).getString("id")),
            "no restored access after update");
    }
    @Override public void onStart() {
        Bundle result=new Bundle();
        try {
            Context c=getTargetContext();
            boolean sandbox = c.getPackageName().equals("au.equinoxsolstice.enchiridion.journalqa");
            if (!sandbox && !c.getPackageName().equals("au.equinoxsolstice.enchiridion.qacheck")) throw new AssertionError("unexpected test package");
            if (sandbox && c.checkSelfPermission("android.permission.INTERNET") == android.content.pm.PackageManager.PERMISSION_GRANTED)
                throw new AssertionError("sandbox must be offline");
            data=new JournalData(c);
            if (verifyHistory) {
                if (!sandbox) throw new AssertionError("history requires offline sandbox");
                checkUpdate(c);
                checkHistory(c);
                checkUpdate(c);
                result.putString("checks", "Passed "+steps+" history and preservation checks");
                finish(Activity.RESULT_OK, result);
                return;
            }
            if (verifySharing) {
                if (!sandbox) throw new AssertionError("sharing test requires offline sandbox");
                checkUpdate(c);
                SharedPreferences ai = c.getSharedPreferences("ai-summaries", Context.MODE_PRIVATE);
                Map<String, ?> original = new HashMap<>(data.notes.getAll());
                for (boolean direct : new boolean[] {false, true}) {
                    JSONObject value = new JSONObject().put("date", "2026-12-10").put("text", "Synthetic reply only");
                    if (direct) value.put("model", "synthetic-2").put("start", "2026-12-01").put("end", "2026-12-10");
                    String saved = new JSONArray().put(value).toString();
                    expect(ai.edit().putBoolean("enabled", true).putString("summaries", saved).commit(), "create fixture");
                    try {
                        launch();
                        ui(() -> app.chatFactory = TestPlan::new);
                        openAiSummaries();
                        tap("View summary");
                        checkSummarySharing("Synthetic reply only", direct);
                        expect(saved.equals(ai.getString("summaries", "")), "saved original is identical");
                    } finally {
                        if (app != null) ui(() -> app.finish());
                        if (saved.equals(ai.getString("summaries", "")))
                            ai.edit().remove("summaries").remove("enabled").commit();
                    }
                }
                expect(original.equals(data.notes.getAll()), "sharing preserves journal");
                result.putString("checks", "Passed "+steps+" update and sharing checks");
                finish(Activity.RESULT_OK, result);
                return;
            }
            if (verifyUpdate) {
                if (!sandbox) throw new AssertionError("update test requires offline sandbox");
                checkUpdate(c);
                result.putString("checks","Passed "+steps+" sandbox update checks");
                finish(Activity.RESULT_OK, result);
                return;
            }
            if (!data.notes.getAll().isEmpty()) throw new AssertionError("test package is not fresh");
            checkRules();
            steps += ChatGptProtocolChecks.run();
            data.settings.edit().putBoolean("tourSeen",true).commit();
            LocalDate today=LocalDate.now(), first=today.withDayOfMonth(1), saved=first.withDayOfMonth(12), empty=first.withDayOfMonth(15);
            LocalDate week=Period.WEEK.start(first.plusDays(8));
            JSONObject g=item("QA walk",""), next=item("QA read","");
            JSONObject w=new JSONObject();
            put(w,"currentGoals",new JSONArray().put(g));
            put(w,"goals",new JSONArray().put(next));
            data.save(Period.WEEK,week,w);
            JSONObject soc=new JSONObject(),day=new JSONObject();
            put(soc,"yes",true);put(soc,"who","QA contact");put(day,"social",soc);
            data.save(Period.DAY,saved,day);
            LocalDate legacy=first.plusMonths(1);
            JSONObject old=new JSONObject(),raw=new JSONObject();put(raw,"value","15");put(raw,"unit","min");
            put(old,"Socialising",new JSONArray().put(raw));data.save(Period.DAY,legacy,old);
            launch();
            checkHeader();
            ui(()->expect(named("Daily")==null && named("Weekly")==null,"main page has no period choices"));
            tap("Menu");
            ui(()->expect(named("Weekly")!=null && named("Quarterly")!=null && named("Yearly")!=null,"drawer contains reviews"));
            tap("Monthly");
            ui(()->expect(named("Weekly reviews")!=null && named("Weekly goal achievements")!=null,"monthly sections coexist"));
            tap("QA walk, Achieved");tap("QA read, Not achieved");
            JSONObject flags=data.read(Period.MONTH,today).getJSONObject("weeklyAchievements");
            expect(flags.getBoolean(g.getString("id")) && !flags.getBoolean(next.getString("id")),"saved both monthly choices");
            LocalDate future=first.plusMonths(1).plusWeeks(1);
            expect(data.goals(Period.WEEK,future).stream().noneMatch(item->item.optString("id").equals(g.optString("id"))),"monthly achievement ends future rollover");
            expect(data.goals(Period.WEEK,future).stream().anyMatch(item->item.optString("id").equals(next.optString("id"))),"unachieved goal rolls forward");
            tap("Menu");tap("Calendar");tap("Previous month");tap("Next month");
            ui(()->expect(named(calendarLabel(saved,true))!=null && named(calendarLabel(empty,false))!=null,"calendar distinguishes saved and empty"));
            tap(calendarLabel(empty,false));
            expect(!data.notes.contains(Period.DAY.key(empty)),"opening empty day does not save");
            tap("Menu");tap("Calendar");tap(calendarLabel(saved,true));tap("Log Socialising, Yes");
            tap("Remove");tap("Cancel");
            expect(data.read(Period.DAY,saved).has("social"),"cancel keeps social check-in");
            tap("Log Socialising, Yes");tap("Remove");tap("Remove");
            expect(Double.isNaN(socialResult(data.read(Period.DAY,saved))),"deletion means no log");
            tap("Menu");tap("Calendar");
            ui(()->expect(named(calendarLabel(saved,false))!=null,"deleting last record clears marker"));
            tap("Next month");tap(calendarLabel(legacy,true));tap("Log Socialising, Yes");tap("Remove");tap("Remove");
            expect(Double.isNaN(socialResult(data.read(Period.DAY,legacy))),"legacy deletion clears result");
            ui(()->app.finish()); launch();tap("Menu");tap("Monthly");
            ui(()->expect(((RadioButton)named("QA walk, Achieved")).isChecked()
                    && ((RadioButton)named("QA read, Not achieved")).isChecked(),"monthly choices survive reopening"));
            checkDailyFlow();
            checkPrivateDialog();
            checkAiSummariesFlow();
            if (sandbox) checkDirectFlow();
            result.putString("checks","Passed "+steps+" checks and UI actions"); finish(Activity.RESULT_OK,result);
        } catch(Throwable t) {result.putString("failure",android.util.Log.getStackTraceString(t));finish(Activity.RESULT_CANCELED,result);}
    }
}
