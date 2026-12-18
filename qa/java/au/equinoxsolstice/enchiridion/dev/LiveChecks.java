package au.equinoxsolstice.enchiridion.dev;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inspector.WindowInspector;
import android.widget.*;
import java.lang.reflect.Proxy;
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
    private String phase;
    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        phase = args == null ? null : args.getString("phase");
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
    private static class TestPlan extends ChatGptPlanClient {
        static final String REPLY = "Synthetic insight returned directly.";
        volatile int refreshes, sends;
        boolean history;
        volatile int failAt;
        volatile boolean restrictModels;
        volatile int restrictAt;
        final List<String> sentParts = new ArrayList<>();
        volatile String prompt, model, revoked;
        final CountDownLatch pending = new CountDownLatch(1), release = new CountDownLatch(1),
            returned = new CountDownLatch(1), disconnected = new CountDownLatch(1);
        @Override Credentials refresh(Credentials previous) {
            refreshes++;
            return new Credentials(previous.clientId, previous.subject, "fresh", "rotated", System.currentTimeMillis() + 3_600_000);
        }
        @Override JSONArray models(Credentials credentials) throws Exception {
            if (restrictModels) throw httpFailure(ChatGptPlanProtocol.RESOURCE + "/models", 403);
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
                if (sends == restrictAt) throw httpFailure(ChatGptPlanProtocol.RESOURCE + "/responses", 403);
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
    private final class RecoveryPlan extends TestPlan {
        volatile int loads, signIns;
        int expireAt;
        @Override JSONArray models(Credentials credentials) throws Exception {
            if (++loads == 1) throw new java.io.IOException();
            return super.models(credentials);
        }
        @Override String generate(Credentials credentials, String selected, String text) throws Exception {
            if (sends == 0) { sends++; throw new java.io.IOException(); }
            if (sends + 1 == expireAt) { sends++; throw httpFailure(ChatGptPlanProtocol.RESOURCE + "/responses", 401); }
            return super.generate(credentials, selected, text);
        }
        @Override Authorization authorize(String host, String selected, String hint, String packageName,
                java.util.function.Consumer<String> launch, java.util.function.BooleanSupplier current) throws Exception {
            if (!"oaiapp_synthetic".equals(selected)) throw new AssertionError("reuse the preview account");
            signIns++;
            ui(() -> callActivityOnNewIntent(app, new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)));
            ChatGptPlanProtocol.Attempt attempt = new ChatGptPlanProtocol.Attempt(host, 12345, selected, System.currentTimeMillis());
            return new Authorization(attempt, attempt.callback(attempt.redirectUri + "?code=fake&state=" + attempt.state,
                System.currentTimeMillis()));
        }
        @Override Credentials exchange(ChatGptPlanProtocol.Attempt attempt, ChatGptPlanProtocol.Callback callback) {
            return new Credentials(callback.clientId, "synthetic-user", "fresh", "renewed", System.currentTimeMillis()+3600000);
        }
    }
    private void checkRecovery(Context c, boolean multiple) throws Exception {
        Map<String, ?> original = new HashMap<>(data.notes.getAll());
        SharedPreferences ai = c.getSharedPreferences("ai-summaries", Context.MODE_PRIVATE);
        ChatGptAccountStore store = new ChatGptAccountStore(c);
        String id = store.save(new ChatGptPlanClient.Credentials("oaiapp_synthetic", "synthetic-user", "fresh", "old",
            System.currentTimeMillis()+3600000), "Synthetic account", store.revision());
        try {
            expect(ai.edit().putBoolean("enabled", true).commit(), "synthetic consent");
            RecoveryPlan plan = new RecoveryPlan();
            plan.history = true;
            // After the network failure, expire on the first or second part.
            plan.expireAt = multiple ? 3 : 2;
            launch();
            if (multiple) {
                LocalDate today = LocalDate.now();
                SharedPreferences notes = c.getSharedPreferences("qa-recovery-" + today, Context.MODE_PRIVATE);
                JournalData isolated = useTestJournal(c, notes);
                String body = "QA reflection kept " + new String(new char[51000]).replace('\0','x');
                expect(isolated.save(Period.DAY, today, new JSONObject().put("body", body)), "seed multi-part review");
            }
            ui(() -> app.chatFactory = () -> plan);
            openAiSummaries();
            tap("Include daily writing");
            tap("Include habit logs");
            tap("Generate insights");
            String[] reviewed = {null};
            ui(() -> reviewed[0] = aiPrompt());
            expect(reviewed[0].contains("QA reflection kept") && !reviewed[0].contains("QA habit"), "writing-only preview");
            tap("Load ChatGPT models");
            awaitControl("Retry loading models");
            expect(plan.loads == 1 && plan.sends == 0, "no automatic model retry or send");
            tap("Retry loading models");
            awaitControl("Send to ChatGPT");
            ui(() -> ((Spinner) named("ChatGPT model")).setSelection(1));
            tap("Send to ChatGPT");
            awaitControl(JournalChatGpt.explain("network"));
            expect(plan.sends == 1 && !ai.contains("summaries"), "network error waits for explicit retry");
            tap("Send to ChatGPT");
            awaitControl("Sign in again");
            ui(() -> expect(!enabled("Send to ChatGPT") && reviewed[0].equals(aiPrompt()), "expired access preserves preview and blocks send"));
            tap("Sign in again");
            tap("Cancel");
            expect(plan.signIns == 0 && plan.sends == plan.expireAt, "cancelling sign-in leaves preview pending");
            tap("Sign in again");
            tap("Continue with ChatGPT");
            awaitControl("Send to ChatGPT");
            expect(plan.signIns == 1 && plan.loads == 3 && plan.sends == plan.expireAt && !ai.contains("summaries")
                && store.load(id).refreshToken.equals("renewed"), "renewal only reloads models");
            ui(() -> expect(reviewed[0].equals(aiPrompt()) && ((Spinner) named("ChatGPT model")).getSelectedItemPosition() == 1,
                "same writing and chosen model after renewal"));
            ui(() -> expect((lookup(v -> v instanceof TextView && ((TextView)v).getText().toString()
                .contains("restarts the review from the first part")) != null) == multiple, "restart warning only for multi-part retry"));
            int retryStart = plan.sentParts.size();
            tap("Send to ChatGPT");
            awaitControl("Saved summary");
            expect(plan.sends == plan.expireAt + (multiple ? 3 : 1) && reviewed[0].equals(plan.sentParts.get(retryStart))
                && "synthetic-2".equals(plan.model)
                && new JSONArray(ai.getString("summaries","[]")).length() == 1, "only deliberate send saves the selected review");
        } finally {
            if (app != null) ui(() -> app.finish());
            store.clear(id);
            ai.edit().remove("enabled").remove("summaries").remove("model/"+id).commit();
        }
        expect(original.equals(data.notes.getAll()), "recovery leaves synthetic journal unchanged");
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

    // Fail only the first attempt to replace a draft with a saved entry.
    // The draft, the retry and the second process use real sandbox preferences.
    private SharedPreferences failFirstSave(SharedPreferences store, String draft, boolean[] failed) {
        return (SharedPreferences) Proxy.newProxyInstance(getClass().getClassLoader(),
            new Class<?>[]{SharedPreferences.class}, (proxy, method, args) -> {
                if (failed[0] || !method.getName().equals("edit")) return method.invoke(store, args);
                SharedPreferences.Editor edit = store.edit();
                boolean[] replacing = {false};
                return Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{SharedPreferences.Editor.class},
                    (editor, action, values) -> {
                        if (action.getName().equals("remove") && draft.equals(values[0])) replacing[0] = true;
                        if (replacing[0] && action.getName().equals("commit")) {
                            failed[0] = true;
                            return false;
                        }
                        Object result = action.invoke(edit, values);
                        return result == edit ? editor : result;
                    });
            });
    }

    private JournalData useTestJournal(Context c, SharedPreferences notes) throws Exception {
        JournalData isolated = new JournalData(new ContextWrapper(c) {
            @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                return name.equals("native-journal") ? notes : super.getSharedPreferences(name, mode);
            }
        });
        java.lang.reflect.Field source = JournalActivity.class.getDeclaredField("data");
        source.setAccessible(true);
        ui(() -> {
            try { source.set(app, isolated); }
            catch (IllegalAccessException e) { throw new AssertionError(e); }
        });
        tap("Today");
        return isolated;
    }

    private void checkUnreadable(Context c) throws Exception {
        Map<String, ?> original = new HashMap<>(data.notes.getAll());
        LocalDate today = LocalDate.now();
        String key = Period.DAY.key(today), next = Period.DAY.key(today.plusDays(1));
        String priorWeek = Period.WEEK.key(today.minusWeeks(1));
        String saved = new JSONObject().put("body", "Synthetic saved entry").toString();
        String bad = "{invalid synthetic draft";
        SharedPreferences store = c.getSharedPreferences("qa-unreadable-" + today, Context.MODE_PRIVATE);
        expect(store.edit().putString(key, saved).putString("draft/" + key, bad)
            .putString(next, saved).putString(priorWeek, bad).commit(), "seed isolated unreadable entries");
        Map<String, ?> before = new HashMap<>(store.getAll());
        launch();
        try {
            JournalData journal = useTestJournal(c, store);
            String body = "What’s on my mind?";
            ui(() -> expect(named("Editing paused") != null && edit(body) == null && named("Log Meal") == null,
                "damaged draft cannot be overwritten by editing or logging"));
            tap("Try reading again");
            tap("Menu"); tap("Calendar");
            checkCalendarCell(today, true);
            tap(calendarLabel(today, true));
            ui(() -> expect(named("Editing paused") != null && enabled("Next"), "calendar returns to navigable warning"));
            tap("Menu"); tap("Weekly");
            String unavailable = "Could not read the entry for " + Period.DAY.title(today) + ". Charts are unavailable for this period.";
            ui(() -> expect(named(unavailable) != null && edit("Reflection on the past week") != null,
                "unreadable day and previous week leave weekly reflection usable"));
            tap("Menu"); tap("Monthly");
            ui(() -> expect(named(unavailable) != null && edit("Reflection on the month") != null,
                "monthly review stays open without partial charts"));
            expect(before.equals(store.getAll()), "navigation preserved saved entry, damaged draft and review");
            try {
                AiSummarySource.create(journal, today.plusDays(1), true, true, true);
                throw new AssertionError("must not create a partial whole-journal request");
            } catch (UnreadableEntry expected) {
                expect(!expected.getMessage().contains(bad), "error excludes source text");
            }
            tap("Menu"); tap("Daily"); tap("Today"); tap("Next");
            ui(() -> expect("Synthetic saved entry".contentEquals(edit(body).getText()), "neighbour still readable"));
            ui(() -> expect(named("Log Meal") != null, "unavailable carried goals leave trackers usable"));
            type(body, "Synthetic updated neighbour");
            tap("Previous"); tap("Next");
            ui(() -> expect("Synthetic updated neighbour".contentEquals(edit(body).getText()), "neighbour saves and reopens"));
            expect(saved.equals(store.getString(key, null)) && bad.equals(store.getString("draft/" + key, null))
                && bad.equals(store.getString(priorWeek, null)), "neighbour edit preserves both damaged records and saved copy");
        } finally { ui(() -> app.finish()); }
        expect(original.equals(data.notes.getAll()), "original sandbox journal unchanged");
    }

    private void checkOfflineInsights(Context c) throws Exception {
        SharedPreferences store = c.getSharedPreferences("qa-offline-insights", Context.MODE_PRIVATE);
        LocalDate today = LocalDate.now();
        Map<String, ?> original = new HashMap<>(store.getAll());
        expect(original.isEmpty(), "dedicated fixture is empty");
        launch();
        try {
            JournalData journal = useTestJournal(c, store);
            tap("Insights");
            awaitControl("No daily entries through " + today.format(DateTimeFormatter.ofPattern("d MMM uuuu")));
            tap("Close");
            for (int offset : new int[]{-13, -4, 0, 1}) {
                JSONArray logs = new JSONArray().put(new JSONObject().put("value", offset == -4 ? 0 : 30));
                if (offset == 0) logs.put(new JSONObject().put("value", 10));
                expect(journal.save(Period.DAY, today.plusDays(offset), new JSONObject().put("Exercise", logs)), "seed exercise day");
            }
            expect(journal.save(Period.DAY, today.minusDays(1), new JSONObject().put("body", "Synthetic writing")), "writing-only day");
            Map<String, ?> before = new HashMap<>(store.getAll());
            tap("Insights");
            awaitControl("4 daily entries");
            ui(() -> expect(enabled("3 of 14 days logged") && enabled("—"), "full range excludes future and marks gaps"));
            tap("Last 7 days only");
            ui(() -> expect(enabled("3 daily entries") && enabled("2 of 7 days logged")
                && enabled("Daily average  ·  20 min") && enabled("0 min") && enabled("40 min"),
                "count zero, combine daily minutes and exclude missing days"));
            tap("Close");
            expect(before.equals(store.getAll()), "opening insights never edits the journal");
            int[] ratings = {3,4,9,6,7,8};
            int[] moods = {1,2,5,3,4,4};
            for (int i = 0; i < 6; i++) {
                JSONArray minutes = new JSONArray().put(new JSONObject().put("value", i < 3 ? 0 : 20));
                if (i >= 3) minutes.put(new JSONObject().put("value", 10));
                JSONArray mood = new JSONArray().put(new JSONObject().put("value", moods[i]));
                if (i == 3) mood.put(new JSONObject().put("value", 4));
                JSONObject day = new JSONObject()
                    .put("Exercise", minutes).put("Mood", mood)
                    .put("Sleep", new JSONArray().put(new JSONObject().put("value", i < 3 ? 6 : 8)))
                    .put("Energy", new JSONArray().put(new JSONObject().put("value", ratings[i])));
                expect(journal.save(Period.DAY, today.plusDays(i-10), day), "seed paired day");
            }
            expect(journal.save(Period.DAY, today.minusDays(3), new JSONObject().put("Sleep",
                new JSONArray().put(new JSONObject().put("value", 7)))), "sleep alone");
            expect(journal.save(Period.DAY, today.minusDays(2), new JSONObject()
                .put("Mood", new JSONArray().put(new JSONObject().put("value", 5))).put("Energy",
                new JSONArray().put(new JSONObject().put("value", 1)))), "energy alone");
            before = new HashMap<>(store.getAll());
            tap("Insights");
            awaitControl("Compare sleep & energy");
            tap("Compare sleep & energy");
            ui(() -> expect(enabled("6 days with both logs") && enabled("1 sleep only  ·  1 energy only")
                && enabled("Higher median energy on longer sleep days") && enabled("An exception")
                && enabled("4 / 10") && enabled("7 / 10"), "paired medians and contrary days"));
            tap("Close");
            tap("Compare exercise & mood");
            String exceptionDay = today.minusDays(8).format(DateTimeFormatter.ofPattern("d MMM uuuu"));
            ui(() -> expect(enabled("6 days with both logs") && enabled("3 exercise only  ·  1 mood only")
                && enabled("Higher median mood on days with more exercise") && enabled("An exception")
                && enabled("2 / 5") && enabled("4 / 5") && enabled(exceptionDay + "  ·  0 min  ·  5 / 5"),
                "recorded zero counts, missing exercise excluded, dated exception shown"));
            tap("Close");
            tap("Last 7 days only");
            tap("Compare exercise & mood");
            ui(() -> expect(enabled("2 days with both logs") && enabled("Too little to compare yet")
                && !enabled("An exception"), "no pattern from sparse exercise logs"));
            tap("Close");
            tap("Compare sleep & energy");
            ui(() -> expect(enabled("2 days with both logs") && enabled("Too little to compare yet")
                && !enabled("An exception"), "sparse recent data gives no directional claim"));
            tap("Close");
            tap("Close");
            expect(before.equals(store.getAll()), "sleep comparison is read-only");
            OfflineInsights sample = new OfflineInsights(journal, today, Arrays.asList("Sleep", "Energy"));
            OfflineInsights.ComparisonType sleep = OfflineInsights.ComparisonType.SLEEP;
            OfflineInsights.Comparison split = new OfflineInsights.Comparison(sample, today.minusDays(13), sleep);
            expect(split.shortExample.day.equals(today.minusDays(8)) && split.longExample.day.equals(today.minusDays(7)),
                "highlight the actual reversed pair");
            sample.series.get("Energy").replaceAll((date, value) -> 5.0);
            expect(new OfflineInsights.Comparison(sample, today.minusDays(13), sleep).direction == 0, "flat energy");
            sample.series.get("Sleep").replaceAll((date, value) -> 7.0);
            expect(!new OfflineInsights.Comparison(sample, today.minusDays(13), sleep).enough, "equal durations stay together");
            OfflineInsights activity = new OfflineInsights(journal, today, Arrays.asList("Exercise", "Mood"));
            OfflineInsights.ComparisonType exercise = OfflineInsights.ComparisonType.EXERCISE;
            OfflineInsights.Comparison result = new OfflineInsights.Comparison(activity, today.minusDays(13), exercise);
            expect(result.longExample.duration == 30 && result.longExample.rating == 3.5
                && result.shortExample.duration == 0 && result.shortExample.rating == 5, "sum minutes and average daily mood");
            activity.series.get("Exercise").replaceAll((date, value) -> Math.min(value, 10));
            expect(new OfflineInsights.Comparison(activity, today.minusDays(13), exercise).direction == 0, "small exercise gap");
        } finally {
            ui(() -> app.finish());
            SharedPreferences.Editor edit = store.edit();
            for (int offset : new int[]{-13,-10,-9,-8,-7,-6,-5,-4,-3,-2,-1,0,1}) edit.remove(Period.DAY.key(today.plusDays(offset)));
            edit.commit();
        }
    }

    private void checkChartCoverage(Context c) throws Exception {
        Map<String, ?> original = new HashMap<>(data.notes.getAll());
        SharedPreferences store = c.getSharedPreferences("qa-chart-coverage", Context.MODE_PRIVATE);
        LocalDate jan = LocalDate.of(2027, 1, 1);
        launch();
        try {
            JournalData journal = useTestJournal(c, store);
            for (int offset : new int[]{-1, 0, 2}) {
                int minutes = offset < 0 ? 90 : offset == 0 ? 0 : 30;
                JSONObject entry = new JSONObject().put("Exercise", new JSONArray().put(new JSONObject().put("value", minutes)));
                expect(journal.save(Period.DAY, jan.plusDays(offset), entry), "prepare boundary day");
            }
            Map<String, ?> before = new HashMap<>(store.getAll());
            tap("Menu"); tap("Calendar");
            long months = java.time.temporal.ChronoUnit.MONTHS.between(LocalDate.now().withDayOfMonth(1), jan);
            for (long i = 0; i < Math.abs(months); i++) tap(months < 0 ? "Previous month" : "Next month");
            tap(calendarLabel(jan, true));
            tap("Menu"); tap("Weekly");
            ui(() -> {
                expect(named("90 min") != null && named("30 min") != null, "weekly chart spans New Year");
                View zero = named("0 min");
                expect(zero != null, "zero exercise has a visible value");
                ViewGroup row = (ViewGroup) zero.getParent();
                ViewGroup chart = (ViewGroup) row.getParent();
                ViewGroup gap = (ViewGroup) chart.getChildAt(chart.indexOfChild(row) + 1);
                expect(row.getChildAt(1).getVisibility() == View.VISIBLE && gap.getChildAt(1).getVisibility() == View.INVISIBLE
                    && "No log".contentEquals(gap.getChildAt(2).getContentDescription()), "gap is distinct from zero");
            });
            tap("Menu"); tap("Monthly");
            ui(() -> {
                View average = named("15 min");
                expect(average != null && named("90 min") == null, "January average excludes December and missing days");
                View row = (View) average.getParent();
                ViewGroup chart = (ViewGroup) row.getParent();
                TextView label = (TextView) chart.getChildAt(chart.indexOfChild(row) + 1);
                expect("2 of 3 days logged".contentEquals(label.getText()), "January starts with a partial week");
                expect(find(chart, v -> v instanceof TextView && "0 of 7 days logged".contentEquals(((TextView) v).getText())) != null,
                    "empty full week has zero coverage");
            });
            expect(before.equals(store.getAll()), "opening reviews leaves fixture untouched");
        } finally { ui(() -> app.finish()); }
        expect(original.equals(data.notes.getAll()), "chart checks preserve original sandbox journal");
    }

    private void checkDailyWriting(Context c, boolean verify) throws Exception {
        LocalDate day = LocalDate.now();
        String key = Period.DAY.key(day), next = Period.DAY.key(day.plusDays(1));
        String body = "What’s on my mind?", question = "How did the day go?";
        Map<String, ?> original = new HashMap<>(data.notes.getAll());
        SharedPreferences store = c.getSharedPreferences("qa-writing-modes", Context.MODE_PRIVATE);
        if (!verify) {
            expect(store.edit().remove(key).remove("draft/" + key).remove(next).remove("draft/" + next).commit(),
                "prepare two blank fixture days");
        }
        launch();
        try {
            JournalData journal = useTestJournal(c, store);
            checkHeader();
            ui(() -> {
                View goals = named("🎯 Goals and intentions");
                View quickLog = named("🌿 Quick log");
                View reflection = named("Daily reflection");
                expect(goals != null && quickLog != null && reflection != null, "all daily sections present");
                ViewGroup sections = (ViewGroup) goals.getParent().getParent();
                int goalsIndex = sections.indexOfChild((View) goals.getParent());
                int trackersIndex = sections.indexOfChild((View) quickLog.getParent());
                int reflectionIndex = sections.indexOfChild((View) reflection.getParent());
                expect(goalsIndex >= 0 && goalsIndex < trackersIndex && trackersIndex < reflectionIndex,
                    "daily order is goals and intentions, trackers, reflection");
                ScrollView page = (ScrollView) lookup(v -> v instanceof ScrollView);
                int[] position = new int[2], top = new int[2];
                quickLog.getLocationOnScreen(position);
                page.getLocationOnScreen(top);
                page.scrollBy(0, position[1] - top[1] - page.getPaddingTop());
                View meal = named(verify ? "Log Meal, 1 logged" : "Log Meal");
                View mood = named(verify ? "Log Mood, 4 / 5" : "Log Mood");
                android.graphics.Rect first = new android.graphics.Rect(), second = new android.graphics.Rect();
                expect(meal != null && mood != null && meal.getGlobalVisibleRect(first) && mood.getGlobalVisibleRect(second)
                    && first.height() == meal.getHeight() && second.height() == mood.getHeight(), "meal and mood visible at start of Quick log");
                android.content.res.Configuration config = app.getResources().getConfiguration();
                boolean stacked = config.fontScale >= 1.5f || config.screenWidthDp < 320;
                expect(stacked ? first.bottom <= second.top : first.top == second.top && first.right <= second.left,
                    "meal and mood lead the quick log");
                View writing = named("Free writing");
                writing.getLocationOnScreen(position);
                page.scrollBy(0, position[1] - top[1] - page.getHeight() / 3);
            });
            ui(() -> {
                RadioButton free = (RadioButton) named("Free writing"), prompts = (RadioButton) named("Prompts");
                expect(free.isChecked() && !prompts.isChecked(), "default free writing");
                android.graphics.Rect left = new android.graphics.Rect(), right = new android.graphics.Rect();
                expect(free.getGlobalVisibleRect(left) && prompts.getGlobalVisibleRect(right)
                    && left.height() == free.getHeight() && right.height() == prompts.getHeight()
                    && left.top == right.top, "both writing choices visible after scrolling " + left + " " + right);
                expect(Math.abs(free.getWidth() - prompts.getWidth()) <= 1, "equal writing choice widths");
            });
            if (!verify) {
                tap("Prompts");
                ui(() -> expect(named("Optional reminders. Answer any that help.") != null, "optional questions"));
                tap("Free writing");
                expect(!store.contains(key) && !store.contains("draft/" + key), "switching creates no entry or draft");
                type(body, "Synthetic walk");
                tap("Next"); tap("Previous");
                expect(journal.read(Period.DAY, day).length() == 1, "writing alone saves without prompts");
                tap("Prompts");
                type(question, "Synthetic answer");
                tap("Free writing");
                tap("Today");
                tap("Log Mood"); type("Amount (/ 5)", "4"); tap("Save");
                tap("Log Meal"); type("What did you have?", "Synthetic breakfast"); tap("Save");
                type("What is my intention today?", "Synthetic intention");
                tap("Add daily goal"); type("Daily goal", "Synthetic goal"); tap("Save");
            }
            JSONObject logged = journal.read(Period.DAY, day);
            expect(value(logged, "Food", "Meal") == 1 && value(logged, "Food", "Snack") == 0,
                "one breakfast without a snack");
            expect(value(logged, "Mood", "") == 4, "waking mood saved separately");
            ui(() -> expect("Synthetic intention".contentEquals(edit("What is my intention today?").getText())
                && named("Synthetic goal") != null, "intention and goal preserved"));
            ui(() -> expect("Synthetic walk".contentEquals(edit(body).getText()), "free writing preserved"));
            tap("Prompts");
            ui(() -> expect("Synthetic answer".contentEquals(edit(question).getText()), "answer preserved"));
            tap("Next");
            if (!verify) {
                tap("Prompts");
                type(question, "Just a prompt");
                tap("Previous"); tap("Next");
            }
            ui(() -> expect(((RadioButton) named("Prompts")).isChecked()
                && "Just a prompt".contentEquals(edit(question).getText()), "prompt-only day reopens on its answer"));
            expect(!journal.read(Period.DAY, day.plusDays(1)).has("body"), "no free writing required");
            expect(!store.contains("draft/" + key) && !store.contains("draft/" + next), "both entries saved");
        } finally { ui(() -> app.finish()); }
        expect(original.equals(data.notes.getAll()), "existing sandbox journal unchanged");
    }

    private void checkSaveRetry(Context c, boolean verify) throws Exception {
        final String text = "Synthetic retry writing";
        final String warning = "Save failed. Keep this page open and tap here to retry.";
        final String field = "What’s on my mind?";
        LocalDate day = LocalDate.now();
        String key = Period.DAY.key(day);
        Map<String, ?> original = new HashMap<>(data.notes.getAll());
        SharedPreferences store = c.getSharedPreferences("qa-save-retry", Context.MODE_PRIVATE);
        String previous = new JSONObject().put("body", "Synthetic earlier writing").toString();
        if (!verify) {
            expect(store.edit().putString(key, previous).remove("draft/" + key).commit(), "seed isolated retry entry");
        } else {
            expect(!store.contains("draft/" + key), "retry left no draft on disk");
            expect(text.equals(new JSONObject(store.getString(key, "{}")).optString("body")), "retry persisted after restart");
        }
        boolean[] failed = {false};
        SharedPreferences notes = verify ? store : failFirstSave(store, "draft/" + key, failed);
        launch();
        try {
            JournalData isolated = useTestJournal(c, notes);
            if (!verify) {
                ui(() -> expect("Synthetic earlier writing".contentEquals(edit(field).getText()), "original opened"));
                type(field, text);
                expect(failed[0] && isolated.hasDraft(Period.DAY, day), "failed save retained draft");
                expect(previous.equals(store.getString(key, null)), "failed save preserved original");
                ui(() -> {
                    View retry = named(warning);
                    expect(retry != null && retry.isShown() && retry.isClickable()
                        && retry.getGlobalVisibleRect(new android.graphics.Rect()), "visible retry warning");
                    expect(text.contentEquals(edit(field).getText()), "unsaved text still visible");
                });
                tap(warning);
            }
            ui(() -> expect(named("Saved on this phone") != null && named(warning) == null
                && text.contentEquals(edit(field).getText()), "saved status and latest writing"));
            expect(!isolated.hasDraft(Period.DAY, day) && text.equals(isolated.read(Period.DAY, day).getString("body")),
                "retry saved latest text once");
        } finally { ui(() -> app.finish()); }
        expect(original.equals(data.notes.getAll()), "existing synthetic journal unchanged");
    }

    private void checkCalendarCell(LocalDate day, boolean saved) {
        ui(() -> {
            View cell = named(calendarLabel(day, saved));
            String text = day.getDayOfMonth() + (saved ? "\n•" : "");
            expect(cell instanceof Button && text.contentEquals(((Button) cell).getText()),
                saved ? "saved neighbour has a dot" : "empty day has no dot");
        });
    }

    // Two instrumentation launches exercise a process restart without reseeding the journal.
    private void checkCalendarRestart(Context c, boolean verify) throws Exception {
        String writing = "QA reflection outside recent range";
        LocalDate saved = data.dates(Period.DAY).stream()
            .filter(day -> writing.equals(data.read(Period.DAY, day).optString("body")))
            .findFirst().orElseThrow(() -> new AssertionError("expected completed QA journal"));
        LocalDate empty = saved.plusDays(saved.getDayOfMonth() == saved.lengthOfMonth() ? -1 : 1);
        expect(!data.notes.contains(Period.DAY.key(empty)) && !data.hasDraft(Period.DAY, empty),
            "no entry or draft for the empty day at launch");
        String note = data.notes.getString(Period.DAY.key(saved), null);
        expect(note != null && !data.hasDraft(Period.DAY, saved), "saved neighbour is intact");
        String digest = Base64.getEncoder().encodeToString(java.security.MessageDigest.getInstance("SHA-256")
            .digest(note.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        SharedPreferences baseline = c.getSharedPreferences("qa-calendar", Context.MODE_PRIVATE);
        if (verify) {
            expect(digest.equals(baseline.getString("digest", null)), "identical saved neighbour after restart");
            expect(baseline.getInt("pid", -1) != android.os.Process.myPid(), "fresh app process");
        } else {
            expect(baseline.edit().remove("digest").remove("pid").commit(), "reset test marker");
        }
        Map<String, ?> before = new HashMap<>(data.notes.getAll());
        launch();
        tap("Menu"); tap("Calendar");
        long months = java.time.temporal.ChronoUnit.MONTHS.between(LocalDate.now().withDayOfMonth(1), saved.withDayOfMonth(1));
        for (long i = 0; i < Math.abs(months); i++) tap(months < 0 ? "Previous month" : "Next month");
        checkCalendarCell(saved, true);
        checkCalendarCell(empty, false);
        tap(calendarLabel(empty, false));
        ui(() -> expect(named("Empty entry") != null && edit("What’s on my mind?").length() == 0,
            "empty daily page opens without writing"));
        tap("Menu"); tap("Calendar");
        checkCalendarCell(empty, false);
        tap(calendarLabel(saved, true));
        ui(() -> expect(writing.contentEquals(edit("What’s on my mind?").getText()), "neighbour reopens unchanged"));
        ui(() -> app.finish());
        expect(before.equals(data.notes.getAll()), "browsing preserved every journal entry and draft");
        if (verify) {
            expect(baseline.edit().remove("digest").remove("pid").commit(), "remove test marker");
        } else {
            expect(baseline.edit().putString("digest", digest).putInt("pid", android.os.Process.myPid()).commit(),
                "record successful browse for restart check");
        }
    }

    private void checkManageUsage() {
        ActivityMonitor monitor = new ActivityMonitor() {
            @Override public ActivityResult onStartActivity(Intent intent) {
                expect(Intent.ACTION_VIEW.equals(intent.getAction())
                    && "https://chatgpt.com/settings/usage".equals(intent.getDataString())
                    && intent.getExtras() == null && intent.getClipData() == null, "only the fixed usage URL leaves the app");
                return new ActivityResult(Activity.RESULT_CANCELED, null);
            }
        };
        addMonitor(monitor);
        try {
            tap("Manage usage");
            expect(monitor.getHits() == 1, "usage link intercepted without opening a browser");
        } finally { removeMonitor(monitor); }
    }

    private void checkEvidence(String request, boolean finalReport) {
        String instructions = request.substring(0, request.indexOf("\n\n"));
        expect(instructions.contains("stated goals") && instructions.contains("conflicting evidence")
            && instructions.contains("Missing logs are unknown") && instructions.contains("both measures recorded"),
            "retain conflicting records and compare observed days only");
        expect(instructions.contains("Never invent dates or numbers") && instructions.contains("diagnoses")
            && instructions.contains("claims of cause"), "require evidence without medical or causal claims");
        expect(instructions.contains("Avoid automatic agreement") == finalReport
            && instructions.contains("one open question") == finalReport, "only the final response asks a question");
    }

    // Run after updating the offline sandbox over the completed suite.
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
            tap("Insights"); tap("AI summaries");
            awaitControl("Send entire journal");
            checkManageUsage();
            expect(plan.sends == 0, "opening shortcut never sends");
            tap("Send entire journal");
            awaitControl("Saved summary");
            expect(plan.sends == 1 && "synthetic-1".equals(plan.model), "explicit send generates exactly one short request");
            checkEvidence(plan.prompt, true);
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
            tap("Insights"); tap("AI summaries");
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
            tap("Insights"); tap("AI summaries");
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
            checkManageUsage();
            expect(archiveBefore.equals(ai.getString("summaries","")) && plan.sends == 3, "failed part leaves archive unchanged");
            tap("Send entire journal");
            awaitControl("Saved summary");
            expect(plan.sends == 6 && plan.sentParts.subList(3,5).equals(longPreview.requests.parts),
                "explicit retry submits both previewed parts exactly");
            for (String part : longPreview.requests.parts) {
                checkEvidence(part, false);
                expect(!part.contains("Review my Enchiridion journal."), "no report instructions embedded in records");
            }
            checkEvidence(plan.prompt, true);
            expect(plan.prompt.indexOf(TestPlan.REPLY) >= 0 && plan.prompt.lastIndexOf(TestPlan.REPLY) > plan.prompt.indexOf(TestPlan.REPLY),
                "synthesis includes both section replies");
            expect(new JSONArray(ai.getString("summaries", "[]")).length() == 2, "one final record added");
            String saved = ai.getString("summaries", "");
            String restricted = JournalChatGpt.explain("plan_restricted");
            expect(restricted.contains("restricted") && !restricted.contains("try again"), "access refusal has its own guidance");
            expect(ChatGptPlanClient.httpFailure(ChatGptPlanProtocol.RESOURCE + "/responses", 429).code.equals("usage_unavailable")
                && ChatGptPlanClient.httpFailure(ChatGptPlanProtocol.RESOURCE + "/models", 401).code.equals("sign_in_required"),
                "limits and expired sign-in stay distinct");
            tap("Close"); tap("Close");
            plan.restrictModels = true;
            tap("Insights"); tap("AI summaries");
            awaitControl(restricted);
            ui(() -> expect(!enabled("Load ChatGPT models") && !enabled("Send entire journal")
                && enabled("View latest summary"), "model refusal prevents retry and keeps saved replies available"));
            expect(plan.sends == 6, "restricted model lookup sends no entries");
            tap("Close");
            plan.restrictModels = false;
            plan.restrictAt = 8;
            tap("Insights"); tap("AI summaries");
            awaitControl("Send entire journal");
            tap("Send entire journal");
            awaitControl(restricted);
            ui(() -> expect(!enabled("Send entire journal") && !enabled("ChatGPT model") && enabled("Close"),
                "restricted second part stops resending from this preview"));
            tap("View latest summary");
            awaitControl("Saved summary");
            expect(plan.sends == 8 && saved.equals(ai.getString("summaries", "")), "no synthesis or partial reply after refusal");
            expect(store.connected(id) && id.equals(store.activeId()), "access restriction keeps account connected");
            String longEntry = new String(new char[43999]).replace('\0','a') + "🌿" + new String(new char[410000]).replace('\0','z');
            JournalRequests large = new JournalRequests(longEntry);
            expect(large.parts.size() == 11 && large.count == 14, "bounded multi-stage requests");
            StringBuilder recovered = new StringBuilder();
            for (String part : large.parts) {
                expect(part.length() <= 48000 && !Character.isHighSurrogate(part.charAt(part.length()-1)), "safe text boundary");
                recovered.append(part.substring(part.indexOf("\n\n")+2));
            }
            expect(longEntry.contentEquals(recovered), "preserve all long journal text");
            String result = large.run((part, number) -> {
                checkEvidence(part, number == large.count);
                return "part-"+number;
            });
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
            if ("verify-unreadable".equals(phase)) {
                if (!sandbox) throw new AssertionError("unreadable test requires offline sandbox");
                checkUnreadable(c);
                result.putString("checks", "Passed "+steps+" unreadable entry checks and UI actions");
                finish(Activity.RESULT_OK, result);
                return;
            }
            if ("verify-insights".equals(phase)) {
                if (!sandbox) throw new AssertionError("offline insights requires sandbox");
                checkOfflineInsights(c);
                result.putString("checks", "Passed "+steps+" offline insights checks and UI actions");
                finish(Activity.RESULT_OK, result);
                return;
            }
            if ("verify-charts".equals(phase)) {
                if (!sandbox) throw new AssertionError("chart test requires offline sandbox");
                checkChartCoverage(c);
                result.putString("checks", "Passed "+steps+" chart checks and UI actions");
                finish(Activity.RESULT_OK, result);
                return;
            }
            if ("prepare-writing".equals(phase) || "verify-writing".equals(phase)) {
                if (!sandbox) throw new AssertionError("writing test requires offline sandbox");
                checkDailyWriting(c, "verify-writing".equals(phase));
                result.putString("checks", "Passed "+steps+" "+phase+" checks and UI actions");
                finish(Activity.RESULT_OK, result);
                return;
            }
            if ("prepare-retry".equals(phase) || "verify-retry".equals(phase)) {
                if (!sandbox) throw new AssertionError("retry test requires offline sandbox");
                checkSaveRetry(c, "verify-retry".equals(phase));
                result.putString("checks", "Passed "+steps+" "+phase+" checks and UI actions");
                finish(Activity.RESULT_OK, result);
                return;
            }
            if ("prepare-calendar".equals(phase) || "verify-calendar".equals(phase)) {
                if (!sandbox) throw new AssertionError("calendar check requires offline sandbox");
                checkCalendarRestart(c, "verify-calendar".equals(phase));
                result.putString("checks", "Passed "+steps+" "+phase+" checks and UI actions");
                finish(Activity.RESULT_OK, result);
                return;
            }
            if ("verify-recovery".equals(phase)) {
                if (!sandbox) throw new AssertionError("recovery requires offline sandbox");
                checkUpdate(c);
                checkRecovery(c, false);
                checkRecovery(c, true);
                checkUpdate(c);
                result.putString("checks", "Passed "+steps+" recovery checks and UI actions");
                finish(Activity.RESULT_OK, result);
                return;
            }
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
