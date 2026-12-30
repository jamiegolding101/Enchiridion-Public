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
import java.time.LocalDateTime;
import au.equinoxsolstice.enchiridion.dev.JournalReminders.Once;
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
    private static final String REMINDER_QA = "au.equinoxsolstice.enchiridion.reminder.journalqa";
    private static final String RECOVERY_QA="au.equinoxsolstice.enchiridion.restore.journalqa";
    private static final String START_QA="au.equinoxsolstice.enchiridion.start.journalqa";
    private static final String PILOT_QA="au.equinoxsolstice.enchiridion.offlinepilot.journalqa";
    private static final String PLAY_QA = "au.equinoxsolstice.enchiridion.play.journalqa";
    private static final String PERSONAL_QA = "au.equinoxsolstice.enchiridion.personal.journalqa";
    private boolean offlineSandbox() {
        String name=getTargetContext().getPackageName();
        return name.equals(PLAY_QA) || name.equals(PILOT_QA) || name.equals(START_QA) || name.equals(RECOVERY_QA) || name.equals("au.equinoxsolstice.enchiridion.journalqa");
    }
    private JournalActivity app;
    private JournalData data;
    private int steps;
    private boolean verifyUpdate;
    private boolean verifySharing;
    private boolean verifyHistory;
    private String phase;
    private String expectedDriveHash;
    private String expectedDriveName;
    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        phase = args == null ? null : args.getString("phase");
        expectedDriveHash = args == null ? null : args.getString("expectedDriveHash");
        expectedDriveName = args == null ? null : args.getString("expectedDriveName");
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
    private void awaitBackupView(String label) {
        awaitBackupView(label,8000);
    }
    private void awaitBackupWork(String label) {
        // An older physical device may spend over a minute on password derivation.
        awaitBackupView(label,180000);
    }
    private void awaitBackupView(String label,long timeoutMs) {
        boolean[] shown={false};
        long until=SystemClock.elapsedRealtime()+timeoutMs;
        while(!shown[0] && SystemClock.elapsedRealtime()<until) {
            ui(()->shown[0]=named(label)!=null);
            if (!shown[0]) SystemClock.sleep(timeoutMs>8000 ? 300 : 80);
        }
        expect(shown[0],"expected backup screen: "+label);
    }
    private void backupStores(BackupActivity activity,SharedPreferences... stores) {
        if (!offlineSandbox() || stores.length!=3) throw new AssertionError("offline backup stores");
        ui(()->{
            try {
                int i=0;
                for (String name:new String[]{"journal","settings","summaries"}) {
                    java.lang.reflect.Field f=BackupActivity.class.getDeclaredField(name);
                    f.setAccessible(true);
                    f.set(activity,stores[i++]);
                }
            } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
        });
    }
    // Draw only the sandbox view hierarchy with synthetic data, not the device screen.
    private void renderFixture(String frame) {
        renderFixture(frame, null);
    }
    private void renderFixture(String frame, String control) {
        boolean daily = ("daily-layout".equals(phase) || "review-flow".equals(phase)) && control == null;
        boolean insights = ("appointment".equals(phase) || "ask-journal".equals(phase) || "discoveries".equals(phase) || "milestones".equals(phase) || "search-filters".equals(phase) || "journal-search".equals(phase) || "insight-windows".equals(phase) || "calendar-periods".equals(phase)) && control != null;
        // The Personal test app can also render these two fictional report
        // screens. Keep every other fixture within its original sandbox.
        boolean privateReport = PERSONAL_QA.equals(getTargetContext().getPackageName())
            && "appointment".equals(phase) && ("visit".equals(frame) || "report".equals(frame))
            && getTargetContext().checkSelfPermission("android.permission.INTERNET")
                == android.content.pm.PackageManager.PERMISSION_DENIED;
        if ((!daily && !insights) || !(offlineSandbox() || privateReport)) throw new AssertionError();
        waitForIdleSync();
        ui(()->{
            View canvasView=daily?app.findViewById(android.R.id.content):named(control).getRootView().findViewById(android.R.id.content);
            android.graphics.Bitmap image=android.graphics.Bitmap.createBitmap(canvasView.getWidth(),canvasView.getHeight(),android.graphics.Bitmap.Config.ARGB_8888);
            canvasView.draw(new android.graphics.Canvas(image));
            try (java.io.FileOutputStream file=new java.io.FileOutputStream(new java.io.File(app.getCacheDir(),"fixture-"+frame+".png"))) {
                expect(image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,file),"fixture rendered");
            } catch (java.io.IOException ex) {throw new AssertionError(ex);}
            finally {image.recycle();}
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
    // Scale only the fictional journal activity. Other apps and phone settings stay untouched.
    @Override public Activity newActivity(ClassLoader loader, String name, Intent intent)
            throws InstantiationException, IllegalAccessException, ClassNotFoundException {
        if (("search-large".equals(phase) || "channel-large".equals(phase) || "large-journal".equals(phase) || "mixed-large".equals(phase) || "large-writing".equals(phase) || "logged-large".equals(phase) || "reminder-large".equals(phase) || "draft-large".equals(phase))
                && name.equals(JournalActivity.class.getName())) {
            return new JournalActivity() {
                @Override protected void attachBaseContext(Context base) {
                    android.content.res.Configuration scale = new android.content.res.Configuration();
                    scale.fontScale = 2.0f;
                    super.attachBaseContext(base.createConfigurationContext(scale));
                }
            };
        }
        return super.newActivity(loader, name, intent);
    }

    // Use a disposable package. Android remembers a channel's importance,
    // so creating a blocked channel in a regular test journal would persist.
    private void checkReminderChannel(Context context) {
        expect(REMINDER_QA.equals(context.getPackageName()), "dedicated reminder test package");
        expect(context.checkSelfPermission("android.permission.INTERNET") != 0, "offline only");
        android.app.NotificationManager manager = context.getSystemService(android.app.NotificationManager.class);
        boolean appOff = "channel-denied".equals(phase);
        boolean categoryOff = "channel-blocked".equals(phase) || "channel-large".equals(phase);
        expect(manager.areNotificationsEnabled() == !appOff, "expected Android app permission");
        expect(manager.getActiveNotifications().length == 0, "no existing notifications");

        if (categoryOff) {
            manager.createNotificationChannel(new android.app.NotificationChannel(
                "journal_reminders", "Journal reminders", android.app.NotificationManager.IMPORTANCE_NONE));
            android.app.NotificationChannel channel = manager.getNotificationChannel("journal_reminders");
            expect(channel != null && channel.getImportance() == android.app.NotificationManager.IMPORTANCE_NONE,
                "only the Android reminder channel is blocked");
            expect(manager.areNotificationsEnabled(), "other channels still allowed");
        } else {
            expect(manager.getNotificationChannel("journal_reminders") == null, "start with a fresh package");
        }
        JournalReminders.Delivery expected = JournalReminders.Delivery.AVAILABLE;
        if (appOff) expected = JournalReminders.Delivery.APP_OFF;
        if (categoryOff) expected = JournalReminders.Delivery.REMINDERS_OFF;
        expect(JournalReminders.delivery(context) == expected, "delivery matches the Android state");
        checkReminderOptions(context);
        expect(manager.getActiveNotifications().length == 0, "preview never posts a notification");
    }

    // Preview both one-time alerts without requesting permission or scheduling anything.
    private void checkReminderOptions(Context context) {
        expect("au.equinoxsolstice.enchiridion.personal.journalqa".equals(context.getPackageName())
            || REMINDER_QA.equals(context.getPackageName()), "offline reminder tests only");
        expect(context.checkSelfPermission("android.permission.INTERNET") != 0, "no network");
        data = new JournalData(context);
        SharedPreferences settings = data.settings;
        boolean hadTour = settings.contains("tourSeen");
        boolean seen = settings.getBoolean("tourSeen", false);
        Map<String, ?> notes = new HashMap<>(data.notes.getAll());
        Map<String, ?> consent = new HashMap<>(context.getSharedPreferences("ai-summaries", 0).getAll());
        for (Once item : Once.values()) {
            expect(!settings.contains(item.key()) && item.alarm(context, null) == null, "no pre-existing alert");
        }
        try {
            expect(settings.edit().putBoolean("tourSeen", true).commit(), "skip tour");
            launch();
            awaitControl("Today");
            openReminderOptions();
            for (Once item : Once.values()) tap(item.label);
            ui(() -> {
                if ("reminder-large".equals(phase) || "channel-large".equals(phase))
                    expect(app.getResources().getConfiguration().fontScale == 2f, "double reminder text");
                for (Once item : Once.values()) {
                    String prefix = item.label + "\n";
                    TextView button = (TextView) lookup(v -> v instanceof Button
                        && ((Button)v).getText().toString().startsWith(prefix));
                    expect(button != null && button.isShown() && button.isClickable(), "named time control");
                    expect(button.getText().length() > prefix.length(), "date and time present");
                    int available = button.getHeight() - button.getCompoundPaddingTop() - button.getCompoundPaddingBottom();
                    expect(button.getLayout().getHeight() <= available, "time control fits");
                    for (int line = 0; line < button.getLineCount(); line++)
                        expect(button.getLayout().getEllipsisCount(line) == 0, "complete time label");
                }
                checkReminderDelivery(context);
            });
            tap(Once.CHANGE.label);
            ui(() -> {
                boolean on = JournalReminders.delivery(context) == JournalReminders.Delivery.AVAILABLE;
                String single = (on ? "Next reminder · " : "Scheduled · ") + Once.APPOINTMENT.label + "\n";
                expect(lookup(v -> v instanceof TextView && ((TextView)v).getText().toString().startsWith(single))
                    != null, "update after removing the first reminder");
            });
            tap("Cancel");
            openReminderOptions();
            for (Once item : Once.values()) {
                ui(() -> expect(!checked(item.label), "cancel discards selection"));
                expect(!settings.contains(item.key()) && item.alarm(context, null) == null,
                    "cancel leaves no scheduled alert");
            }
            tap("Cancel");
            expect(notes.equals(data.notes.getAll()), "no journal edits");
            expect(consent.equals(context.getSharedPreferences("ai-summaries", 0).getAll()), "no AI consent change");
        } finally {
            if (app != null) ui(() -> app.finish());
            SharedPreferences.Editor edit = settings.edit();
            if (hadTour) edit.putBoolean("tourSeen", seen);
            else edit.remove("tourSeen");
            expect(edit.commit(), "restore tour preference");
        }
    }

    private void openReminderOptions() {
        tap("Menu");
        tap("Journal reminders");
        awaitControl("Save reminders");
    }

    private void checkReminderDelivery(Context context) {
        JournalReminders.Delivery delivery = JournalReminders.delivery(context);
        boolean available = delivery == JournalReminders.Delivery.AVAILABLE;
        String prefix = available ? "Next reminders · " : "Scheduled · ";
        String both = prefix + "Change check-in, Appointment preparation";
        TextView summary = (TextView) lookup(v -> v instanceof TextView
            && ((TextView)v).getText().toString().startsWith(both));
        expect(summary != null && summary.isShown(), "both reminders at the same time");
        expect(summary.getText().toString().contains("Delivery is off") == !available, "delivery at a glance");
        expect(summary.getLayout().getHeight() <= summary.getHeight() - summary.getCompoundPaddingTop()
            - summary.getCompoundPaddingBottom(), "summary fits at this text size");
        expect((named("Open Android notification settings") != null) == !available, "settings shortcut when blocked");
        if (available) return;
        boolean category = delivery == JournalReminders.Delivery.REMINDERS_OFF;
        expect(named(category ? "Android has turned off the Journal reminders category."
            : "Android notifications are off for this app.") != null, "explain notification block");
        Intent target = JournalReminders.notificationSettings(context);
        expect(context.getPackageName().equals(target.getStringExtra(android.provider.Settings.EXTRA_APP_PACKAGE)),
            "settings for this app only");
        expect((category ? android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS
            : android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).equals(target.getAction()), "right settings page");
        if (category) expect("journal_reminders".equals(target.getStringExtra(android.provider.Settings.EXTRA_CHANNEL_ID)),
            "journal reminders category");
    }

    private void checkLogShortcut() {
        tap("Jump to quick log");
        String action = "Jump to logged entries, 5";
        ui(() -> {
            TextView shortcut = (TextView)named(action);
            expect(shortcut != null && shortcut.getGlobalVisibleRect(new android.graphics.Rect()), "shortcut on screen");
            checkLogText(shortcut);
            checkLogText(named("🌿 Quick log"));
        });
        tap(action);
        ui(() -> {
            expect(named("Logged entries").getGlobalVisibleRect(new android.graphics.Rect()), "list heading in view");
            expect(named("Edit Meal · Oats and berries · 07:30").getGlobalVisibleRect(new android.graphics.Rect()),
                "first entry in view");
            expect(!edit("What’s on my mind?").isFocused(), "no writing focus");
        });
    }

    // An operator enables TalkBack only after the fictional day is in front.
    // The app never changes system accessibility settings or records speech.
    private void listenToLoggedEntries() {
        android.view.accessibility.AccessibilityManager manager =
            app.getSystemService(android.view.accessibility.AccessibilityManager.class);
        ui(() -> expect(app.hasWindowFocus(), "fictional day in front"));
        listeningStep("ready");
        try {
            for (int i = 0; i < 150 && !manager.isTouchExplorationEnabled(); i++) SystemClock.sleep(200);
            expect(manager.isTouchExplorationEnabled(), "touch exploration enabled");
            SystemClock.sleep(10000);
            expect(manager.getEnabledAccessibilityServiceList(
                android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_SPOKEN).stream()
                .anyMatch(service -> service.getId().startsWith("com.google.android.marvin.talkback/")),
                "TalkBack active");
            checkReaderJump("Jump to quick log", "🌿 Quick log");
            SystemClock.sleep(3000);
            spokenFocus("Jump to logged entries, 5");
            checkReaderJump("Jump to logged entries, 5", "Logged entries");
            listeningStep("list-heading");
            SystemClock.sleep(3500);
            String meal = "Edit Meal · Oats and berries · 07:30";
            spokenFocus(meal);
            SystemClock.sleep(2500);
            ui(() -> {
                View entry = named(meal);
                expect(entry.hasWindowFocus() && entry.isAccessibilityFocused(), "reader still on breakfast");
                expect(entry.performAccessibilityAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK,
                    null), "reader opens the chosen meal");
            });
            awaitControl("Remove");
            ui(() -> expect("Oats and berries".contentEquals(edit("What did you have?").getText()),
                "correct meal in editor"));
            SystemClock.sleep(2500);
        } finally {
            listeningStep("finished");
            for (int i = 0; i < 75 && manager.isTouchExplorationEnabled(); i++) SystemClock.sleep(200);
        }
    }

    // Only render the list built from this isolated, fictional day.
    private void checkLoggedEntries(Context context) throws Exception {
        expect("au.equinoxsolstice.enchiridion.personal.journalqa".equals(context.getPackageName()),
            "offline companion only");
        expect(context.checkSelfPermission("android.permission.INTERNET") != 0, "offline test");
        data = new JournalData(context);
        SharedPreferences logs = context.getSharedPreferences("qa-daily-list", Context.MODE_PRIVATE);
        boolean hadTour = data.settings.contains("tourSeen");
        boolean seen = data.settings.getBoolean("tourSeen", false);
        Map<String, ?> original = new HashMap<>(data.notes.getAll());
        LocalDate today = LocalDate.now();
        String second = "Vegetable soup with sourdough and a side salad";
        try {
            expect(data.settings.edit().putBoolean("tourSeen", true).commit(), "skip tour");
            expect(logs.edit().clear().commit(), "empty test day");
            launch();
            awaitControl("Today");
            useTestJournal(context, logs);
            ui(() -> expect(named("Logged entries") == null && lookup(v -> v.getContentDescription() != null
                && v.getContentDescription().toString().startsWith("Jump to logged entries")) == null,
                "no list or shortcut on an empty day"));

            JSONObject day = new JSONObject()
                .put("Food", new JSONArray()
                    .put(new JSONObject().put("kind", "Meal").put("value", "Oats and berries").put("time", "07:30"))
                    .put(new JSONObject().put("kind", "Meal").put("value", second).put("time", "12:45")))
                .put("Water", new JSONArray().put(new JSONObject().put("value", "500").put("unit", "mL").put("time", "13:00")))
                .put("Mood", new JSONArray().put(new JSONObject().put("value", "3").put("unit", "/ 5").put("time", "14:20")))
                .put("social", new JSONObject().put("yes", true).put("who", "Sam"));
            expect(logs.edit().putString(Period.DAY.key(today), day.toString()).commit(), "seed fictional day");
            tap("Today");
            awaitControl("Logged entries");
            if ("logged-spoken".equals(phase)) {
                listenToLoggedEntries();
                expect(day.toString().equals(logs.getString(Period.DAY.key(today), null)), "reader made no edits");
                return;
            }
            checkLogShortcut();
            ui(() -> {
                TextView title = (TextView)named("Logged entries");
                if ("logged-large".equals(phase))
                    expect(title.getResources().getConfiguration().fontScale == 2f, "double text");
                ViewGroup group = (ViewGroup)title.getParent().getParent();
                ViewGroup rows = (ViewGroup)group.getChildAt(1);
                expect(rows.getChildCount() == 5 && named("Logged entries, 5") == title, "five rows and count");
                for (int i = 0; i < rows.getChildCount(); i++) {
                    View entry = rows.getChildAt(i);
                    expect(entry.isClickable() && entry.isFocusable()
                        && Button.class.getName().contentEquals(entry.getAccessibilityClassName()), "one edit action");
                    expect(entry.getHeight() >= 48 * entry.getResources().getDisplayMetrics().density, "touch height");
                    checkLogText(entry);
                }
                expect(named("Edit Socialising · Yes · Sam") != null, "no time invented");
                expect(named("Edit Water · 500 mL · 13:00") != null, "stored unit kept");
                renderLogList(group);
            });

            tap("Edit Meal · " + second + " · 12:45");
            awaitControl("Remove");
            ui(() -> expect(second.contentEquals(edit("What did you have?").getText()), "edit the second meal"));
            type("What did you have?", "Soup");
            tap("Save");
            awaitControl("Edit Meal · Soup · 12:45");
            tap("Edit Meal · Soup · 12:45");
            tap("Remove");
            awaitControl("Remove this log?");
            tap("Cancel");
            awaitControl("Edit Meal · Soup · 12:45");
            tap("Edit Meal · Soup · 12:45");
            tap("Remove");
            tap("Remove");
            awaitControl("Logged entries, 4");
            awaitControl("Jump to logged entries, 4");
            ui(() -> expect(named("Edit Meal · Oats and berries · 07:30") != null
                && named("Edit Meal · Soup · 12:45") == null, "only the selected meal was removed"));
        } finally {
            if (app != null) ui(() -> app.finish());
            SharedPreferences.Editor settings = data.settings.edit();
            if (hadTour) settings.putBoolean("tourSeen", seen);
            else settings.remove("tourSeen");
            expect(settings.commit() && logs.edit().clear().commit(), "clean fixture");
            expect(original.equals(data.notes.getAll()), "original journal unchanged");
        }
    }

    private void checkLogText(View view) {
        if (view instanceof TextView) {
            TextView label = (TextView)view;
            expect(label.getLayout() != null && label.getLayout().getHeight() <=
                label.getHeight() - label.getCompoundPaddingTop() - label.getCompoundPaddingBottom(), "text fits");
            for (int i = 0; i < label.getLineCount(); i++)
                expect(label.getLayout().getEllipsisCount(i) == 0, "full label");
        } else if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup)view;
            for (int i = 0; i < group.getChildCount(); i++) checkLogText(group.getChildAt(i));
        }
    }

    private void renderLogList(View group) {
        float scale = Math.min(1f, 520f / group.getWidth());
        android.graphics.Bitmap sample = android.graphics.Bitmap.createBitmap(
            Math.round(group.getWidth() * scale), Math.round(group.getHeight() * scale),
            android.graphics.Bitmap.Config.ARGB_8888);
        try (java.io.FileOutputStream output = new java.io.FileOutputStream(
                new java.io.File(app.getCacheDir(), "fixture-" + phase + ".png"))) {
            android.graphics.Canvas canvas = new android.graphics.Canvas(sample);
            canvas.drawColor(0xffc9dbce);
            canvas.scale(scale, scale);
            group.draw(canvas);
            expect(sample.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, output), "list preview");
        } catch (java.io.IOException error) {
            throw new AssertionError(error);
        } finally {
            sample.recycle();
        }
    }

    private void checkLargeJournal() {
        checkHeader();
        ui(() -> {
            expect(app.getResources().getConfiguration().fontScale == 2f, "double font scale applied");
            for (String label : new String[]{"Menu", "Previous day", "Today", "Next day", "Insights",
                    "Free writing", "Prompts", "Jump to reflection", "Jump to quick log", "Jump to goals"}) {
                TextView action = (TextView) named(label);
                expect(action != null && action.getLayout() != null && action.isShown(), "laid out " + label);
                int available = action.getHeight() - action.getCompoundPaddingTop() - action.getCompoundPaddingBottom();
                expect(action.getLayout().getHeight() <= available, "height fits " + label);
                expect(action.getHeight() >= Math.round(48 * action.getResources().getDisplayMetrics().density),
                    "touch height " + label);
                for (int line = 0; line < action.getLineCount(); line++)
                    expect(action.getLayout().getEllipsisCount(line) == 0, "complete text " + label);
            }
            expect(named("Free writing").getBottom() <= named("Prompts").getTop(), "writing choices stacked");
            expect(named("Previous day").getBottom() <= named("Today").getTop(), "day buttons stacked");
        });
    }

    private void launch() {
        Intent intent=new Intent(Intent.ACTION_MAIN).setClassName(getTargetContext().getPackageName(),JournalActivity.class.getName())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        app=(JournalActivity) startActivitySync(intent);
        // Only this synthetic QA activity can be displayed over the device lock screen.
        ui(() -> {
            boolean physicalLock = "pdf-device-lock".equals(phase);
            app.setShowWhenLocked(!physicalLock && !"voice-entry".equals(phase) && !microphoneTest());
            app.setTurnScreenOn(!physicalLock);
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
        tap("Log Mood"); tap("Save mood 3 out of 5");
        ui(() -> {
            View mood = lookup(v -> v.getContentDescription() != null
                && v.getContentDescription().toString().startsWith("Edit Mood · 3 / 5"));
            expect(mood != null, "existing mood can be edited");
            mood.performClick();
        });
        type("Amount (/ 5)", "6"); tap("Save");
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
            fixtureUnlock(Activity.RESULT_CANCELED);
            expect(named("Unlock Enchiridion") != null && named("QA unsaved goal") == null, "cancelled authentication keeps editor hidden");
            fixtureUnlock(Activity.RESULT_OK);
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
        tap("Cancel"); tap("Discard");
        tap("Share summary");
        ui(() -> expect(edit("Summary to share").getText().toString().endsWith(reply), "cancel discards share edits"));
        checkEditedExport();
        ui(() -> expect(named(reply) != null, "sharing leaves saved reply unchanged"));
    }

    // No simulated pause or credential result. The person holding this phone
    // locks and unlocks it. Only the Android lock state is observed.
    private void checkPhysicalPdfLock(Context context) {
        android.app.KeyguardManager keyguard = context.getSystemService(android.app.KeyguardManager.class);
        expect(keyguard.isDeviceSecure() && !keyguard.isDeviceLocked(), "start unlocked with screen lock set");
        expect(PatientPdf.remainingMillis() == 0, "no existing PDF access");
        tap("Menu"); tap("Prepare for appointment");
        type("Practitioner type", "GP"); type("Visit purpose", "Fictional visit");
        type("My priorities", "Example only"); tap("Review report");
        awaitControl("Summary to share");
        String edited = "Fictional report kept across screen lock.";
        type("Summary to share", edited);
        tap("Share PDF"); awaitControl("PDF password");
        String approval = "I choose to give my practitioner a copy that they can keep.";
        tap(approval);
        type("PDF password", "Only a fictional test");
        type("Repeat PDF password", "Partial entry");
        View[] form = new View[1];
        ui(() -> {
            form[0] = edit("PDF password").getRootView();
            expect(checked(approval) && edit("PDF password").length() > 0
                && edit("Repeat PDF password").length() > 0, "start with both fields and approval");
            WindowManager.LayoutParams flags = (WindowManager.LayoutParams) form[0].getLayoutParams();
            expect((flags.flags & WindowManager.LayoutParams.FLAG_SECURE) != 0, "protected PDF window");
        });
        awaitWindowFocus(form[0]);
        lockStep("READY");
        long deadline = SystemClock.elapsedRealtime() + 150000;
        while (!keyguard.isDeviceLocked() && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(150);
        expect(keyguard.isDeviceLocked(), "observed physical device lock");
        lockStep("LOCKED");
        deadline = SystemClock.elapsedRealtime() + 150000;
        while (keyguard.isDeviceLocked() && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(150);
        expect(!keyguard.isDeviceLocked(), "observed unlock");
        awaitWindowFocus(form[0]);
        ui(() -> {
            expect(edit("PDF password").length() == 0 && edit("Repeat PDF password").length() == 0,
                "both password fields clear after real lock");
            expect(!checked(approval), "fresh approval required after real lock");
        });
        tap("Cancel");
        ui(() -> expect(edited.contentEquals(edit("Summary to share").getText()), "report edits retained"));
        expect(PatientPdf.remainingMillis() == 0, "no attachment made available");
    }

    private void lockStep(String step) {
        Bundle progress = new Bundle();
        progress.putString("pdfLock", step);
        sendStatus(1, progress);
    }

    // Pause the QA activity without changing the phone lock or opening another app.
    private void checkPdfPause(String reviewed, String consent) {
        boolean share = consent != null;
        tap(share ? "Share PDF" : "Save password-protected PDF");
        if (share) tap(consent);
        type("PDF password", "Fictional PDF check");
        type("Repeat PDF password", "Partially typed");
        ui(() -> {
            callActivityOnPause(app);
            callActivityOnResume(app);
            expect(edit("PDF password").length() == 0, "first password cleared");
            expect(edit("Repeat PDF password").length() == 0, "repeat password cleared");
            if (share) expect(!checked(consent), "sharing decision cleared");
        });
        awaitControl(share ? "Sharing reset. Enter a password and confirm sharing again."
            : "Password cleared. Enter it again to save the PDF.");
        tap("Cancel");
        ui(() -> expect(reviewed.contentEquals(edit("Summary to share").getText()),
            "interruption preserves only the edited report"));
    }

    private void checkEditedExport() {
        checkEditedExport("Edited excerpt only");
    }

    private void checkEditedExport(String reviewed) {
        Context context = getTargetContext();
        android.net.Uri[] opened = new android.net.Uri[1];
        ActivityMonitor monitor = new ActivityMonitor() {
            @Override public ActivityResult onStartActivity(Intent intent) {
                if (!Intent.ACTION_CHOOSER.equals(intent.getAction())) return null;
                Intent payload = intent.getParcelableExtra(Intent.EXTRA_INTENT);
                expect(payload != null && Intent.ACTION_SEND.equals(payload.getAction())
                    && "application/pdf".equals(payload.getType()), "only share PDF");
                android.net.Uri uri = payload.getParcelableExtra(Intent.EXTRA_STREAM);
                expect(uri != null && uri.getAuthority().equals(context.getPackageName()+".patientpdf")
                    && payload.getExtras().size() == 1 && !payload.hasExtra(Intent.EXTRA_TEXT)
                    && payload.getClipData().getItemCount() == 1 && uri.equals(payload.getClipData().getItemAt(0).getUri())
                    && payload.getFlags() == Intent.FLAG_GRANT_READ_URI_PERMISSION
                    && payload.getData() == null && payload.getPackage() == null && payload.getComponent() == null,
                    "only an encrypted stream, no text, password or fixed recipient");
                opened[0] = uri;
                return new ActivityResult(Activity.RESULT_CANCELED, null);
            }
        };
        addMonitor(monitor);
        try {
            type("Summary to share", " \n");
            tap("Share PDF");
            ui(() -> expect(edit("Summary to share").getError() != null, "empty share rejected"));
            type("Summary to share", reviewed);
            tap("Show on this phone"); awaitControl("End review");
            expect(opened[0] == null, "screen review opens no chooser");
            tap("End review");
            ui(() -> expect(reviewed.contentEquals(edit("Summary to share").getText()), "review preserves edits"));
            String consent = "I choose to give my practitioner a copy that they can keep.";
            checkPdfPause(reviewed, consent);
            tap("Share PDF"); tap(consent);
            type("PDF password", "Fictional PDF check");
            type("Repeat PDF password", "Fictional PDF check");
            // Pause in the same UI turn as submission. A late result must not
            // open a chooser or close the next attempt.
            ui(() -> {
                named("Choose recipient").performClick();
                expect(!edit("PDF password").isEnabled(), "PDF creation started");
                callActivityOnPause(app);
                callActivityOnResume(app);
                expect(named("PDF password") == null, "no stalled password dialog");
                expect(reviewed.contentEquals(edit("Summary to share").getText()), "review retained");
            });
            try {
                pdfQueue().submit(() -> {}).get(60, TimeUnit.SECONDS);
            } catch (Exception error) {
                throw new AssertionError("PDF worker did not finish", error);
            }
            waitForIdleSync();
            expect(opened[0] == null && monitor.getHits() == 0, "no late handoff after interruption");
            tap("Share PDF");
            ui(() -> expect(!((CheckBox)named(consent)).isChecked(), "approval starts off"));
            tap("Choose recipient");
            awaitBackupView("Confirm you want to give your practitioner a copy.");
            expect(opened[0] == null, "no approval, no attachment");
            tap(consent);
            tap("Cancel");
            tap("Share PDF");
            ui(() -> expect(!((CheckBox)named(consent)).isChecked(), "approval never carried forward"));
            tap(consent);
            type("PDF password", "Fictional PDF check");
            type("Repeat PDF password", "Fictional PDF check");
            // Submit and withdraw in the same UI turn, before the worker can return.
            ui(() -> {
                named("Choose recipient").performClick();
                ((CheckBox)named(consent)).setChecked(false);
            });
            awaitControl("Summary to share");
            expect(opened[0] == null && monitor.getHits() == 0, "withdrawal prevents handoff");
            tap("Share PDF");
            ui(() -> expect(!((CheckBox)named(consent)).isChecked(), "withdrawal requires new consent"));
            tap(consent);
            type("PDF password", "Fictional PDF check");
            type("Repeat PDF password", "Fictional PDF check");
            tap("Choose recipient");
            for (int i = 0; i < 300 && opened[0] == null; i++) { ui(() -> {}); SystemClock.sleep(100); }
            expect(opened[0] != null && monitor.getHits() == 1, "intercept one chooser without external delivery");
            PdfChecks.checkAttachment(context, opened[0], reviewed);
            expect(PatientPdf.remainingMillis()>0 && PatientPdf.remainingMillis()<=300000, "bounded read window");
            tap("PDF access"); awaitControl("Stop access");
            checkAccessTimerReturn();
            tap("Stop access"); awaitBackupView("No PDF is available for new reads.");
            PdfChecks.checkStopped(context, opened[0]);
            tap("Close");
            tap("Cancel"); tap("Discard");
        } finally {
            removeMonitor(monitor);
            PatientPdf.discard(context);
        }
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
        String response=REPLY;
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
                return response;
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
        final java.util.concurrent.atomic.AtomicLong reviewClock = new java.util.concurrent.atomic.AtomicLong();
        @Override JSONArray models(Credentials credentials) throws Exception {
            if (++loads == 1) throw new java.io.IOException();
            return super.models(credentials);
        }
        @Override String generate(Credentials credentials, String selected, String text) throws Exception {
            if (sends == 0) { sends++; throw new java.io.IOException(); }
            if (sends + 1 == expireAt) { sends++; throw httpFailure(ChatGptPlanProtocol.RESOURCE + "/responses", 401); }
            String reply = super.generate(credentials, selected, text);
            if ("late-recovery".equals(phase)) reviewClock.set(900000);
            return reply;
        }
        @Override Authorization authorize(String host, String selected, String hint, String packageName,
                java.util.function.Consumer<String> launch, java.util.function.BooleanSupplier current) throws Exception {
            if (!"oaiapp_synthetic".equals(selected)) throw new AssertionError("reuse the preview account");
            signIns++;
            ui(() -> callActivityOnNewIntent(app, new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("enchiridion-journal://return")).setPackage(packageName)));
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
            boolean late = "late-recovery".equals(phase);
            // After the network failure, expire on the first or second part.
            plan.expireAt = multiple ? 3 : 2;
            launch();
            if (late) ui(() -> app.elapsed = plan.reviewClock::get);
            if (!multiple && (START_QA.equals(c.getPackageName()) || PLAY_QA.equals(c.getPackageName()))) {
                JournalData isolated=useTestJournal(c,c.getSharedPreferences("qa-single-recovery",Context.MODE_PRIVATE));
                expect(isolated.save(Period.DAY,LocalDate.now(),new JSONObject().put("body","QA reflection kept")),"single review fixture");
            }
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
            if (late) {
                awaitControl(JournalChatGpt.explain("preview_expired"));
                expect(!ai.contains("summaries") && plan.sends == plan.expireAt + 1,
                    "response at the deadline discarded without another send");
                ui(() -> expect(reviewed[0].equals(aiPrompt()), "expired review preserves prompt"));
            } else {
                awaitControl("Saved summary");
                expect(plan.sends == plan.expireAt + (multiple ? 3 : 1) && reviewed[0].equals(plan.sentParts.get(retryStart))
                && "synthetic-2".equals(plan.model)
                && new JSONArray(ai.getString("summaries","[]")).length() == 1, "only deliberate send saves the selected review");
            }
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

    // Wrap only isolated sandbox stores. Pause after a real settings commit, or
    // reject a notes commit before it reaches disk; never change the user's files.
    private SharedPreferences interceptCommit(SharedPreferences store, Runnable after, boolean fail) {
        return (SharedPreferences)Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{SharedPreferences.class},
            (proxy,method,args)->{
                if (!method.getName().equals("edit")) return method.invoke(store,args);
                SharedPreferences.Editor edit=store.edit();
                return Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{SharedPreferences.Editor.class},
                    (editor,action,values)->{
                        boolean committing=action.getName().equals("commit");
                        if (committing && fail) return false;
                        Object result=action.invoke(edit,values);
                        if (committing) after.run();
                        return result==edit ? editor : result;
                    });
            });
    }

    private void checkRestoreWithUnsavedWriting(Context c) throws Exception {
        SharedPreferences store=BackupChecks.store(c,"unsaved-before-restore");
        String body="What’s on my mind?", sample="Unsaved synthetic text";
        ActivityMonitor blocked=addMonitor(BackupActivity.class.getName(),new ActivityResult(Activity.RESULT_CANCELED,null),true);
        try {
            launch(); useTestJournal(c,interceptCommit(store,()->{},true));
            type(body,sample);
            tap("Menu"); tap("Backup & recovery");
            ui(()->{
                expect(blocked.getHits()==0 && RestoreSession.state(c)==null,"failed save blocks backup entry");
                expect(edit(body)!=null && sample.contentEquals(edit(body).getText()),"failed save leaves writing intact");
                expect(named("Save failed. Keep this page open and tap here to retry.")!=null,"visible retry before leaving");
            });
        } finally {
            removeMonitor(blocked);
            if (app!=null) ui(()->app.finish());
        }
    }

    private void checkRestoreReturn(Context c, boolean fail) throws Exception {
        SharedPreferences privacy=c.getSharedPreferences("privacy",Context.MODE_PRIVATE);
        expect(!privacy.getBoolean("locked",false) && !privacy.getBoolean("manualLock",false),"unlocked QA fixture");
        SharedPreferences notes=BackupChecks.store(c,"return-notes"), settings=BackupChecks.store(c,"return-settings");
        SharedPreferences source=BackupChecks.store(c,"return-source"), options=BackupChecks.store(c,"return-options");
        SharedPreferences ai=BackupChecks.store(c,"return-ai");
        LocalDate day=LocalDate.now(); String key=Period.DAY.key(day), body="What’s on my mind?";
        expect(source.edit().putString(key,new JSONObject().put("body","Restored sample").toString()).commit(),"restore note fixture");
        expect(options.edit().putBoolean("enabled/Sleep",true).commit(),"restore setting fixture");
        JournalBackup copy=JournalBackup.capture(source,options,ai);
        CountDownLatch reached=new CountDownLatch(1), release=new CountDownLatch(1);
        SharedPreferences paused=interceptCommit(settings,()->{
            reached.countDown();
            try { if (!release.await(45,TimeUnit.SECONDS)) throw new IllegalStateException("QA restore timeout"); }
            catch(InterruptedException e) { Thread.currentThread().interrupt(); throw new IllegalStateException(e); }
        },false);
        ActivityMonitor monitor=addMonitor(BackupActivity.class.getName(),null,false);
        try {
            launch(); JournalData target=useTestJournal(c,notes);
            expect(privacy.edit().putBoolean("locked",true).commit(),"enable QA lock");
            tap("Menu"); tap("Backup & recovery");
            BackupActivity backup=(BackupActivity)waitForMonitorWithTimeout(monitor,5000);
            expect(backup!=null,"backup opened");
            awaitBackupView("Create encrypted backup");
            // Inject only the verified preview; backup-ui covers the picker and secrets.
            backupStores(backup,fail?interceptCommit(notes,()->{},true):notes,paused,ai);
            JournalBackup.Review review=copy.review(notes,settings,ai);
            ui(()->{
                try {
                    java.lang.reflect.Method preview=BackupActivity.class.getDeclaredMethod("preview",JournalBackup.class,JournalBackup.Review.class);
                    preview.setAccessible(true); preview.invoke(backup,copy,review);
                } catch (ReflectiveOperationException e) {throw new AssertionError(e);}
            });
            tap("Restore on this phone"); tap("Restore");
            expect(reached.await(8,TimeUnit.SECONDS) && settings.contains("enabled/Sleep") && !notes.contains(key),"paused after durable first stage");
            ui(()->expect(app.moveTaskToBack(true),"background during restore"));
            c.startActivity(new Intent(c,JournalActivity.class).setAction(JournalReminders.OPEN)
                .putExtra("period","DAY").putExtra("date",day.toString()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_SINGLE_TOP));
            // A background task may still have a lock view but cannot accept user input.
            // Bring our own synthetic task forward as a person would via Recents.
            for (android.app.ActivityManager.AppTask task : c.getSystemService(android.app.ActivityManager.class).getAppTasks()) {
                if (task.getTaskInfo().taskId == app.getTaskId()) task.moveToFront();
            }
            boolean[] ready = {false};
            for (int retry = 0; retry < 100 && !ready[0]; retry++) {
                ui(() -> ready[0] = app.hasWindowFocus() && named("Unlock Enchiridion") != null);
                if (!ready[0]) SystemClock.sleep(80);
            }
            expect(ready[0], "restore lock screen is foreground and ready for input");
            ui(()->{
                fixtureUnlock(Activity.RESULT_CANCELED);
                expect(named("Unlock Enchiridion")!=null && edit(body)==null,"cancel keeps journal locked");
                fixtureUnlock(Activity.RESULT_OK);
                expect(edit(body)==null && named("Menu")==null && named("Restoring journal…")!=null,"no editor during unfinished restore");
            });
            expect(!target.save(Period.DAY,day,new JSONObject().put("body","Overlapping edit")) && notes.getAll().isEmpty(),"store rejects overlapping edit");
            ui(() -> {
                callActivityOnPause(app);
                callActivityOnStop(app);
            });
            release.countDown();
            // Wait for the actual completion while the lock is still up, not just a
            // scheduling turn immediately after unblocking the worker.
            boolean[] complete={false};
            for (int i=0;i<100 && !complete[0];i++) {
                ui(()->complete[0]=RestoreSession.state(c)!=RestoreSession.State.RUNNING);
                if (!complete[0]) SystemClock.sleep(50);
            }
            expect(complete[0],"restore finished behind lock");
            String title=fail?"Restore incomplete":"Journal restored";
            ui(()->{
                callActivityOnRestart(app);
                callActivityOnStart(app);
                callActivityOnResume(app);
                expect(named("Unlock Enchiridion")!=null && named(title)==null,"outcome not exposed on lock screen");
                fixtureUnlock(Activity.RESULT_OK);
            });
            awaitBackupView(title);
            ui(()->expect(edit(body)==null && named("Open journal")!=null,"outcome before editing"));
            tap("Open journal");
            ui(()->expect(edit(body)!=null && (fail?"":"Restored sample").contentEquals(edit(body).getText()),"reload committed data, not old editor"));
            expect(notes.contains(key)!=fail,"on-disk outcome");
            type(body,"After restore");tap("Today");
            expect(target.read(Period.DAY,day).optString("body").equals("After restore"),"editing resumes after outcome");
        } finally {
            release.countDown(); removeMonitor(monitor);
            privacy.edit().putBoolean("locked",false).commit();
            ui(()->app.finish());
        }
    }

    // Two instrumentation processes. The first ends with the worker still
    // blocked after a durable settings write. The next reads only persisted state.
    private void checkInterruptedRestore(Context c, boolean verify) throws Exception {
        SharedPreferences privacy=c.getSharedPreferences("privacy",Context.MODE_PRIVATE);
        expect(!privacy.getBoolean("locked",false) && !privacy.getBoolean("manualLock",false),"unlocked QA fixture");
        SharedPreferences meta=c.getSharedPreferences("qa-restore-process",Context.MODE_PRIVATE);
        SharedPreferences notes=c.getSharedPreferences("qa-restore-notes",Context.MODE_PRIVATE);
        SharedPreferences options=c.getSharedPreferences("qa-restore-options",Context.MODE_PRIVATE);
        SharedPreferences ai=BackupChecks.store(c,"interrupt-ai");
        SharedPreferences source=BackupChecks.store(c,"interrupt-source"), settings=BackupChecks.store(c,"interrupt-settings");
        String day=Period.DAY.key(LocalDate.of(2024,2,29));
        expect(source.edit().putString(day,new JSONObject().put("body","Restart sample").toString()).commit(),"interrupted note fixture");
        expect(settings.edit().putBoolean("enabled/Mood",true).commit(),"interrupted settings fixture");
        JournalBackup copy=JournalBackup.capture(source,settings,ai);
        if (!verify) {
            ui(()->expect(RestoreSession.state(c)==null,"no pending QA recovery"));
            expect(notes.edit().remove(day).commit() && options.edit().remove("enabled/Mood").commit(),"prepare isolated target");
            expect(meta.edit().putInt("pid",android.os.Process.myPid()).remove("timeout").commit(),"record initial QA process");
            CountDownLatch reached=new CountDownLatch(1);
            SharedPreferences paused=interceptCommit(options,()->{
                reached.countDown();
                try { new CountDownLatch(1).await(90,TimeUnit.SECONDS); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                meta.edit().putBoolean("timeout",true).commit();
                throw new IllegalStateException("interruption phase did not terminate");
            },false);
            JournalBackup.Review approved = copy.review(notes, options, ai);
            ui(()->RestoreSession.start(c,task->new Thread(task).start(),copy,approved,notes,paused,ai));
            expect(reached.await(8,TimeUnit.SECONDS) && options.contains("enabled/Mood") && !notes.contains(day),"held after first write");
            return;
        }
        int prior=meta.getInt("pid",-1);
        expect(prior>0 && prior!=android.os.Process.myPid() && !meta.contains("timeout"),"fresh process, not a worker timeout");
        expect(options.getBoolean("enabled/Mood",false) && !notes.contains(day),"partial restore persisted without completion");
        try {
            expect(privacy.edit().putBoolean("locked",true).commit(),"enable QA lock");
            launch(); awaitBackupView("Unlock Enchiridion");
            ui(()->{
                expect(named("Restore incomplete")==null && named("Menu")==null,"status hidden until unlock");
                fixtureUnlock(Activity.RESULT_OK);
            });
            awaitBackupView("Restore incomplete");
            expect(!notes.contains(day),"no automatic retry");
            tap("Open journal"); checkHeader();
            ui(()->expect(RestoreSession.state(c)==null,"acknowledged status cleared"));
            copy.restore(notes,options,ai);
            expect(notes.getAll().equals(source.getAll()) && options.getAll().equals(settings.getAll()),"same-file retry restored missing data");
        } finally {
            privacy.edit().putBoolean("locked",false).commit();
            if (app!=null) ui(()->app.finish());
        }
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

    private void insightWindows(Context c) throws Exception {
        LocalDate today=LocalDate.now();
        SharedPreferences store=c.getSharedPreferences("qa-insight-windows-v25",Context.MODE_PRIVATE);
        int[] offsets={-60,-59,-48,-31,-30,-29,-26,-8,-6,-3,0,1};
        launch();
        try {
            JournalData journal=useTestJournal(c,store);
            for (int d:offsets) {
                int minutes=d==1?900:d< -29?10:d== -6?0:d== -3?20:40;
                JSONArray series=new JSONArray().put(new JSONObject().put("value",minutes));
                JSONObject day=new JSONObject().put("Exercise",series);
                if(d== -60)day.put("Sleep",new JSONArray().put(new JSONObject().put("value",8)));
                expect(journal.save(Period.DAY,today.plusDays(d),day),"save synthetic exercise day");
            }
            Map<String,?> before=new HashMap<>(store.getAll());
            tap("Insights");awaitControl("11 daily entries");
            ui(()->expect(enabled("11 of 61 days logged") && enabled("30 days"),"full history and 30-day option available"));
            tap("30 days");awaitControl("6 of 30 days logged");
            ui(()->expect(enabled("Daily average  ·  30 min") && enabled("6 daily entries"),"inclusive month excludes previous and future"));
            DateTimeFormatter stamp=DateTimeFormatter.ofPattern("d MMM uuuu");
            String first=today.minusDays(29).format(stamp), fourth=today.minusDays(26).format(stamp);
            tap("Inspect "+first+" – "+fourth+", 40 min, 2 of 4 days logged");
            renderFixture("records", "Back to chart");
            ui(()->expect(enabled(first+"  ·  40 min") && enabled(fourth+"  ·  40 min")
                && enabled("2 days without a log") && !enabled(today.minusDays(30).format(stamp)+"  ·  10 min"),
                "only source dates in the chosen bar and count of gaps"));
            tap("Back to chart");
            ui(()->expect(named("30 days").isSelected(),"drill-down keeps the window"));
            ui(()->{
                View compare=named("Compare previous 30 days");
                android.graphics.Rect visible=new android.graphics.Rect();
                expect(compare!=null && compare.getGlobalVisibleRect(visible) && visible.height()==compare.getHeight(),
                    "period comparison visible before scrolling");
                expect((named("Insight tracker").getRootView().getLayoutParams() instanceof WindowManager.LayoutParams)
                    && ((((WindowManager.LayoutParams)named("Insight tracker").getRootView().getLayoutParams()).flags & WindowManager.LayoutParams.FLAG_SECURE)!=0),"Insights screen stays private");
            });
            renderFixture("month", "Insight tracker");
            tap("Compare previous 30 days");
            String prior=today.minusDays(59).format(stamp)+" – "+today.minusDays(30).format(stamp);
            ui(()->expect(enabled(prior) && enabled("4 of 30 days logged") && enabled("10 min") && enabled("30 min")
                && enabled("Too few logged days to compare"),"adjacent 30-day periods, sparse comparison"));
            renderFixture("previous", "Back to chart");
            tap("Back to chart");

            tap("Inspect "+today.minusDays(25).format(stamp)+" – "+today.minusDays(22).format(stamp)+", no log, 0 of 4 days logged");
            ui(()->expect(enabled("No readings in this period.") && !enabled("0 min"),"a gap is not zero"));
            tap("Back to chart");
            tap("7 days");awaitControl("3 of 7 days logged");
            ui(()->expect(enabled("Daily average  ·  20 min") && enabled("0 min") && enabled("—"),"zeros and missing dates kept distinct"));
            tap("Inspect "+today.minusDays(6).format(stamp)+", 0 min, 1 of 1 day logged");
            ui(()->expect(enabled(today.minusDays(6).format(stamp)+"  ·  0 min"),"evidence retains an explicit zero"));
            tap("Back to chart");
            renderFixture("seven", "Insight tracker");
            tap("Compare previous 7 days");
            ui(()->expect(enabled("1 of 7 days logged") && enabled("40 min") && enabled("20 min")
                && enabled("Too few logged days to compare") && !enabled("Down 20 min"),"no directional claim from one earlier day"));
            tap("Back to chart");
            ui(()->((Spinner)named("Insight tracker")).setSelection(1));
            awaitControl("0 of 7 days logged");
            ui(()->expect(!enabled("Daily average  ·  20 min"),"no stale mean on empty range"));
            tap("All");awaitControl("1 of 61 days logged");
            ui(()->expect(enabled("Daily average  ·  8 hours"),"tracker retained when range changes"));
            tap("Close");
            expect(before.equals(store.getAll()),"all Insights pages read-only");
            // A separate synthetic timeline exercises complete periods and year boundaries.
            SharedPreferences.Editor populate=store.edit();
            for(int i=0;i<70;i++) {
                JSONObject item=new JSONObject().put("Exercise",new JSONArray().put(new JSONObject().put("value",i<7?40:20)));
                populate.putString(Period.DAY.key(today.minusDays(i)),item.toString());
            }
            expect(populate.commit(),"set up complete timeline");
            tap("Insights");awaitControl("70 of 70 days logged");
            tap("Inspect "+today.minusDays(69).format(stamp)+" – "+today.minusDays(60).format(stamp)+", 20 min, 10 of 10 days logged");
            ui(()->expect(enabled(today.minusDays(60).format(stamp)+"  ·  20 min") && !enabled(today.minusDays(69).format(stamp)+"  ·  20 min"),"show newest seven dates first"));
            tap("Show earlier dates");
            ui(()->expect(enabled(today.minusDays(69).format(stamp)+"  ·  20 min") && named("Show earlier dates")==null,"all dates loaded"));
            tap("Back to chart");tap("7 days");tap("Compare previous 7 days");
            ui(()->expect(enabled("Average on logged days") && enabled("20 min") && enabled("40 min") && !enabled("Too few logged days to compare"),"dense weeks are comparable"));
            renderFixture("dense", "Back to chart");
            tap("Back to chart");tap("Close");

        } finally {
            ui(()->app.finish());
            SharedPreferences.Editor clean=store.edit();
            for(int offset=-69;offset<=1;offset++) clean.remove(Period.DAY.key(today.plusDays(offset)));
            clean.commit();
        }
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
            String another = today.minusDays(10).format(DateTimeFormatter.ofPattern("d MMM uuuu")) + "  ·  0 min  ·  1 / 5";
            ui(()->expect(named(another)==null && enabled("Show matching dates") && enabled("How this works"),
                "extra dates and method start collapsed"));
            tap("Show matching dates");
            ui(()->expect(enabled(another), "matching dates expand in place"));
            tap("Hide matching dates");
            ui(()->expect(named(another)==null && enabled("An exception"), "collapse preserves dated exception"));
            tap("How this works");
            ui(()->expect(enabled("Hide explanation"),"calculation explanation is optional"));
            tap("Hide explanation");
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

    private String reviewLabel(Period kind, LocalDate day, boolean saved) {
        return kind.label + " review, " + kind.title(day) + (saved ? ", entry saved" : ", empty");
    }

    private void visibleCalendarDates(LocalDate month, LocalDate saved) {
        ui(()->{
            for(int n=1; n<=month.lengthOfMonth(); n++) {
                LocalDate day=month.withDayOfMonth(n);
                View v=named(calendarLabel(day,day.equals(saved)));
                android.graphics.Rect bounds=new android.graphics.Rect();
                expect(v!=null && v.getHeight()>=48*app.getResources().getDisplayMetrics().density
                    && v.getGlobalVisibleRect(bounds) && bounds.height()==v.getHeight(),
                    "visible date "+day+" height="+(v==null ? -1 : v.getHeight())+" bounds="+bounds);
            }
        });
    }

    private void searchDate(String control, LocalDate day) {
        tap(control);
        ui(()->((DatePicker)lookup(v->v instanceof DatePicker)).updateDate(day.getYear(), day.getMonthValue()-1, day.getDayOfMonth()));
        tap("Set date");
    }

    private void yearHistory(Context c) throws Exception {
        SharedPreferences notes=c.getSharedPreferences("qa-year-038",0);
        SharedPreferences ai=c.getSharedPreferences("ai-summaries",0);
        ChatGptAccountStore store=new ChatGptAccountStore(c);
        expect(ai.getAll().isEmpty() && store.activeId().isEmpty(),"inactive sandbox");
        expect(notes.edit().clear().commit(),"fresh history fixture");
        TestPlan plan=new TestPlan(); plan.history=true;
        String id=store.save(new ChatGptPlanClient.Credentials("oaiapp_synthetic","synthetic-user","fresh","old",
            System.currentTimeMillis()+3600000),"Synthetic account",store.revision());
        try {
            launch(); ui(()->app.chatFactory=()->plan);
            JournalData journal=useTestJournal(c,notes);
            for(int y:new int[]{2019,2021,2023,2024}){
                for(int n=0;n<7;n++){
                    LocalDate day=LocalDate.of(y,2,26).plusDays(n);
                    JSONObject row=new JSONObject();
                    if(n<6)row.put("Exercise",new JSONArray().put(new JSONObject().put("value",n<3?0:30)));
                    if(n>0){
                        int rating=new int[]{3,4,9,6,7,8}[n-1];
                        row.put("Energy",new JSONArray().put(new JSONObject().put("value",y==2021?11-rating:rating)));
                    }
                    if(n==0 || n==2)row.put("body",n==0 && y==2024?"Selected passage":"Other private passage");
                    if(n==1)row.put("milestones",new JSONArray().put(new JSONObject().put("title","Private event").put("id","event")));
                    expect(journal.save(Period.DAY,day,row),"history day");
                }
            }
            expect(journal.save(Period.DAY,LocalDate.now(),new JSONObject().put("body","Today only")),"recent writing");
            Map<String,?> original=new HashMap<>(notes.getAll());
            tap("Insights");awaitControl("Year by year");
            ui(()->{
                Spinner metric=(Spinner)named("Insight tracker");
                for(int n=0;n<metric.getCount();n++)if("Exercise".equals(metric.getItemAtPosition(n))){metric.setSelection(n);return;}
                throw new AssertionError("exercise available");
            });
            waitForIdleSync();
            tap("Year by year");awaitControl("Explore 2024");
            awaitControl("Exercise & next-day energy · 3 higher · 1 lower · 0 no clear difference · 1 insufficient");
            awaitControl("2022 · No journal entries");
            tap("Explore 2024");awaitControl("Monthly chart");
            ui(()->expect(lookup(v->v instanceof TextView && ((TextView)v).getText().toString().contains("6/366 days logged · 360 missing · 3 zeroes"))!=null,"leap year and zeros"));
            tap("Monthly chart");
            ui(()->expect(lookup(v->v instanceof InsightBars && ((ViewGroup)v).getChildCount()==12)!=null,"12 months"));
            tap("Exercise & next-day energy · 6 pairs");awaitControl("An exception");tap("Back");
            DateTimeFormatter stamp=DateTimeFormatter.ofPattern("d MMM uuuu");
            tap("Milestone weeks");tap("★  "+LocalDate.of(2024,2,27).format(stamp));
            awaitControl("Daily averages · milestone day excluded");tap("Back");
            tap("Choose free writing");tap(LocalDate.of(2024,2,26).format(stamp));
            tap("Read selected writing");awaitControl("Selected passage");
            ui(()->expect(named("Other private passage")==null,"only chosen day visible"));
            tap("Back");
            if (PILOT_QA.equals(c.getPackageName())) {
                ui(()->expect(named("Ask about this year")==null && named("Ask about this discovery")==null,"offline history has no AI action"));
                expect(ai.getAll().isEmpty() && plan.sends==0 && original.equals(notes.getAll()),"offline history stays local");
                return;
            }
            expect(ai.edit().putBoolean("enabled",true).commit(),"synthetic consent");
            tap("Ask about this year");type("Your question","Which gaps matter?");
            tap("Preview question");awaitControl("Load ChatGPT models");tap("Preview exact text");
            ui(()->expect(aiPrompt().contains("2024") && !aiPrompt().contains("2023") && !aiPrompt().contains("Selected passage"),"only one year by default"));
            tap("Close");tap("Add 2023 figures");tap("Include selected free writing (1)");
            tap("Preview question");awaitControl("Load ChatGPT models");tap("Preview exact text");
            ui(()->expect(aiPrompt().contains("2023") && aiPrompt().contains("Selected passage") && !aiPrompt().contains("Other private passage"),"opt-in figures and free writing"));
            tap("Close");tap("Add 2023 figures");
            tap("Preview question");awaitControl("Load ChatGPT models");tap("Preview exact text");
            String[] exact={null};
            ui(()->{exact[0]=aiPrompt();expect(exact[0].contains("Selected passage") && !exact[0].contains("2023")
                && !exact[0].contains("Other private passage") && !exact[0].contains("Private event") && !exact[0].contains("Today only"),"declined history excluded");});
            tap("Load ChatGPT models");awaitControl("Send to ChatGPT");expect(plan.sends==0,"previews never send");
            tap("Send to ChatGPT");awaitControl("Ask a follow-up");
            expect(plan.sends==1 && exact[0].equals(plan.prompt),"only final preview sent");
            tap("Ask a follow-up");type("Your question","What might I check?");
            tap("Preview question");awaitControl("Load ChatGPT models");tap("Preview exact text");
            ui(()->expect(aiPrompt().contains(TestPlan.REPLY) && !aiPrompt().contains("Selected passage") && !aiPrompt().contains("Today only"),"no new logs by default"));
            tap("Close");tap("Include daily writing");
            ui(()->((Spinner)named("Question period")).setSelection(2));
            awaitControl("Keep shorter period");tap("Keep shorter period");waitForIdleSync();
            tap("Preview question");awaitControl("Load ChatGPT models");tap("Preview exact text");
            ui(()->expect(aiPrompt().contains("Today only") && !aiPrompt().contains("Selected passage") && !aiPrompt().contains("Other private passage"),"declined expansion uses short range"));
            expect(original.equals(notes.getAll()) && plan.sends==1,"unchanged journal and no follow-up sent");
        } finally {
            store.clear(id);
            ai.edit().remove("enabled").remove("summaries").remove("model/"+id).commit();
        }
    }

    private void askJournal(Context c) throws Exception {
        SharedPreferences notes=c.getSharedPreferences("qa-questions-031",Context.MODE_PRIVATE);
        SharedPreferences ai=c.getSharedPreferences("ai-summaries",Context.MODE_PRIVATE);
        ChatGptAccountStore store=new ChatGptAccountStore(c);
        expect(!ai.contains("summaries") && !ai.contains("enabled") && store.activeId().isEmpty(),"inactive synthetic account");
        expect(notes.edit().clear().commit(),"isolated question fixture");
        TestPlan plan=new TestPlan(); plan.history=true;
        LocalDate today=LocalDate.now();
        String id=store.save(new ChatGptPlanClient.Credentials("oaiapp_synthetic","synthetic-user","fresh","rotated",
            System.currentTimeMillis()+3600000L),"Synthetic account",store.revision());
        try {
            launch(); ui(()->app.chatFactory=()->plan);
            JournalData journal=useTestJournal(c,notes);
            expect(journal.save(Period.DAY,today,new JSONObject().put("body","Synthetic diary only")
                .put("Sleep",new JSONArray().put(new JSONObject().put("value",7)))
                .put("milestones",new JSONArray().put(new JSONObject().put("title","Private event")))),"today");
            expect(journal.save(Period.DAY,today.minusDays(8),new JSONObject().put("body","Earlier writing")),"earlier");
            Map<String,?> original=new HashMap<>(notes.getAll());
            tap("Menu"); tap("Ask My Journal"); awaitControl("Preview question");
            renderFixture("ask-home","Preview question");
            tap("Try a fictional example"); awaitControl("AI is off. Nothing has been sent.");
            tap("Preview exact text");
            ui(()->expect(aiPrompt().equals(JournalQuestion.example().interpretation()) && !enabled("Send to ChatGPT"),"fictional comparison only"));
            tap("Close");
            expect(ai.edit().putBoolean("enabled",true).commit(),"consent only in sandbox");
            tap("Suggested questions"); tap("How has my sleep changed?"); tap("Preview question");
            awaitControl("Load ChatGPT models");
            tap("Preview exact text");
            ui(()->expect(aiPrompt().contains("How has my sleep changed?") && aiPrompt().contains("Sleep (hours)")
                && !aiPrompt().contains("Synthetic diary") && !aiPrompt().contains("Private event"),"question and trackers only"));
            tap("Close"); tap("Include daily writing"); tap("Include trackers");
            ui(()->((Spinner)named("Question period")).setSelection(0));
            type("Your question","What changed this week?"); tap("Preview question"); awaitControl("Load ChatGPT models");
            tap("Preview exact text");
            String[] text={null};
            ui(()->{ text[0]=aiPrompt(); expect(text[0].contains("1 recorded day\n"),"singular count"); expect(text[0].contains("Synthetic diary only") && !text[0].contains("Sleep (hours)")
                && !text[0].contains("Earlier writing") && !text[0].contains("Private event"),"explicit writing and seven days only"); });
            renderFixture("ask-preview","Load ChatGPT models");
            tap("Load ChatGPT models"); awaitControl("Send to ChatGPT"); expect(plan.sends==0,"no automatic sends");
            tap("Send to ChatGPT"); awaitControl("Saved summary"); awaitControl("Ask a follow-up");
            expect(plan.sends==1 && text[0].equals(plan.prompt),"exact single question sent");
            JSONObject answer=new JSONArray(ai.getString("summaries","[]")).getJSONObject(0);
            expect(answer.optString("question").equals("What changed this week?") && !answer.toString().contains("Synthetic diary only"),"save answer without prompt");
            tap("Ask a follow-up"); type("Your question","Why might that matter?"); tap("Preview question"); awaitControl("Load ChatGPT models");
            tap("Preview exact text");
            ui(()->expect(aiPrompt().contains(TestPlan.REPLY) && aiPrompt().contains("What changed this week?") && !aiPrompt().contains("Synthetic diary")
                && !aiPrompt().contains("Sleep (hours)"),"follow-up sends no new logs by default"));
            tap("Close"); expect(plan.sends==1 && notes.getAll().equals(original),"cancel does not send or alter journal");
            tap("Close"); tap("Close"); tap("View summary"); awaitControl("Ask a follow-up"); tap("Close"); tap("Close");
            tap("Menu"); tap("Ask My Journal"); type("Your question","Do not include this question");
            tap("Try a fictional example"); awaitControl("Load ChatGPT models");
            renderFixture("ask-test","Load ChatGPT models");
            tap("Load ChatGPT models"); awaitControl("Send to ChatGPT");
            expect(plan.sends==1,"example does not auto-send");
            String markdown="## What changed\n\n- **Energy** was higher on *some* days.\n- 4 / 10 vs 7 / 10\n\n### Exceptions\nNot every day matched.";
            plan.response=markdown;
            tap("Send to ChatGPT"); awaitControl("Fictional data only. This is not a finding about you.");
            String clean="What changed\n\n• Energy was higher on some days.\n• 4 / 10 vs 7 / 10\n\nExceptions\nNot every day matched.";
            expect(new JSONArray(ai.getString("summaries","[]")).getJSONObject(1).getString("text").equals(markdown),"original reply retained");
            ui(()->{
                expect(named(clean)!=null,"readable reply instead of literal Markdown");
                android.text.Spanned rich=(android.text.Spanned)((TextView)named(clean)).getText();
                expect(rich.getSpans(0,rich.length(),android.text.style.StyleSpan.class).length>=4,"headings and emphasis");
            });
            renderFixture("ask-reply","Fictional data only. This is not a finding about you.");
            tap("Close"); tap("View summary"); awaitControl(clean);
            expect(plan.sends==2 && plan.prompt.equals(JournalQuestion.example().interpretation()),"example shares only fictional comparison");
            expect(new JSONArray(ai.getString("summaries","[]")).getJSONObject(1).optBoolean("fictional"),"demo reply labelled");
        } finally {
            if(app!=null) ui(()->app.finish());
            store.clear(id);
            ai.edit().remove("enabled").remove("summaries").remove("model/"+id).commit();
        }
    }

    private void discoveries(Context c) throws Exception {
        SharedPreferences notes=c.getSharedPreferences("qa-discoveries-030",Context.MODE_PRIVATE);
        SharedPreferences ai=c.getSharedPreferences("ai-summaries",Context.MODE_PRIVATE);
        ChatGptAccountStore store=new ChatGptAccountStore(c);
        // Revocation removes access but intentionally keeps prior sandbox labels.
        expect(!ai.contains("summaries") && !ai.contains("enabled") && store.activeId().isEmpty(),"inactive offline test account");
        expect(notes.edit().clear().commit(),"isolated synthetic history");
        TestPlan plan=new TestPlan(); plan.history=true;
        LocalDate today=LocalDate.now();
        String id=store.save(new ChatGptPlanClient.Credentials("oaiapp_synthetic","synthetic-user","fresh","rotated",
            System.currentTimeMillis()+3600000L),"Synthetic account",store.revision());
        try {
            launch(); ui(()->app.chatFactory=()->plan);
            JournalData journal=useTestJournal(c,notes);
            for(int i=0;i<8;i++) {
                JSONObject entry=new JSONObject().put("body","Fictional private writing");
                if(i<6) entry.put("Exercise",new JSONArray().put(new JSONObject().put("value",i<3?0:35)));
                if(i>=1 && i<=6) entry.put("Energy",new JSONArray().put(new JSONObject().put("value",new int[]{3,4,9,6,7,8}[i-1])));
                if(i==3) entry.put("milestones",new JSONArray().put(new JSONObject().put("title","Fictional move").put("id","qa")));
                expect(journal.save(Period.DAY,today.plusDays(i-7),entry),"seed lagged readings");
            }
            Map<String,?> original=new HashMap<>(notes.getAll());
            tap("Insights"); awaitControl("8 daily entries"); awaitControl("Discoveries");
            tap("Last 7 days only"); tap("Discoveries"); awaitControl("No clear pattern yet");
            ui(()->expect(named("Preview AI interpretation")==null,"short window cannot offer spurious AI"));
            tap("Back"); tap("Full history"); tap("Discoveries");
            awaitControl("Higher median energy the day after more exercise");
            renderFixture("discoveries","Higher median energy the day after more exercise");
            tap("Higher median energy the day after more exercise"); awaitControl("6 of 7 possible pairs");
            awaitControl("An exception"); awaitControl("4 / 10"); awaitControl("7 / 10");
            renderFixture("evidence","An exception");
            tap("Show matching dates"); awaitControl("Hide matching dates");
            if(PILOT_QA.equals(c.getPackageName())){
                ui(()->expect(named("Preview AI interpretation")==null && named("Ask about this discovery")==null
                    && named("AI summaries")==null,"offline insights and evidence omit AI"));
                expect(plan.sends==0 && ai.getAll().isEmpty() && original.equals(notes.getAll()),"local results preserve records and consent");
                return;
            }
            tap("Preview AI interpretation"); awaitControl("AI is off. Nothing has been sent.");
            ui(()->expect(named("Send to ChatGPT")==null && named("Load ChatGPT models")==null,"disabled AI cannot transmit"));
            tap("Close");
            expect(ai.edit().putBoolean("enabled",true).commit(),"enable synthetic account only");
            tap("Ask about this discovery"); type("Your question","Why might this happen?");
            tap("Preview question"); awaitControl("Load ChatGPT models"); tap("Preview exact text");
            ui(()->expect(aiPrompt().contains("Why might this happen?") && aiPrompt().contains("6 of 7")
                && !aiPrompt().contains("Fictional") && !aiPrompt().contains(today.toString()),"question uses aggregates only"));
            tap("Close"); tap("Close");
            tap("Preview AI interpretation"); awaitControl("Load ChatGPT models");
            String[] text={null};
            ui(()->{
                text[0]=aiPrompt();
                expect(text[0].contains("6 of 7") && text[0].contains("overlap") && !text[0].contains("Fictional")
                    && !text[0].contains(today.toString()) && !text[0].contains("Sleep"),"only one aggregate comparison");
                expect(!enabled("Send to ChatGPT"),"no automatic send");
            });
            tap("Load ChatGPT models"); awaitControl("Send to ChatGPT");
            expect(plan.sends==0,"no records sent for models");
            tap("Send to ChatGPT"); awaitControl("Saved summary");
            expect(plan.sends==1 && plan.prompt.equals(text[0]),"send exactly the visible prompt once");
            JSONObject saved=new JSONArray(ai.getString("summaries","[]")).getJSONObject(0);
            expect(saved.getString("discovery").equals("Exercise & next-day energy") && !saved.has("prompt")
                && saved.getString("text").equals(TestPlan.REPLY),"saved interpretation identified");
            expect(original.equals(notes.getAll()),"no writes to entries");
        } finally {
            if(app!=null) ui(()->app.finish());
            store.clear(id);
            ai.edit().remove("enabled").remove("summaries").remove("model/"+id).commit();
        }
    }

    // Read both restored copies from a separate process. A private draft name
    // must never become part of the text presented for export.
    private void verifyRestoredDrafts(Context c) throws Exception {
        SharedPreferences state = c.getSharedPreferences("qa-report-settings", Context.MODE_PRIVATE);
        int previous = state.getInt("draft-process", -1);
        expect(previous > 0 && previous != android.os.Process.myPid(), "restart required");
        SharedPreferences restored = c.getSharedPreferences("qa-report-restored", Context.MODE_PRIVATE);
        launch();
        try {
            useTestJournal(c, restored);
            for (String[] example : new String[][]{
                    {"GP follow-up", "Updated GP snapshot"},
                    {"Psychologist draft", "Psychologist snapshot"}}) {
                tap("Menu"); tap("Report drafts"); tap("Open " + example[0]);
                awaitControl("Summary to share");
                ui(() -> {
                    expect(example[0].contentEquals(edit("Private draft name").getText()), "private label restored");
                    expect(example[1].contentEquals(edit("Summary to share").getText()), "exact report body restored");
                });
                tap("Cancel"); tap("Close");
            }
        } finally { if (app != null) ui(() -> app.finish()); }
        expect(state.edit().remove("draft-process").commit(), "consume restart marker");
    }

    private boolean microphoneTest() {
        return "microphone-options".equals(phase) || "microphone-live".equals(phase);
    }

    private void toggleMicrophone(boolean currentlyOn) {
        tap("Menu"); tap("Accessibility");
        String option = "Show microphone button";
        ui(() -> expect(checked(option) == currentlyOn, "expected microphone preference"));
        tap(option); tap("Close");
    }

    // Check cancellation and late callbacks without opening a microphone.
    private void checkCancelledDictation(String label, SharedPreferences notes) {
        ui(() -> {
            expect(named(label) != null, "dedicated control");
            Intent request = OfflineSpeech.options();
            Bundle extras = request.getExtras();
            expect(extras != null && extras.size() == 3 && request.getData() == null && request.getClipData() == null
                && extras.getBoolean(android.speech.RecognizerIntent.EXTRA_PREFER_OFFLINE)
                && extras.getInt(android.speech.RecognizerIntent.EXTRA_MAX_RESULTS) == 1
                && android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM.equals(
                    extras.getString(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL)), "only local speech options");
            int[] replies = {0};
            OfflineSpeech.Listener listener = new OfflineSpeech.Listener() {
                public void status(String text) { replies[0]++; }
                public void complete(String words, String problem) {
                    expect(words == null && problem != null, "speech failure returns no text");
                    replies[0]++;
                }
            };
            OfflineSpeech cancelled = new OfflineSpeech(listener);
            cancelled.cancel();
            cancelled.cancel();
            cancelled.onReadyForSpeech(null);
            cancelled.onResults(new Bundle());
            cancelled.onError(android.speech.SpeechRecognizer.ERROR_NETWORK);
            expect(replies[0] == 0, "no callbacks after cancellation");
            OfflineSpeech failed = new OfflineSpeech(listener);
            failed.onError(android.speech.SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE);
            failed.onResults(null);
            expect(replies[0] == 1 && notes.getAll().isEmpty(), "no online retry or written words");
        });
    }

    private void startLiveMicrophone(Context context, String label) throws Exception {
        // Let the speaker press the button. A remote command can use up the
        // recognizer's silence timeout before the speaker sees the cue.
        ui(() -> expect(app.hasWindowFocus() && named(label).isShown(), "visible microphone"));
        listeningStep("microphone-ready");
        boolean[] ready = {false};
        for (int attempt = 0; attempt < 1200 && !ready[0]; attempt++) {
            ui(() -> ready[0] = named("Listening on this phone…") != null);
            if (!ready[0]) SystemClock.sleep(100);
        }
        expect(ready[0], "on-device recognizer ready");
        listeningStep("offline-listening");
    }

    // Interactive test only. The operator starts voice typing and speaks a harmless
    // test sentence. Do not inject text, record any audio or print what was said.
    private void checkVoiceEntry(Context context) throws Exception {
        if ("microphone-live".equals(phase)) {
            expect(OfflineSpeech.available(context), "device has a local recognizer");
            expect(context.checkSelfPermission("android.permission.RECORD_AUDIO") == 0, "test microphone authorised");
        }
        SharedPreferences notes = context.getSharedPreferences("qa-live-dictation", Context.MODE_PRIVATE);
        Map<String, ?> original = new HashMap<>(data.notes.getAll());
        boolean hadTour = data.settings.contains("tourSeen");
        boolean seen = data.settings.getBoolean("tourSeen", false);
        SharedPreferences options = context.getSharedPreferences("journal-accessibility", Context.MODE_PRIVATE);
        boolean hadOption = options.contains("microphone");
        boolean priorOption = options.getBoolean("microphone", false);
        expect(notes.edit().clear().commit(), "blank dictation test");
        try {
            expect(data.settings.edit().putBoolean("tourSeen", true).commit(), "start on journal");
            if (microphoneTest()) expect(options.edit().remove("microphone").commit(), "default setting");
            launch();
            JournalData fixture = useTestJournal(context, notes);
            LocalDate today = LocalDate.now();
            String field = "What’s on my mind?";
            if (microphoneTest()) {
                String label = "Dictate into " + field;
                ui(() -> expect(named(label) == null, "hidden by default"));
                toggleMicrophone(false);
                awaitControl(label);
                ui(() -> app.finish());
                launch();
                fixture = useTestJournal(context, notes);
                awaitControl(label);
                touchVisible("Jump to reflection");
                ui(() -> {
                    View mic = named(label);
                    int minimum = Math.round(48 * app.getResources().getDisplayMetrics().density);
                    expect(mic instanceof ImageButton && mic.isFocusable() && mic.isClickable()
                        && mic.getWidth() >= minimum && mic.getHeight() >= minimum, "labelled microphone target");
                    expect(edit(field).length() == 0, "blank field before microphone");
                });
                if ("microphone-options".equals(phase)) {
                    checkCancelledDictation(label, notes);
                    toggleMicrophone(true);
                    ui(() -> expect(named(label) == null, "disabled immediately"));
                    expect(original.equals(data.notes.getAll()), "journal unchanged");
                    return;
                }
                startLiveMicrophone(context, label);
            } else {
                tap("Menu"); tap("App tour"); awaitControl("Write now"); tap("Write now");
                awaitControl("Finish writing");
                ui(() -> expect(app.hasWindowFocus() && edit(field).isFocused() && edit(field).length() == 0,
                    "blank editor ready for live input"));
                listeningStep("voice-ready");
            }
            String[] entry = {""};
            boolean[] composing = {false}, editing = {true};
            long stop = SystemClock.elapsedRealtime() + 150000;
            long changed = SystemClock.elapsedRealtime();
            while (SystemClock.elapsedRealtime() < stop) {
                SystemClock.sleep(300);
                String before = entry[0];
                ui(() -> {
                    EditText editor = edit(field);
                    if (editor == null || app.isFinishing()) throw new AssertionError("test editor closed");
                    entry[0] = editor.getText().toString();
                    // If the first pause was too long, leave the blank test field open for a retry.
                    composing[0] = android.view.inputmethod.BaseInputConnection.getComposingSpanStart(editor.getText()) >= 0;
                    editing[0] = editor.isFocused();
                });
                if (!entry[0].equals(before)) {
                    if (before.isEmpty() && !entry[0].isEmpty()) listeningStep("input-received");
                    changed = SystemClock.elapsedRealtime();
                }
                if (!entry[0].trim().isEmpty() && (!editing[0] || (!composing[0]
                        && SystemClock.elapsedRealtime() - changed >= 8000))) break;
            }
            if (entry[0].trim().isEmpty()) {
                expect(notes.getAll().isEmpty(), "silence created no entry");
                throw new AssertionError("no live input received");
            }
            expect(!editing[0] || !composing[0], "input finished composing");
            ui(() -> expect(app.hasWindowFocus(), "test journal still open"));
            if (editing[0]) tap("Finish writing");
            expect(!fixture.hasDraft(Period.DAY, today)
                && entry[0].equals(fixture.read(Period.DAY, today).getString("body")), "saved exactly as entered");
            tap("Today");
            ui(() -> expect(entry[0].contentEquals(edit(field).getText()), "reopened without changes"));
            String words = entry[0].replaceAll("[^a-zA-Z]+", " ").trim();
            listeningStep("The garden is quiet today".equalsIgnoreCase(words) ? "cue-matched" : "different-words");
            expect(original.equals(data.notes.getAll()), "regular journal unchanged");
        } finally {
            if (app != null) ui(() -> app.finish());
            SharedPreferences.Editor settings = data.settings.edit();
            if (hadTour) settings.putBoolean("tourSeen", seen);
            else settings.remove("tourSeen");
            if (microphoneTest()) {
                SharedPreferences.Editor restore = options.edit();
                if (hadOption) restore.putBoolean("microphone", priorOption);
                else restore.remove("microphone");
                expect(restore.commit(), "restore original microphone setting");
            }
            expect(settings.commit() && notes.edit().clear().commit(), "restored settings and removed voice test");
        }
    }

    // Use a separate fictional store. Existing test journals and recovery receivers stay intact.
    private void checkJournalFlow(Context context) throws Exception {
        SharedPreferences notes = context.getSharedPreferences("qa-journal-flow", Context.MODE_PRIVATE);
        SharedPreferences ai = context.getSharedPreferences("ai-summaries", Context.MODE_PRIVATE);
        Map<String, ?> original = new HashMap<>(data.notes.getAll());
        Map<String, ?> consent = new HashMap<>(ai.getAll());
        boolean hadTour = data.settings.contains("tourSeen");
        boolean seen = data.settings.getBoolean("tourSeen", false);
        expect(notes.edit().clear().commit(), "empty fictional store");
        expect(data.settings.edit().putBoolean("tourSeen", true).commit(), "start on daily journal");
        try {
            launch();
            if ("spoken-journal".equals(phase)) {
                checkSpokenJournal(context, notes);
                expect(original.equals(data.notes.getAll()) && consent.equals(ai.getAll()), "journal and consent unchanged");
                return;
            }
            JournalData fixture = useTestJournal(context, notes);
            if ("pdf-device-lock".equals(phase)) {
                checkPhysicalPdfLock(context);
                expect(original.equals(data.notes.getAll()) && consent.equals(ai.getAll()), "journal and consent unchanged");
                return;
            }
            if ("search-options".equals(phase) || "search-large".equals(phase)) {
                checkSearchFilters(fixture, LocalDate.now());
                checkSearchPages(fixture, LocalDate.now());
                expect(original.equals(data.notes.getAll()) && consent.equals(ai.getAll()), "notes and consent unchanged");
                return;
            }
            if ("mixed-results".equals(phase) || "mixed-large".equals(phase)) {
                checkMixedResults(fixture);
                expect(original.equals(data.notes.getAll()) && consent.equals(ai.getAll()), "journal and consent unchanged");
                return;
            }
            if ("reader-navigation".equals(phase)) {
                checkReaderNavigation();
                expect(notes.getAll().isEmpty(), "reading creates no entry");
                expect(original.equals(data.notes.getAll()) && consent.equals(ai.getAll()), "journal and consent unchanged");
                return;
            }
            if ("everyday-writing".equals(phase) || "large-writing".equals(phase)) {
                if ("large-writing".equals(phase)) checkLargeJournal();
                checkEverydayWriting(fixture, LocalDate.now());
                expect(original.equals(data.notes.getAll()), "original journal unchanged");
                expect(consent.equals(ai.getAll()), "consent unchanged");
                return;
            }
            if ("large-journal".equals(phase)) checkLargeJournal();
            ui(() -> {
                expect(!named("Empty entry").createAccessibilityNodeInfo().isClickable(), "empty status is passive");
                expect(named("Previous day").isClickable() && named("Next day").isClickable(), "spoken day controls");
                expect(named("Jump to reflection").isFocusable(), "reflection shortcut accepts keyboard focus");
            });
            tap("Menu"); tap("App tour"); awaitControl("Write now"); tap("Write now");
            awaitControl("Finish writing");
            ui(() -> expect(edit("What’s on my mind?").isFocused(), "writing is focused"));
            expect(notes.getAll().isEmpty(), "opening an editor creates no record");
            type("What’s on my mind?", "A fictional first sentence.");
            ui(() -> {
                View saved = named("Saved on this phone");
                expect(!saved.createAccessibilityNodeInfo().isClickable() && !saved.isFocusable(), "saved status is passive");
                expect(!named("Finish writing").isSelected(), "Done is a momentary action");
            });
            tap("Finish writing");
            LocalDate today = LocalDate.now();
            LocalDate earlier = today.minusMonths(3);
            expect(fixture.save(Period.DAY, earlier, new JSONObject().put("body", "Earlier example")), "earlier entry");
            checkCalendarJump("Earlier entry", earlier, "Earlier example");
            checkCalendarJump("Later entry", today, "A fictional first sentence.");
            checkGuidance(fixture, today);
            checkReportControls(today);
            expect(original.equals(data.notes.getAll()), "original journal unchanged");
            expect(consent.equals(ai.getAll()), "consent unchanged");
        } finally {
            if (app != null) ui(() -> app.finish());
            SharedPreferences.Editor settings = data.settings.edit();
            if (hadTour) settings.putBoolean("tourSeen", seen);
            else settings.remove("tourSeen");
            expect(settings.commit(), "restore original tour setting");
        }
    }

    // Fail individual commits in a fictional store. Leave a real draft for a second process.
    private void checkInterruptedWriting(Context context, boolean reopen) throws Exception {
        SharedPreferences store = context.getSharedPreferences("qa-write-interruption", Context.MODE_PRIVATE);
        Map<String, ?> original = new HashMap<>(data.notes.getAll());
        LocalDate day = LocalDate.now(), earlier = day.minusMonths(2);
        String key = Period.DAY.key(day), draft = "draft/" + key;
        String field = "What’s on my mind?", retry = "Save failed. Retry saving";
        String initial = new JSONObject().put("body", "Original sample").toString();
        String neighbour = new JSONObject().put("body", "Other date").toString();
        String latest = "A newer sentence after retry.";
        if (!reopen) {
            expect(store.edit().clear().putString(key, initial).putString(Period.DAY.key(earlier), neighbour)
                .putInt("test-process", android.os.Process.myPid()).commit(), "seed two fictional dates");
        } else {
            int pid = store.getInt("test-process", -1);
            expect(pid > 0 && pid != android.os.Process.myPid(), "new process after interruption");
            expect(latest.equals(new JSONObject(store.getString(draft, "{}")).optString("body")), "draft reached disk");
        }

        boolean[] failed = {false};
        boolean seen = data.settings.getBoolean("tourSeen", false);
        boolean hadTour = data.settings.contains("tourSeen");
        expect(data.settings.edit().putBoolean("tourSeen", true).commit(), "skip tour during save checks");
        try {
            launch();
            JournalData fixture = useTestJournal(context, reopen ? store : failFirstSave(store, draft, failed));
            if (!reopen) {
                tap("Jump to reflection");
                ui(() -> expect(edit(field).requestFocus(), "focus editor"));
                type(field, "First revision");
                expect(failed[0] && initial.equals(store.getString(key, null)), "original survives failed replacement");
                failed[0] = false;
                tap("Finish writing");
                ui(() -> expect(edit(field).isFocused() && named(retry).isClickable(), "failed Done keeps retry"));
                failed[0] = false;
                tap("Next day");
                ui(() -> expect("First revision".contentEquals(edit(field).getText()), "day change blocked"));
                ui(() -> edit(field).clearFocus());
                tap("Menu"); tap("Calendar");
                String caption = "Earlier entry\n" + earlier.format(DateTimeFormatter.ofPattern("d MMM uuuu"));
                awaitControl(caption);
                failed[0] = false;
                tap(caption);
                ui(() -> {
                    View action = named(retry);
                    expect(named(caption) == null && action != null && action.getGlobalVisibleRect(new android.graphics.Rect()),
                        "calendar reveals persistent retry");
                    expect(action.isFocusable() && action.isClickable()
                        && action.getAccessibilityLiveRegion() == View.ACCESSIBILITY_LIVE_REGION_POLITE, "accessible retry");
                    expect("First revision".contentEquals(edit(field).getText()), "calendar leaves editor intact");
                });
                expect(initial.equals(store.getString(key, null)) && store.contains(draft), "old entry and draft intact");
                tap(retry);
                expect(!store.contains(draft) && "First revision".equals(fixture.read(Period.DAY, day).getString("body")),
                    "retry commits to original day");
                awaitControl("Jump to reflection");
                failed[0] = false;
                type(field, latest);
                expect(failed[0] && store.contains(draft), "pending draft before restart");
            } else {
                ui(() -> expect(latest.contentEquals(edit(field).getText()) && named(retry) == null, "draft reopened"));
                expect(!store.contains(draft) && latest.equals(new JSONObject(store.getString(key, "{}")).optString("body")),
                    "recovered final text");
                checkCalendarJump("Earlier entry", earlier, "Other date");
                checkCalendarJump("Later entry", day, latest);
            }
            expect(neighbour.equals(store.getString(Period.DAY.key(earlier), null)), "neighbour preserved");
            expect(original.equals(data.notes.getAll()), "original journal unchanged");
        } finally {
            if (app != null) ui(() -> app.finish());
            SharedPreferences.Editor settings = data.settings.edit();
            if (hadTour) settings.putBoolean("tourSeen", seen);
            else settings.remove("tourSeen");
            expect(settings.commit(), "restore tour preference");
        }
    }

    private void checkCalendarJump(String direction, LocalDate target, String writing) {
        tap("Menu"); tap("Calendar");
        String caption = direction + "\n" + target.format(DateTimeFormatter.ofPattern("d MMM uuuu"));
        awaitControl(caption); tap(caption);
        ui(() -> expect(writing.contentEquals(edit("What’s on my mind?").getText()), "correct entry after gap"));
    }

    // Dispatch through the test window so a covered or off-screen button cannot pass by name alone.
    // Never inject input into another app or change the system keyboard.
    private void touchVisible(String label) {
        awaitControl(label);
        // A minimal scroll can leave a button under the status bar, especially after
        // the keyboard changes the viewport. Centre it inside the padded scroll area.
        boolean[] ready = {false};
        for (int attempt = 0; attempt < 40 && !ready[0]; attempt++) {
            ui(() -> {
                View button = named(label);
                if (button == null || !button.isLaidOut() || button.isLayoutRequested()) return;
                for (android.view.ViewParent parent = button.getParent(); parent instanceof View; parent = parent.getParent()) {
                    if (!(parent instanceof ScrollView)) continue;
                    ScrollView scroll = (ScrollView) parent;
                    int[] at = new int[2], origin = new int[2];
                    button.getLocationInWindow(at);
                    scroll.getLocationInWindow(origin);
                    int top = origin[1] + scroll.getPaddingTop();
                    int bottom = origin[1] + scroll.getHeight() - scroll.getPaddingBottom();
                    if (at[1] < top || at[1] + button.getHeight() > bottom) {
                        scroll.scrollBy(0, at[1] + button.getHeight() / 2 - (top + bottom) / 2);
                        return;
                    }
                    break;
                }
                android.graphics.Rect bounds = new android.graphics.Rect();
                ready[0] = button.getGlobalVisibleRect(bounds) && bounds.height() == button.getHeight()
                    && bounds.width() == button.getWidth();
            });
            if (!ready[0]) SystemClock.sleep(50);
        }
        ui(() -> {
            View button = named(label);
            android.graphics.Rect visible = new android.graphics.Rect();
            expect(ready[0] && button.isEnabled() && button.isClickable() && button.getGlobalVisibleRect(visible)
                && visible.height() == button.getHeight() && visible.width() == button.getWidth(),
                "visible " + label + " " + visible + " vs " + button.getWidth() + "x" + button.getHeight());
            long start = SystemClock.uptimeMillis();
            for (int action : new int[]{android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP}) {
                android.view.MotionEvent event = android.view.MotionEvent.obtain(start, SystemClock.uptimeMillis(),
                    action, visible.exactCenterX(), visible.exactCenterY(), 0);
                event.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
                try { expect(button.getRootView().dispatchTouchEvent(event), "touch handled for " + label); }
                finally { event.recycle(); }
            }
        });
    }

    // Use Android's temporary instrumentation service for this test app only.
    // No speech service is started, and no accessibility setting is written.
    private void checkReaderNavigation() {
        checkHeader();
        ui(() -> expect(app.hasWindowFocus(), "test journal is in front"));
        android.app.UiAutomation reader = getUiAutomation(android.app.UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
        android.accessibilityservice.AccessibilityServiceInfo info = reader.getServiceInfo();
        int flags = info.flags;
        String[] packages = info.packageNames;
        try {
            info.packageNames = new String[]{getTargetContext().getPackageName()};
            info.flags |= android.accessibilityservice.AccessibilityServiceInfo.FLAG_REQUEST_TOUCH_EXPLORATION_MODE;
            reader.setServiceInfo(info);
            android.view.accessibility.AccessibilityManager manager =
                app.getSystemService(android.view.accessibility.AccessibilityManager.class);
            for (int i = 0; i < 60 && !manager.isTouchExplorationEnabled(); i++) SystemClock.sleep(50);
            expect(manager.isTouchExplorationEnabled(), "temporary touch exploration active");
            checkReaderJump("Jump to reflection", "Daily reflection");
            checkReaderJump("Jump to quick log", "🌿 Quick log");
            checkReaderJump("Jump to goals", "🎯 Goals and intentions");
        } finally {
            info.flags = flags;
            info.packageNames = packages;
            reader.setServiceInfo(info);
        }
    }

    // A listening test, separate from the simulated reader. A human or test operator
    // starts TalkBack with the fictional journal in front. Never adjust device settings here.
    private void checkSpokenJournal(Context context, SharedPreferences notes) throws Exception {
        LocalDate day = LocalDate.now();
        boolean[] failed = {false};
        JournalData fixture = useTestJournal(context, failFirstSave(notes, "draft/" + Period.DAY.key(day), failed));
        checkHeader();
        ui(() -> expect(app.hasWindowFocus(), "fictional journal in front"));
        android.view.accessibility.AccessibilityManager manager =
            app.getSystemService(android.view.accessibility.AccessibilityManager.class);
        listeningStep("ready");
        boolean active = false;
        for (int i = 0; i < 180 && !active; i++) {
            active = manager.isTouchExplorationEnabled() && manager.getEnabledAccessibilityServiceList(
                android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_SPOKEN).stream()
                .anyMatch(service -> service.getId().startsWith("com.google.android.marvin.talkback/"));
            if (!active) SystemClock.sleep(200);
        }
        expect(active, "TalkBack enabled for listening");
        // Let the TalkBack startup message finish before testing the first control.
        SystemClock.sleep(10500);
        for (int i = 0; i < 120 && !app.hasWindowFocus(); i++) SystemClock.sleep(200);
        ui(() -> expect(app.hasWindowFocus(), "ready for speech"));
        listeningStep("begin");
        SystemClock.sleep(2000);
        spokenFocus("Menu");
        spokenFocus("Empty entry");
        spokenFocus("Next day");
        spokenFocus("Jump to reflection");
        listeningStep("reflection");
        checkReaderJump("Jump to reflection", "Daily reflection");
        SystemClock.sleep(4000);
        spokenFocus("Free writing");
        listeningStep("save-failure");
        ui(() -> {
            expect(app.hasWindowFocus(), "write only inside test app");
            edit("What’s on my mind?").setText("A short walk.");
        });
        expect(failed[0] && fixture.hasDraft(Period.DAY, day), "fictional save failed");
        SystemClock.sleep(5000);
        String retry = "Save failed. Retry saving";
        spokenFocus(retry);
        ui(() -> expect(Button.class.getName().contentEquals(named(retry).getAccessibilityClassName()), "retry button role"));
        listeningStep("retry");
        ui(() -> expect(named(retry).performAccessibilityAction(
            android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK, null), "retry with reader"));
        expect(!fixture.hasDraft(Period.DAY, day) && "A short walk.".equals(fixture.read(Period.DAY, day).optString("body")),
            "retry kept the correct writing");
        ui(() -> {
            View confirmation = named("Writing saved");
            expect(confirmation != null && confirmation.isShown() && !confirmation.isClickable()
                && confirmation.getAccessibilityLiveRegion() == View.ACCESSIBILITY_LIVE_REGION_POLITE,
                "announce successful retry in place");
        });
        SystemClock.sleep(4500);
        tap("Finish writing");
        awaitControl("Jump to reflection");
        listeningStep("end");
        // Allow the operator to stop a temporary reader before closing the fixture.
        for (int i = 0; i < 50 && manager.isTouchExplorationEnabled(); i++) SystemClock.sleep(200);
    }

    private void spokenFocus(String label) {
        listeningStep(label);
        ui(() -> {
            View target = named(label);
            expect(app.hasWindowFocus() && target != null && target.getGlobalVisibleRect(new android.graphics.Rect()),
                "visible speech target " + label);
            if (!target.isAccessibilityFocused()) target.performAccessibilityAction(
                android.view.accessibility.AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
            expect(target.isAccessibilityFocused(), "reader on " + label);
        });
        SystemClock.sleep(4700);
    }

    private void listeningStep(String step) {
        Bundle progress = new Bundle();
        progress.putString("listening", step);
        sendStatus(1, progress);
    }

    private void checkReaderJump(String shortcut, String heading) {
        ui(() -> {
            View button = named(shortcut);
            expect(app.hasWindowFocus() && button != null && button.isShown(), "visible shortcut " + shortcut);
            expect(button.performAccessibilityAction(
                android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK, null), "reader action " + shortcut);
        });
        ui(() -> {
            View title = named(heading);
            expect(title != null && title.createAccessibilityNodeInfo().isHeading(), "heading role " + heading);
            expect(title.isAccessibilityFocused(), "reader focus " + heading);
            expect(title.getGlobalVisibleRect(new android.graphics.Rect()), "heading in viewport " + heading);
            expect(!edit("What’s on my mind?").isFocused(), "reading does not start editing");
        });
    }

    private void checkEverydayWriting(JournalData fixture, LocalDate today) throws Exception {
        String field = "What’s on my mind?";
        String sentence = "Short walk.\nI felt calmer afterwards.";
        touchVisible("Jump to reflection");
        touchVisible("Prompts");
        awaitControl("Optional reminders. Answer any that help.");
        touchVisible("Free writing");
        expect(!fixture.hasEntry(Period.DAY, today), "browsing creates no day");
        touchVisible("Menu");
        touchVisible("App tour");
        touchVisible("Write now");
        awaitControl("Finish writing");
        ui(() -> {
            EditText editor = edit(field);
            expect(editor.isFocused(), "keyboard target is the journal");
            android.view.inputmethod.EditorInfo info = new android.view.inputmethod.EditorInfo();
            android.view.inputmethod.InputConnection keyboard = editor.onCreateInputConnection(info);
            expect((info.imeOptions & android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0,
                "private keyboard flag");
            expect(keyboard != null && keyboard.setComposingText("Short walk", 1)
                && keyboard.commitText(sentence, 1), "replace composing text");
            keyboard.closeConnection();
            expect(sentence.contentEquals(editor.getText()), "single complete sentence");
            callActivityOnPause(app);
            callActivityOnResume(app);
            expect(sentence.contentEquals(edit(field).getText()), "writing survives pause and resume");
        });
        touchVisible("Finish writing");
        awaitControl("Jump to reflection");
        touchVisible("Next day");
        ui(() -> expect(edit(field).length() == 0, "next day is blank"));
        touchVisible("Previous day");
        ui(() -> expect(sentence.contentEquals(edit(field).getText()), "return to saved writing"));
        touchVisible("Menu");
        touchVisible("App tour");
        touchVisible("Write now");
        awaitControl("Finish writing");
        ui(() -> expect(edit(field).getSelectionStart() == sentence.length()
            && edit(field).getSelectionEnd() == sentence.length(), "resume at end without overwriting"));
        touchVisible("Finish writing");
        expect(sentence.equals(fixture.read(Period.DAY, today).getString("body"))
            && !fixture.hasDraft(Period.DAY, today) && !fixture.hasEntry(Period.DAY, today.plusDays(1)),
            "one saved day and no pending draft");
    }

    // Six days of higher energy after exercise, then six with the reverse.
    // All twelve pairs together have equal medians. Only the local breakdown
    // should reveal the change, and a shorter window should clear it again.
    private void checkMixedResults(JournalData fixture) throws Exception {
        LocalDate first = LocalDate.now().minusDays(12);
        for (int i = 0; i <= 12; i++) {
            JSONObject day = new JSONObject();
            if (i < 12) {
                int exercise = i % 2 == 1 ? 35 : 0;
                day.put("Exercise", new JSONArray().put(new JSONObject().put("value", exercise)));
            }
            if (i > 0) {
                boolean activeYesterday = (i - 1) % 2 == 1;
                int energy = activeYesterday == (i <= 6) ? 8 : 3;
                day.put("Energy", new JSONArray().put(new JSONObject().put("value", energy)));
            }
            expect(fixture.save(Period.DAY, first.plusDays(i), day), "seed changing exercise results");
        }
        String mixed = "Exercise & next-day energy · Mixed results";
        tap("Insights"); awaitControl("Discoveries"); tap("Full history"); tap("Discoveries");
        awaitControl(mixed);
        ui(() -> expect(named("No clear pattern yet") == null, "mixed results are discoverable"));
        tap(mixed); awaitControl("12 of 12 possible pairs");
        awaitControl("Median next-day energy after more exercise was higher in the first half and lower in the second.");
        awaitControl("First half\nLess exercise · 3/10 (3 days)\nMore exercise · 8/10 (3 days)");
        awaitControl("Second half\nLess exercise · 8/10 (3 days)\nMore exercise · 3/10 (3 days)");
        awaitControl("Overall median energy");
        tap("Back"); tap("Back"); tap("Last 7 days only"); tap("Discoveries");
        awaitControl("Lower median energy the day after more exercise");
        ui(() -> expect(named(mixed) == null, "no stale results after shortening the window"));
        tap("Back"); tap("Close");
    }

    private void checkGuidance(JournalData fixture, LocalDate today) throws Exception {
        int[] scores = {3, 4, 9, 6, 7, 8};
        for (int i = 0; i <= 6; i++) {
            JSONObject day = new JSONObject();
            if (i < 6) day.put("Exercise", new JSONArray().put(new JSONObject().put("value", i < 3 ? 0 : 35)));
            if (i > 0) day.put("Energy", new JSONArray().put(new JSONObject().put("value", scores[i-1])));
            expect(fixture.save(Period.DAY, today.plusDays(i-7), day), "next-day example");
        }
        tap("Insights"); awaitControl("Discoveries");
        tap("Last 7 days only"); tap("Discoveries"); awaitControl("Exercise & next-day energy");
        ui(() -> expect(lookup(v -> v instanceof TextView
            && ((TextView)v).getText().toString().contains("1 more pair")) != null, "five pairs need one more"));
        tap("Back"); tap("Full history"); tap("Discoveries");
        awaitControl("Higher median energy the day after more exercise");
        ui(() -> expect(lookup(v -> {
            if (!(v instanceof TextView)) return false;
            String text = ((TextView)v).getText().toString();
            return text.contains("4/10") && text.contains("7/10") && text.contains("overlap");
        }) != null, "group medians and exception"));
        tap("Back"); tap("Close");
    }

    // Android may need a few frames to move input back to the editor after
    // closing a dialog. Never send Back until the intended window owns focus.
    private void awaitWindowFocus(View target) {
        boolean[] ready = {false};
        for (int i = 0; i < 60 && !ready[0]; i++) {
            ui(() -> ready[0] = target.isAttachedToWindow() && target.isShown() && target.hasWindowFocus());
            if (!ready[0]) SystemClock.sleep(50);
        }
        expect(ready[0], "expected test window visible and focused");
    }

    private void checkAccessTimerReturn() {
        View[] window = new View[1];
        TextView[] timer = new TextView[1];
        ui(() -> {
            window[0] = named("Stop access").getRootView();
            timer[0] = (TextView) find(window[0], v -> v instanceof TextView &&
                ((TextView)v).getText().toString().startsWith("Time left to open the PDF: "));
            expect(timer[0] != null, "timer in the access window");
        });
        awaitWindowFocus(window[0]);
        String[] before = new String[1];
        long deadline = SystemClock.elapsedRealtime() + PatientPdf.remainingMillis();
        // Reproduce the visibility transition of a hidden dialog in the
        // fictional app without locking the device or changing its credentials.
        ui(() -> {
            before[0] = timer[0].getText().toString();
            window[0].setVisibility(View.GONE);
        });
        try {
            SystemClock.sleep(1250); // Span a full one-second countdown interval.
        } finally {
            ui(() -> window[0].setVisibility(View.VISIBLE));
        }
        awaitWindowFocus(window[0]);
        ui(() -> {
            expect(!before[0].contentEquals(timer[0].getText()), "time refreshed after hidden interval");
            expect(named("Stop access").isEnabled(), "can still withdraw");
        });
        long after = SystemClock.elapsedRealtime() + PatientPdf.remainingMillis();
        expect(Math.abs(deadline - after) < 100, "return never restarts five minutes");
    }

    private void checkUnsavedCopy() {
        // A changed name alone matters. Undoing all changes should remove the prompt.
        String[] initial = new String[2];
        ui(() -> {
            initial[0] = edit("Summary to share").getText().toString();
            initial[1] = edit("Private draft name").getText().toString();
        });
        type("Private draft name", "Private fictional label");
        tap("Cancel"); awaitControl("Discard changes?");
        tap("Keep editing");
        ui(() -> expect("Private fictional label".contentEquals(edit("Private draft name").getText()),
            "keep private label after cancelling discard"));
        type("Private draft name", initial[1]);
        type("Summary to share", "Example");
        awaitControl("7 / 25000 characters");
        View[] editor = new View[1];
        ui(() -> editor[0] = edit("Summary to share"));
        awaitWindowFocus(editor[0]);
        sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK);
        awaitControl("Discard changes?");
        ui(() -> {
            View question = named("Keep editing").getRootView();
            expect(find(question, v -> v instanceof TextView
                && ((TextView)v).getText().toString().contains("Example")) == null, "confirmation hides report");
        });
        tap("Keep editing");
        ui(() -> expect("Example".contentEquals(edit("Summary to share").getText()), "keep edits after Back"));
        type("Summary to share", initial[0]);
        tap("Cancel");
        ui(() -> expect(named("Discard changes?") == null && named("Summary to share") == null,
            "fully reverted copy closes immediately"));
        tap("Review report"); awaitControl("Summary to share");
        type("Summary to share", "Fictional revision");
        tap("Cancel"); awaitControl("Discard changes?"); tap("Discard");
        ui(() -> expect(named("Summary to share") == null && named("Review report") != null,
            "discard closes only the copy"));
    }

    private void expectPdfError(String fieldName, String reason) {
        boolean[] visible = {false};
        for (int attempt = 0; attempt < 35 && !visible[0]; attempt++) {
            ui(() -> {
                EditText field = edit(fieldName);
                android.graphics.Rect area = new android.graphics.Rect();
                visible[0] = field != null && field.hasFocus() && field.getError() != null
                    && field.getError().toString().contains(reason)
                    && field.getGlobalVisibleRect(area) && area.height() == field.getHeight();
            });
            if (!visible[0]) SystemClock.sleep(60);
        }
        expect(visible[0], "visible, focused correction for " + fieldName + " (" + reason + ")");
    }

    private void checkPdfCorrections() {
        tap("Share PDF"); awaitControl("Sharing and access details");
        tap("Sharing and access details"); awaitControl("Hide sharing details");
        tap("Hide sharing details");
        ui(() -> expect(!checked("I choose to give my practitioner a copy that they can keep."),
            "reading instructions does not approve sharing"));
        tap("Cancel");
        tap("Save password-protected PDF"); awaitControl("PDF password");
        tap("Choose location"); expectPdfError("PDF password", "Enter a password");
        type("PDF password", "Short"); tap("Choose location"); expectPdfError("PDF password", "12 characters");
        type("PDF password", "Fictional entryé"); tap("Choose location"); expectPdfError("PDF password", "English letters");
        type("PDF password", "Fictional PDF check");
        tap("Choose location"); expectPdfError("Repeat PDF password", "Repeat the PDF password");
        type("Repeat PDF password", "Different test entry");
        tap("Choose location"); expectPdfError("Repeat PDF password", "do not match");
        ui(() -> expect("Fictional PDF check".contentEquals(edit("PDF password").getText()),
            "correct first entry preserved"));
        tap("Cancel");
    }

    private void checkReportControls(LocalDate today) {
        tap("Menu"); tap("Prepare for appointment");
        type("Practitioner type", "GP"); type("Visit purpose", "Example"); type("My priorities", "Routine");
        for (int days : new int[]{90, 30, 7}) {
            tap(days + " days");
            awaitControl("From: " + today.minusDays(days - 1));
        }
        tap("Include Sleep"); tap("Include Exercise"); tap("Clear selected trackers (2)");
        ui(() -> expect(!((CheckBox) named("Include Sleep")).isChecked()
            && !((CheckBox) named("Include Exercise")).isChecked(), "cleared both trackers"));
        tap("Include Exercise"); tap("Review report"); awaitControl("Summary to share");
        tap("Preview dated evidence"); awaitControl("Selected · 5 of 7 days logged");
        ui(() -> {
            // The underlying appointment form still lists every selectable tracker.
            // Inspect only the open evidence dialog, including its dated rows.
            View preview = named("Selected · 5 of 7 days logged").getRootView();
            expect(preview != named("Include Sleep").getRootView(), "preview is a separate window");
            expect(find(preview, v -> v instanceof TextView &&
                "Exercise".contentEquals(((TextView)v).getText())) != null, "selected tracker in chart");
            expect(find(preview, v -> v instanceof TextView &&
                ((TextView)v).getText().toString().contains("Sleep")) == null, "omitted tracker absent from preview");
            String copy = edit("Summary to share").getText().toString();
            expect(copy.contains("Exercise") && !copy.contains("Sleep"), "only selected tracker in report");
        });
        tap("Close");
        checkPdfCorrections();
        checkUnsavedCopy();
        tap("Cancel");
    }

    // Simulate another writer while the fictional report is being reviewed.
    // Restore the fixture only after proving the stale editor cannot overwrite it.
    private void checkChangedDraft(SharedPreferences store, ReportDraft original) {
        String saved = store.getString(original.key, null);
        String newer = original.edit("A later fictional revision").json();
        String revision = "My unfinished edits";
        type("Summary to share", revision);
        checkPdfPause(revision, null);
        tap("Share PDF"); awaitControl("PDF password");
        expect(store.edit().putString(original.key, newer).commit(), "change source during password entry");
        tap("I choose to give my practitioner a copy that they can keep.");
        tap("Choose recipient");
        ui(() -> expect(named("PDF password") == null, "changed source closes the password form"));

        for (String action : new String[]{"Share PDF", "Save password-protected PDF", "Save draft"}) {
            tap(action);
            ui(() -> {
                EditText copy = edit("Summary to share");
                expect(named("PDF password") == null, "skip password for a changed draft");
                expect(copy != null && revision.contentEquals(copy.getText()), "keep unfinished changes");
                expect(copy.getError() != null, "explain why the draft cannot be used");
            });
            expect(newer.equals(store.getString(original.key, null)), "preserve newer copy");
        }
        expect(store.edit().remove(original.key).commit(), "remove fictional source");
        tap("Save password-protected PDF"); tap("Share PDF");
        ui(() -> expect(named("PDF password") == null && revision.contentEquals(edit("Summary to share").getText()),
            "removed source cannot start either export"));
        expect(!store.contains(original.key), "no automatic recreation");
        expect(store.edit().putString(original.key, saved).commit(), "restore only the fictional draft");
        type("Summary to share", original.text);
    }

    private void appointment(Context c) throws Exception {
        SharedPreferences notes=c.getSharedPreferences("qa-visit-032",Context.MODE_PRIVATE);
        expect(notes.edit().clear().commit(),"isolate appointment");
        launch();
        try {
            JournalData journal=useTestJournal(c,notes);
            LocalDate today=LocalDate.now();
            for(int i:new int[]{0,2,3,5}) {
                JSONObject day=new JSONObject().put("body","Private writing")
                    .put("Sleep",new JSONArray().put(new JSONObject().put("value",i<3?8:6).put("note","Private note")))
                    .put("Exercise",new JSONArray().put(new JSONObject().put("value",0)));
                expect(journal.save(Period.DAY,today.minusDays(i),day),"seed visit");
            }
            Map<String,?> before=new HashMap<>(notes.getAll());
            tap("Menu"); tap("Prepare for appointment");
            type("Practitioner type","GP"); type("Visit purpose","Review rest"); type("My priorities","Morning fatigue");
            tap("Include Sleep"); searchDate("Previous visit",today.minusDays(3));
            renderFixture("visit","Review report"); tap("Review report");
            awaitControl("Summary to share");
            ui(()->{
                EditText field=edit("Summary to share"); String text=field.getText().toString();
                expect(!field.isSaveEnabled() && text.contains("GP") && text.contains("Morning fatigue") && text.contains("Review rest"),"patient priorities");
                expect(text.contains("8 hours") && text.contains("6 hours") && text.contains("2/3") && !text.contains("Exercise") && !text.contains("Private"),"equal windows, gaps and scope");
            });
            renderFixture("report","Share PDF"); type("Summary to share","Discard me"); tap("Cancel"); tap("Discard"); tap("Cancel");
            tap("Menu"); tap("Prepare for appointment"); type("Practitioner type","Physio"); type("Visit purpose","Walks"); type("My priorities","Pacing");
            tap("Include Exercise"); tap("Review report"); awaitControl("Summary to share");
            ui(()->{
                String text=edit("Summary to share").getText().toString();
                expect(text.contains("Physio") && text.contains("0 min") && text.contains("4/30") && !text.contains("Before")
                    && !text.contains("Morning fatigue") && !text.contains("Sleep") && !text.contains("Discard me"),"fresh report without baseline");
            });
            checkEditedExport();
            expect(before.equals(notes.getAll()),"reports leave journal untouched");
            tap("Menu"); tap("Prepare for appointment"); type("Practitioner type","GP draft"); type("Visit purpose","Review rest"); type("My priorities","Fictional priority");
            tap("Include Sleep"); tap("Review report"); awaitControl("Summary to share");
            tap("Preview dated evidence"); awaitControl("Dated evidence"); tap("Close");
            type("Summary to share","GP snapshot");
            ui(() -> {
                EditText field = edit("Summary to share");
                String tooLong = new String(new char[ReportDraft.MAX_TEXT + 1]).replace((char)0, 'x');
                field.getText().replace(0, 2, tooLong);
                expect("GP snapshot".contentEquals(field.getText()), "oversized paste keeps selected text");
            });
            ui(() -> expect(edit("Summary to share").getError() != null, "oversized paste explained"));
            tap("Show on this phone"); awaitControl("End review");
            ui(() -> {
                View window = named("End review").getRootView();
                View report = find(window, v -> v instanceof TextView
                    && "GP snapshot".contentEquals(((TextView)v).getText()));
                expect(report != null, "review shows the edited report");
                expect(find(window, v -> v instanceof EditText) == null, "no editor in reading window");
            });
            tap("End review"); tap("Save draft");
            tap("Menu"); tap("Prepare for appointment"); type("Practitioner type","Psychologist draft"); type("Visit purpose","Review mood"); type("My priorities","Fictional priority");
            tap("Include Exercise"); tap("Review report"); type("Summary to share","Psychologist snapshot"); tap("Save draft");
            Map<String, String> reportKeys=new HashMap<>();
            for(Map.Entry<String,?> entry:notes.getAll().entrySet()) {
                if(entry.getKey().startsWith(ReportDraft.PREFIX)) {
                    ReportDraft draft=ReportDraft.read(entry.getKey(),(String)entry.getValue());
                    reportKeys.put(draft.title,draft.key);
                }
            }
            expect(reportKeys.size()==2,"two independent drafts");
            // Simulate another write while the old list is still on screen.
            tap("Menu"); tap("Report drafts");
            String key = reportKeys.get("GP draft");
            ReportDraft old = ReportDraft.read(key, notes.getString(key, ""));
            String newer = old.edit("Newer fictional copy").json();
            expect(notes.edit().putString(key, newer).commit(), "simulate changed snapshot");
            tap("Open GP draft");
            ui(() -> expect(named("Summary to share") == null && named("Close") != null,
                "stale selection cannot open an editor"));
            expect(newer.equals(notes.getString(key, null)), "preserve concurrent edit");
            tap("Close");
            tap("Menu"); tap("Report drafts"); tap("Open GP draft");
            // A changed source must also block export after the editor is open.
            expect(notes.edit().remove(key).commit(), "simulate draft removal");
            tap("Save draft");
            ui(() -> expect(edit("Summary to share").getError() != null, "explain stale save"));
            expect(!notes.contains(key), "an old save cannot recreate the removed draft");
            tap("Show on this phone");
            ui(() -> expect(named("End review") == null, "removed draft blocked from review"));
            tap("Share PDF");
            ui(() -> expect(named("PDF password") == null, "removed draft blocked before password"));
            expect(notes.edit().putString(key, newer).commit(), "restore fictional selection");
            type("Private draft name","   "); tap("Save draft");
            ui(() -> expect(edit("Private draft name").getError() != null, "blank name refused"));
            expect(newer.equals(notes.getString(key, null)), "invalid rename keeps saved copy");
            type("Private draft name","GP follow-up");
            type("Summary to share","Updated GP snapshot"); tap("Save draft");
            expect(ReportDraft.read(reportKeys.get("GP draft"),notes.getString(reportKeys.get("GP draft"),"")).text.equals("Updated GP snapshot"),"saved report updated");
            expect(ReportDraft.read(reportKeys.get("Psychologist draft"),notes.getString(reportKeys.get("Psychologist draft"),"")).text.equals("Psychologist snapshot"),"other draft unchanged");
            for(Map.Entry<String,?> entry:before.entrySet()) expect(entry.getValue().equals(notes.getAll().get(entry.getKey())),"journal entries unmodified");
            SharedPreferences emptySettings=c.getSharedPreferences("qa-report-settings",Context.MODE_PRIVATE);
            SharedPreferences emptyAi=c.getSharedPreferences("qa-report-ai",Context.MODE_PRIVATE);
            SharedPreferences restored=c.getSharedPreferences("qa-report-restored",Context.MODE_PRIVATE);
            expect(emptySettings.edit().clear().commit() && emptyAi.edit().clear().commit() && restored.edit().clear().commit(),"isolate report backup");
            JournalBackup.decode(JournalBackup.capture(notes,emptySettings,emptyAi).bytes()).restore(restored,emptySettings,emptyAi);
            expect(restored.getAll().equals(notes.getAll()),"report drafts round-trip with journal backup payload");
            if (PLAY_QA.equals(c.getPackageName()) || PERSONAL_QA.equals(c.getPackageName())) {
                expect(emptySettings.edit().putInt("draft-process", android.os.Process.myPid()).commit(),
                    "remember process for restart check");
            }
            tap("Menu"); tap("Report drafts"); tap("Delete GP follow-up"); tap("Delete");
            expect(!notes.contains(reportKeys.get("GP draft")) && notes.contains(reportKeys.get("Psychologist draft")),"delete one draft only");
            tap("Close");
        } finally { if(app!=null) ui(()->app.finish()); }
    }

    private void milestones(Context c) throws Exception {
        SharedPreferences store=c.getSharedPreferences("qa-milestone-29",Context.MODE_PRIVATE);
        expect(store.edit().clear().commit(),"isolate event fixture");
        LocalDate day=LocalDate.of(2024,2,29);
        launch();
        try {
            JournalData journal=useTestJournal(c,store);
            expect(journal.save(Period.DAY,day,new JSONObject().put("body","Keep this writing")),"seed writing");
            tap("Menu"); tap("Milestones"); awaitControl("Add milestone");
            expect(store.getAll().size()==1,"browsing does not write");
            tap("Add milestone"); searchDate("Milestone date",day);
            type("Milestone title","Moved house"); type("Optional note","Fictional garden"); tap("Save");
            awaitControl("Moved house");
            JSONObject saved=journal.read(Period.DAY,day);
            expect(saved.getString("body").equals("Keep this writing") && saved.getJSONArray("milestones").length()==1,"saved on leap day beside writing");
            tap("Close"); tap("Menu"); tap("Milestones"); awaitControl("Moved house");
            tap("Moved house"); awaitControl("Fictional garden"); tap("Open day");
            awaitControl("Keep this writing"); awaitControl("★  Moved house");
            for (int i=-7;i<=7;i++) {
                JSONObject record=journal.read(Period.DAY,day.plusDays(i));
                if (i!=2) record.put("Sleep",new JSONArray().put(new JSONObject().put("value",i==0?18:i<0?6:8)));
                if (i<=1) record.put("Exercise",new JSONArray().put(new JSONObject().put("value",i<0?0:20)));
                expect(journal.save(Period.DAY,day.plusDays(i),record),"seed timeline including missing days and zero");
            }
            Map<String,?> before=new HashMap<>(store.getAll());
            tap("★  Moved house");
            awaitControl("Before & after"); awaitControl("6 hours"); awaitControl("8 hours");
            awaitControl("6 of 7 days logged");
            renderFixture("milestone-detail","Before & after");
            ui(()->((Spinner)named("Milestone tracker")).setSelection(3));
            awaitControl("0 min"); awaitControl("1 of 7 days logged"); awaitControl("Too few logged days to compare");
            tap("30 days"); awaitControl("7 of 30 days logged");
            tap("Back"); tap("Menu"); tap("Calendar");
            awaitControl(calendarLabel(day,true)+", milestone");
            tap(calendarLabel(day,true)+", milestone");
            expect(before.equals(store.getAll()),"comparison and browsing do not write");
            expect(!AiSummarySource.create(journal, day, true,true,true).prompt.contains("Fictional garden"),"no milestone note in AI preview");
            SharedPreferences blank=c.getSharedPreferences("qa-blank-milestones",Context.MODE_PRIVATE);
            SharedPreferences recovered=c.getSharedPreferences("qa-restored-milestones",Context.MODE_PRIVATE);
            expect(blank.edit().clear().commit() && recovered.edit().clear().commit(),"isolated recovery");
            JournalBackup.decode(JournalBackup.capture(store,blank,blank).bytes()).restore(recovered,blank,blank);
            expect(recovered.getString(Period.DAY.key(day),"").contains("Fictional garden"),"milestone survives backup round trip");
            tap("Menu"); tap("Search"); type("Search journal","fictional garden"); tap("Find"); awaitControl("1 entry"); tap("Close");
            tap("Menu"); tap("Milestones"); awaitControl("Moved house");
            renderFixture("milestone-list","Add milestone");
            tap("Moved house"); tap("Edit milestone"); type("Milestone title","New home"); tap("Save"); awaitControl("New home");
            tap("Add milestone"); type("Milestone title","Second event"); tap("Save"); awaitControl("Second event");
            expect(journal.read(Period.DAY,day).getJSONArray("milestones").length()==2,"two milestones on one day");
            tap("Second event"); tap("Remove milestone"); tap("Cancel");
            expect(journal.read(Period.DAY,day).getJSONArray("milestones").length()==2,"cancel keeps events");
            tap("Remove milestone"); tap("Remove"); awaitControl("New home");
            JSONObject kept=journal.read(Period.DAY,day);
            expect(kept.getJSONArray("milestones").length()==1 && kept.getString("body").equals("Keep this writing") && kept.has("Sleep"),"remove leaves other events and logs alone");
            tap("Close"); awaitControl("★  New home");

        } finally { ui(()->app.finish()); }
    }

    private void checkSearchFilters(JournalData journal, LocalDate today) throws Exception {
        // Include both boundaries plus a weekly review that starts before today.
        for (int days : new int[]{0, 6, 7, 29, 30}) {
            expect(journal.save(Period.DAY, today.minusDays(days),
                new JSONObject().put("body", "Garden walk " + days)), "seed dated search");
        }
        expect(journal.save(Period.WEEK, today, new JSONObject().put("body", "Garden weekly")), "seed review");
        Map<String, ?> before = new HashMap<>(journal.notes.getAll());
        tap("Menu"); tap("Search"); awaitControl("Find");
        ui(() -> expect(named("Clear filters") == null, "initially unrestricted"));
        type("Search journal", "Garden");
        tap("Dates"); tap("Last 7 days");
        java.time.format.DateTimeFormatter format = DateTimeFormatter.ofPattern("d MMM uuuu");
        String week = today.minusDays(6).format(format) + " to " + today.format(format);
        awaitControl(week);
        ui(() -> expect(named("Garden walk 0") == null, "no search before Find"));
        tap("Find"); awaitControl("3 entries");
        ui(() -> {
            expect(named("Garden weekly") != null && named("Garden walk 6") != null
                && named("Garden walk 7") == null, "inclusive week and overlapping review");
            TextView summary = (TextView) named(week);
            expect(summary.getLayout() != null && summary.getLayout().getHeight() <= summary.getHeight(),
                "full date range fits");
        });
        ui(() -> ((Spinner) named("Entry type")).setSelection(1));
        awaitControl("2 entries");
        tap("Dates"); tap("Last 30 days"); awaitControl("4 entries");
        ui(() -> expect(named("Garden walk 29") != null && named("Garden walk 30") == null
            && named("Garden weekly") == null, "month preset retains daily filter"));
        tap("Clear filters"); awaitControl("6 entries");
        ui(() -> expect(named("Clear filters") == null && "Garden".contentEquals(edit("Search journal").getText()),
            "reset dates and type without losing words"));
        tap("Dates"); searchDate("From date", today); tap("Hide dates");
        awaitControl("From " + today.format(format)); awaitControl("2 entries");
        tap("Dates"); searchDate("To date", today); tap("Hide dates");
        awaitControl("On " + today.format(format));
        tap("Clear filters"); awaitControl("6 entries");
        tap("Dates"); searchDate("To date", today.minusDays(30)); tap("Hide dates");
        awaitControl("Through " + today.minusDays(30).format(format)); awaitControl("1 entry");
        tap("Dates"); searchDate("From date", today); awaitControl("From must be on or before To.");
        ui(() -> expect(named("Garden walk 30") == null, "invalid dates hide stale matches"));
        tap("Clear dates"); awaitControl("6 entries");
        tap("Hide dates"); tap("Close");
        tap("Menu"); tap("Search"); awaitControl("Find");
        ui(() -> expect(edit("Search journal").length() == 0 && named("Clear filters") == null
            && named("Garden walk 0") == null, "reopening search is private"));
        tap("Close");
        expect(before.equals(journal.notes.getAll()), "search never rewrites journal entries");
    }

    // Exercise the bottom controls after a long scroll, including a short final page.
    private void checkSearchPages(JournalData journal, LocalDate today) throws Exception {
        for (int i = 0; i < 43; i++) {
            expect(journal.save(Period.DAY, today.minusDays(i),
                new JSONObject().put("body", "Trail marker " + i)), "seed paged journal");
        }
        Map<String, ?> before = new HashMap<>(journal.notes.getAll());
        tap("Menu"); tap("Search"); awaitControl("Find");
        type("Search journal", "Trail"); tap("Find");
        awaitControl("Results 1–20 of 43");
        ui(() -> expect(!named("Previous results, start of page").isEnabled()
            && !named("Previous results, end of page").isEnabled() && named("Trail marker 20") == null,
            "first page has no earlier results"));
        turnSearchPage("Next results, end of page", "Results 21–40 of 43", 20, 39);
        turnSearchPage("Next results, start of page", "Results 41–43 of 43", 40, 42);
        ui(() -> expect(!named("Next results, start of page").isEnabled()
            && !named("Next results, end of page").isEnabled(), "last page cannot advance"));
        turnSearchPage("Previous results, end of page", "Results 21–40 of 43", 20, 39);
        turnSearchPage("Previous results, start of page", "Results 1–20 of 43", 0, 19);
        type("Search journal", "Trail marker 42");
        ui(() -> expect(named("Next results, end of page") == null, "editing clears old pages"));
        tap("Find"); awaitControl("1 entry");
        ui(() -> expect(named("Trail marker 42") != null && named("Previous results, start of page") == null,
            "single match needs no pages"));
        tap("Close");
        expect(before.equals(journal.notes.getAll()), "turning pages preserves all entries");
    }

    private void turnSearchPage(String control, String range, int first, int last) {
        ui(() -> {
            TextView button = (TextView) named(control);
            expect(button != null && button.getHeight() >= Math.round(48 * button.getResources().getDisplayMetrics().density),
                "large enough to tap " + control);
            button.requestRectangleOnScreen(new android.graphics.Rect(0, 0, button.getWidth(), button.getHeight()), true);
        });
        waitForIdleSync();
        ui(() -> {
            TextView button = (TextView) named(control);
            android.graphics.Rect visible = new android.graphics.Rect();
            expect(button.getLocalVisibleRect(visible) && visible.height() == button.getHeight()
                && button.getLayout().getHeight() <= button.getHeight(), "fully visible " + control);
        });
        tap(control);
        awaitControl(range);
        waitForIdleSync();
        ui(() -> {
            View heading = named(range);
            android.graphics.Rect visible = new android.graphics.Rect();
            expect(heading.isFocused() && heading.getLocalVisibleRect(visible)
                && visible.height() == heading.getHeight(), "focus and scroll to " + range);
            expect(named("Trail marker " + first) != null && named("Trail marker " + last) != null
                && named("Trail marker " + (first - 1)) == null && named("Trail marker " + (last + 1)) == null,
                "correct boundaries for " + range);
        });
    }

    private void searchFilters(Context c) throws Exception {
        SharedPreferences store=c.getSharedPreferences("qa-search-filters-v28",Context.MODE_PRIVATE);
        expect(store.edit().clear().commit(),"reset only filter fixture");
        LocalDate day=LocalDate.of(2027,1,1);
        launch();
        try {
            JournalData journal=useTestJournal(c,store);
            for(int i=0;i<23;i++) {
                expect(journal.save(Period.DAY,day.minusDays(i),new JSONObject().put("body","Walk [a+b] "+i)),"seed paged history");
            }
            expect(journal.save(Period.WEEK,day.minusDays(1),new JSONObject().put("body","Walk through New Year")),"seed cross-year week");
            expect(journal.save(Period.MONTH,day,new JSONObject().put("body","Walk older copy")),"saved copy");
            expect(store.edit().putString("draft/"+Period.MONTH.key(day),new JSONObject().put("differences","Fresh draft").toString())
                .putString("draft/"+Period.QUARTER.key(day),"{broken").commit(),"draft priority and broken draft");
            expect(journal.save(Period.DAY,day.plusDays(2),new JSONObject()
                .put("tasks",new JSONArray().put(new JSONObject().put("text","Buy oranges").put("id","not-searchable")))
                .put("Food",new JSONArray().put(new JSONObject().put("value","Lentil soup")))
                .put("social",new JSONObject().put("yes",true).put("who","Fictional friend"))),"prepare log text");
            Map<String,?> before=new HashMap<>(store.getAll());
            tap("Menu"); tap("Search");
            ui(()->expect(named("Entry type") instanceof Spinner && named("Dates")!=null,"type and date controls"));
            tap("Find"); awaitControl("Enter a word or phrase.");
            type("Search journal","walk"); tap("Find"); awaitControl("24 entries");
            ui(()->expect(named("1 entry couldn’t be read.")!=null && named("Walk older copy")==null,"report unreadable, ignore stale save"));
            tap("Next"); awaitControl("Walk [a+b] 22"); tap("Previous"); awaitControl("Walk [a+b] 0");
            ui(()->((Spinner)named("Entry type")).setSelection(1)); awaitControl("23 entries");
            tap("Dates"); searchDate("From date",day); searchDate("To date",day);
            awaitControl("1 entry"); awaitControl("Walk [a+b] 0");
            ui(()->expect(named("1 entry couldn’t be read.")==null && named("Walk [a+b] 1")==null,"inclusive exact day and type filter"));
            ui(()->((Spinner)named("Entry type")).setSelection(0)); awaitControl("2 entries");
            awaitControl("Walk through New Year"); renderFixture("search-dates","Find");
            searchDate("From date, " + day.format(DateTimeFormatter.ofPattern("d MMM uuuu")),day.plusDays(1)); awaitControl("From must be on or before To.");
            tap("Clear dates"); awaitControl("24 entries");
            type("Search journal","[a+b]"); tap("Find"); awaitControl("23 entries");
            for(String term:new String[]{"Fresh draft","oranges","Lentil","friend"}) {
                type("Search journal",term); tap("Find"); awaitControl("1 entry");
            }
            type("Search journal","not-searchable"); tap("Find"); awaitControl("No matching entries");
            type("Search journal","Walk"); tap("Find"); type("Search journal","unrelated");
            SystemClock.sleep(250);
            ui(()->expect(named("24 entries")==null && named("Walk [a+b] 0")==null,"no stale matches after editing"));
            tap("Close"); tap("Menu"); tap("Search");
            ui(()->expect(edit("Search journal").length()==0 && !edit("Search journal").isSaveEnabled(),"no recent search retained"));
            renderFixture("search-blank","Find"); tap("Close");
            expect(before.equals(store.getAll()),"filtering preserves drafts, blanks, damaged entries and all saves");
        } finally { ui(()->app.finish()); }
    }

    private void journalSearch(Context c) throws Exception {
        SharedPreferences store=c.getSharedPreferences("qa-search-v28",Context.MODE_PRIVATE);
        expect(store.edit().clear().commit(),"reset isolated search fixture");
        LocalDate day=LocalDate.of(2024,2,29);
        launch();
        try {
            JournalData journal=useTestJournal(c,store);
            for (Period p:Period.values()) {
                JSONObject record=new JSONObject().put("body",p==Period.WEEK ? "Different reflection" : "Less fatigue after a walk. "+p.label);
                if (p==Period.WEEK) record.put("plan","Allow time for fatigue after a walk.");
                expect(journal.save(p,day,record),"prepare "+p.label);
            }
            Map<String,?> before=new HashMap<>(store.getAll());
            tap("Menu"); tap("Search");
            ui(()->expect(edit("Search journal")!=null && named("Less fatigue after a walk. Daily")==null,"no extracts before a search"));
            type("Search journal","  FATIGUE  "); tap("Find"); awaitControl("5 entries");
            ui(()->{
                View first=named("Daily · 29 Feb 2024");
                expect(first!=null && first.getGlobalVisibleRect(new android.graphics.Rect()),"daily result visible");
                View excerpt=named("Less fatigue after a walk. Daily");
                expect(excerpt instanceof TextView,"show matching passage");
                CharSequence text=((TextView)excerpt).getText();
                expect(text instanceof android.text.Spanned && ((android.text.Spanned)text).getSpans(5,12,
                    android.text.style.BackgroundColorSpan.class).length>0,"highlight matched text");
                for(Period p:new Period[]{Period.WEEK,Period.MONTH,Period.QUARTER,Period.YEAR})
                    expect(named(p.label+" · "+p.title(day))!=null,"labelled hit for "+p.label);
            });
            renderFixture("search-hits","Find");
            tap("Weekly · "+Period.WEEK.title(day));
            ui(()->{
                EditText plan=edit("What will I put into practice next week?");
                expect(plan!=null && plan.getText().toString().contains("fatigue") && plan.getGlobalVisibleRect(new android.graphics.Rect()),
                    "opens matching prompt even when free writing exists");
            });
            expect(before.equals(store.getAll()),"search and opening saved match are read-only");
            SharedPreferences.Editor seed=store.edit();
            String sample=new JSONObject().put("body","Synthetic walking record").toString();
            for(int i=1;i<=1500;i++) seed.putString(Period.DAY.key(day.minusDays(i)),sample);
            expect(seed.commit(),"prepare multi-year synthetic history");
            tap("Menu"); tap("Search"); type("Search journal","walking"); tap("Find"); awaitControl("1500 entries");
            SharedPreferences privacy=c.getSharedPreferences("privacy",Context.MODE_PRIVATE);
            expect(!privacy.getBoolean("locked",false),"unlocked QA profile");
            boolean existing=privacy.contains("locked");
            try {
                ui(()->{
                    View root=edit("Search journal").getRootView();
                    WindowManager.LayoutParams params=(WindowManager.LayoutParams)root.getLayoutParams();
                    expect((params.flags & WindowManager.LayoutParams.FLAG_SECURE)!=0,"secure search window");
                    expect(privacy.edit().putBoolean("locked",true).commit(),"set sandbox lock");
                    callActivityOnStop(app);
                });
                ui(()->{
                    expect(named("Unlock Enchiridion")!=null && named("Synthetic walking record")==null
                        && edit("Search journal")==null,"search not visible while locked");
                    fixtureUnlock(Activity.RESULT_OK);
                });
                ui(()->expect(named("Menu")!=null && named("1500 entries")==null,"unlock does not reopen private results"));
            } finally {
                if(existing) privacy.edit().putBoolean("locked",false).commit(); else privacy.edit().remove("locked").commit();
            }
        } finally { ui(()->app.finish()); }
    }

    private void calendarPeriods(Context c) throws Exception {
        SharedPreferences store=c.getSharedPreferences("qa-calendar-periods-v27",Context.MODE_PRIVATE);
        expect(store.edit().clear().commit(),"reset only the calendar fixture");
        LocalDate jan=LocalDate.of(2027,1,1), dec=jan.minusDays(1);
        launch();
        try {
            JournalData test=useTestJournal(c,store);
            for(Period kind:Period.values()) {
                LocalDate anchor=kind==Period.WEEK ? dec : jan;
                expect(test.save(kind,anchor,new JSONObject().put("body","Synthetic "+kind.label)),"seed "+kind.label);
            }
            expect(test.save(Period.MONTH,jan.plusMonths(1),new JSONObject().put("body","  ")),"seed erased month");
            expect(store.edit().putString("draft/"+Period.MONTH.key(jan.plusMonths(2)),
                new JSONObject().put("monthReview","Draft sample").toString()).commit(),"seed prompt-only draft");
            Map<String,?> before=new HashMap<>(store.getAll());
            tap("Menu"); tap("Calendar"); tap("Jump to date");
            ui(()->((DatePicker)lookup(v->v instanceof DatePicker)).updateDate(2027,0,1));
            tap("Open day"); tap("Menu"); tap("Calendar");
            checkCalendarCell(jan,true); checkCalendarCell(jan.plusDays(1),false);
            visibleCalendarDates(jan,jan);
            for(Period kind:new Period[]{Period.WEEK,Period.MONTH,Period.QUARTER,Period.YEAR}) {
                ui(()->{
                    View v=named(reviewLabel(kind,jan,true));
                    expect(v instanceof Button && ((Button)v).getText().toString().contains("•"),"distinct saved "+kind.label+" marker");
                    android.graphics.Rect bounds=new android.graphics.Rect();
                    expect(v.getGlobalVisibleRect(bounds) && bounds.height()==v.getHeight(),"entire "+kind.label+" shortcut visible");
                    expect(named("Synthetic "+kind.label)==null,"no review text in calendar");
                });
            }
            ui(()->expect(named(reviewLabel(Period.WEEK,jan.plusWeeks(1),false))!=null,"another week remains empty"));
            renderFixture("calendar-all","Next month");
            tap("Previous month");
            visibleCalendarDates(dec,null);
            renderFixture("calendar-partial","Next month");
            ui(()->{
                expect(named(reviewLabel(Period.WEEK,dec,true))!=null,"same week crosses New Year");
                for(Period kind:new Period[]{Period.MONTH,Period.QUARTER,Period.YEAR})
                    expect(named(reviewLabel(kind,dec,false))!=null,"no spill into previous "+kind.label);
            });
            tap("Next month"); tap("Choose month and year");
            ui(()->expect(named("January 2027, monthly entry saved")!=null && named("February 2027, empty")!=null
                && named("March 2027, monthly entry saved")!=null,"year picker distinguishes draft and erased content"));
            renderFixture("calendar-year","Next year");
            tap("Previous year");tap("Next year");tap("February 2027, empty");
            ui(()->expect(named(reviewLabel(Period.MONTH,jan.plusMonths(1),false))!=null
                && named(reviewLabel(Period.QUARTER,jan,true))!=null,"switch month within quarter"));
            tap(reviewLabel(Period.MONTH,jan.plusMonths(1),false));
            ui(()->expect(edit("Reflection on the month").getText().toString().trim().isEmpty(),"open blank month"));
            tap("Menu"); tap("Calendar"); tap("Previous month");
            for(Period kind:new Period[]{Period.MONTH,Period.QUARTER,Period.YEAR,Period.WEEK}) {
                tap(reviewLabel(kind,jan,true));
                ui(()->expect(lookup(v->v instanceof EditText && ("Synthetic "+kind.label).contentEquals(((EditText)v).getText()))!=null,
                    "opens matching "+kind.label+" writing"));
                tap("Menu"); tap("Calendar");
            }
            tap(calendarLabel(jan,true));
            ui(()->expect("Synthetic Daily".contentEquals(edit("What’s on my mind?").getText()),"daily remains one tap"));
            expect(before.equals(store.getAll()),"calendar navigation preserves entries, draft and empty dates");
        } finally { ui(()->app.finish()); }
    }

    private void reviewFlow(Context c) throws Exception {
        SharedPreferences store=c.getSharedPreferences("qa-review-flow-v26",Context.MODE_PRIVATE);
        expect(store.edit().clear().commit(),"reset only the review fixture");
        LocalDate day=LocalDate.now();
        launch();
        try {
            JournalData test=useTestJournal(c,store);
            tap("Menu"); tap("Yearly");
            ui(()->expect(named("No tracking logs for this period yet.")!=null && named("Review tracker")==null,
                "blank year has no phantom graph"));
            expect(store.getAll().isEmpty(),"blank review stays blank");
            JSONObject entry=new JSONObject().put("Exercise",new JSONArray().put(new JSONObject().put("value",37)))
                .put("Mood",new JSONArray().put(new JSONObject().put("value",4)));
            expect(test.save(Period.DAY,day,entry),"seed two trackers");
            String[][] periods={
                {"Weekly","goals","Reflection on the past week","plan","What will I put into practice next week?"},
                {"Monthly","goals","Reflection on the month","differences","What might explain the differences between weeks?"},
                {"Quarterly","months","Reflection on the quarter","quarterReview","What stands out across these three months?"},
                {"Yearly","quarters","Reflection on the year","next","What would I like to carry into next year?"}};
            for (String[] item:periods) {
                Period p=Period.valueOf(item[0].replace("ly","").toUpperCase(java.util.Locale.ROOT));
                tap("Menu"); tap(item[0]); checkHeader();
                ui(()->{
                    for(String jump:new String[]{"Jump to "+item[1],"Jump to trends","Jump to reflection"}) {
                        TextView button=(TextView)named(jump);
                        expect(button!=null && button.isShown() && button.getLineCount()==1,"usable review shortcut: "+jump);
                    }
                });
                if(p==Period.YEAR) renderFixture("review-year");
                if(p==Period.QUARTER) ui(()->expect(named("Synthetic Monthly")!=null,"monthly reflection preview"));
                tap("Jump to trends");
                ui(()->{
                    Spinner s=(Spinner)named("Review tracker");
                    expect(s!=null && s.getGlobalVisibleRect(new android.graphics.Rect()) && s.getCount()==2,"jump to logged trackers");
                    if(p==Period.WEEK) {
                        expect("Mood".equals(s.getSelectedItem()) && named("37 min")==null,"start on mood only");
                        s.setSelection(0);
                    }
                });
                SystemClock.sleep(150);
                ui(()->expect(named("37 min")!=null && named("4 / 5")==null,"show just the chosen tracker"));
                if(p==Period.WEEK || p==Period.QUARTER) renderFixture("review-"+item[1]);
                tap("Jump to reflection");
                ui(()->{
                    EditText body=edit(item[2]);
                    expect(body!=null && body.getGlobalVisibleRect(new android.graphics.Rect()) && edit(item[4])==null,
                        "free writing before optional prompts");
                });
                if(p==Period.MONTH) renderFixture("review-write");
                expect(!store.contains(p.key(day)),"no automatic review entries");
                ui(()->expect(edit(item[2]).requestFocus(),"focus review"));
                type(item[2],"Synthetic "+item[0]);
                ui(()->expect(named("Writing saved")!=null,"save status while writing"));
                tap("Finish writing"); tap("Prompts"); type(item[4],"Synthetic answer"); tap("Free writing");
                tap("Jump to "+item[1]);
                ui(()->expect(named("Menu").getGlobalVisibleRect(new android.graphics.Rect()),"return to review top"));
                tap("Current"); tap("Jump to reflection");
                ui(()->expect(("Synthetic "+item[0]).contentEquals(edit(item[2]).getText()),"reopened body"));
                tap("Prompts");
                ui(()->expect("Synthetic answer".contentEquals(edit(item[4]).getText()),"reopened answer"));
                expect("Synthetic answer".equals(test.read(p,day).optString(item[3])),"original storage key");
            }
        } finally { ui(()->app.finish()); }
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
            ui(() -> expect(named("Review tracker") instanceof Spinner, "one selectable review tracker"));
            expect(journal.save(Period.DAY, jan.plusMonths(1), new JSONObject().put("Exercise",
                new JSONArray().put(new JSONObject().put("value",60)))), "seed February");
            expect(journal.save(Period.DAY, jan.plusMonths(3), new JSONObject().put("Exercise",
                new JSONArray().put(new JSONObject().put("value",120)))), "seed April");
            Map<String, ?> grouped = new HashMap<>(store.getAll());
            tap("Menu"); tap("Quarterly");
            ui(() -> expect(named("Compare months")!=null && named("15 min")!=null && named("60 min")!=null
                && named("120 min")==null && named("1 of 28 days logged")!=null, "quarter splits months and excludes April"));
            tap("Menu"); tap("Yearly");
            ui(() -> expect(named("Compare quarters")!=null && named("30 min")!=null && named("120 min")!=null
                && named("3 of 90 days logged")!=null && named("0 of 92 days logged")!=null,
                "year weights logged days, not month averages; empty quarter stays blank"));
            expect(grouped.equals(store.getAll()), "opening longer reviews leaves fixture untouched");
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
                    && (left.top == right.top || left.bottom <= right.top), "visible writing choices do not overlap");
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
                tap("Log Mood"); tap("Save mood 4 out of 5");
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

    // This package has no Internet permission. Use dated fixtures on both sides of each boundary.
    private void recentSummaries(Context c) throws Exception {
        expect(PLAY_QA.equals(c.getPackageName()), "dedicated Play sandbox");
        SharedPreferences ai = c.getSharedPreferences("ai-summaries", Context.MODE_PRIVATE);
        expect(ai.edit().clear().putBoolean("enabled", true).commit(), "fictional consent");
        ChatGptAccountStore store = new ChatGptAccountStore(c);
        String id = store.save(new ChatGptPlanClient.Credentials("oaiapp_synthetic", "synthetic-user", "fresh", "rotated",
            System.currentTimeMillis()+3600000), "Synthetic account", store.revision());
        TestPlan plan = new TestPlan();
        plan.history = true;
        try {
            launch();
            ui(() -> app.chatFactory = () -> plan);
            SharedPreferences notes = c.getSharedPreferences("qa-recent-habits", Context.MODE_PRIVATE);
            expect(notes.edit().clear().commit(), "blank synthetic journal");
            JournalData fixture = useTestJournal(c, notes);
            LocalDate today = LocalDate.now();
            for (int offset : new int[]{-1, 0, 6, 7, 29, 30}) {
                JSONObject day = new JSONObject().put("body", "Private fixture")
                    .put("Mood", new JSONArray().put(new JSONObject().put("value", 4)));
                expect(fixture.save(Period.DAY, today.minusDays(offset), day), "fixture day");
            }
            openAiSummaries();
            for (int days : new int[]{30, 7}) {
                tap("Preview last " + days + " days");
                awaitControl("Send to ChatGPT");
                expect(plan.sends == 0, "model lookup never submits a prompt");
                tap("Preview exact text");
                String[] visible = new String[1];
                ui(() -> visible[0] = aiPrompt());
                expect(!visible[0].contains("Private fixture"), "no writing in habit preview");
                for (int offset : new int[]{-1, 0, 6, 7, 29, 30}) {
                    expect(visible[0].contains(today.minusDays(offset).toString()) == (offset >= 0 && offset < days),
                        "date boundary " + offset);
                }
                if (days == 30) { tap("Close"); continue; }
                tap("Send to ChatGPT");
                awaitControl("Saved summary");
                expect(plan.sends == 1 && visible[0].equals(plan.prompt), "one send, exactly as previewed");
                tap("Close");
                tap("View latest summary");
                awaitControl("Saved summary");
                expect(plan.sends == 1, "reopening a summary makes no new submission");
            }
        } finally {
            store.clear(id);
            ai.edit().clear().commit();
        }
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
            expect(ChatGptPlanClient.httpFailure(ChatGptPlanProtocol.RESOURCE + "/responses", 429).code.equals("rate_limited")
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
    // Call the production receiver with test events. Never reboot the user's phone
    // or change its clock, time zone, or notification settings for this check.
    private void deniedReminders(Context c) {
        expect(START_QA.equals(c.getPackageName()), "onboarding sandbox only");
        expect(android.os.Build.VERSION.SDK_INT >= 33 &&
            c.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                == android.content.pm.PackageManager.PERMISSION_DENIED, "existing notification denial");
        android.app.NotificationManager manager = c.getSystemService(android.app.NotificationManager.class);
        SharedPreferences settings = data.settings;
        Once item = Once.APPOINTMENT;
        expect(manager.getActiveNotifications().length == 0 && item.read(settings) == null
            && item.alarm(c,null) == null, "no existing test reminder");
        Map<String,?> notes = new HashMap<>(data.notes.getAll());
        Map<String,?> ai = new HashMap<>(c.getSharedPreferences("ai-summaries",0).getAll());
        JournalReminders receiver = new JournalReminders();
        try {
            String future = LocalDateTime.now().plusDays(2).toString();
            expect(settings.edit().putString(item.key(),future).commit(), "save fictional opt-in");
            for (String action : new String[]{Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_TIMEZONE_CHANGED,
                    Intent.ACTION_TIME_CHANGED, Intent.ACTION_MY_PACKAGE_REPLACED}) {
                receiver.onReceive(c,new Intent(action));
                expect(item.alarm(c,null) != null && future.equals(item.read(settings).toString()),
                    "reschedule preserves local time");
            }
            expect(settings.edit().remove(item.key()).commit(), "withdraw");
            JournalReminders.settingsChanged(c);
            expect(item.alarm(c,null) == null, "scheduled reminder cancelled");
            item.receive(c, new Intent().putExtra("due",future));
            expect(item.alarm(c,null) == null, "withdrawn delivery cannot reschedule");
            String due = LocalDateTime.now().minusMinutes(1).toString();
            expect(settings.edit().putString(item.key(),due).commit(), "simulate due occurrence");
            item.receive(c, new Intent().putExtra("due",due));
            expect(item.read(settings) == null && manager.getActiveNotifications().length == 0,
                "denied delivery stays private and cannot repeat");
            expect(notes.equals(data.notes.getAll()) &&
                ai.equals(c.getSharedPreferences("ai-summaries",0).getAll()), "journal and AI consent unchanged");
        } finally {
            settings.edit().remove(item.key()).commit();
            item.schedule(c,true);
        }
    }

    private void reminders(Context c, SharedPreferences ai) throws Exception {
        android.app.NotificationManager manager = c.getSystemService(android.app.NotificationManager.class);
        SharedPreferences settings = data.settings;
        Map<String,?> before = new HashMap<>(data.notes.getAll());
        TestPlan plan = new TestPlan();
        launch();
        ui(() -> app.chatFactory = () -> plan);
        expect(manager.areNotificationsEnabled(), "allow notifications in offline sandbox");
        try {
            tap("Menu"); tap("Journal reminders");
            tap("Change check-in"); tap("Appointment preparation"); tap("Cancel");
            expect(Once.CHANGE.read(settings)==null && Once.APPOINTMENT.read(settings)==null, "cancel edits");
            tap("Menu"); tap("Journal reminders");
            tap("Weekly · Every Sunday"); tap("Change check-in"); tap("Appointment preparation"); tap("Save reminders");
            expect(JournalReminders.enabled(c, Period.WEEK), "review enabled");
            for (Once item : Once.values()) {
                expect(item.read(settings).isAfter(LocalDateTime.now()) && item.alarm(c,null)!=null, "future alarm registered");
                Intent obsolete = new Intent().putExtra("due",LocalDateTime.now().minusHours(1).toString());
                ui(() -> item.receive(c, obsolete));
                expect(item.read(settings)!=null, "old delivery ignored");
            }
            tap("Menu"); tap("Journal reminders");
            tap("Weekly · Every Sunday"); tap("Change check-in"); tap("Appointment preparation"); tap("Save reminders");
            expect(!JournalReminders.enabled(c, Period.WEEK), "review off");
            for (Once item : Once.values()) expect(item.alarm(c,null)==null, "cancel alarm");
            String due = LocalDateTime.now().plusSeconds(4).toString();
            settings.edit().putString(Once.CHANGE.key(),due).putString(Once.APPOINTMENT.key(),due).commit();
            ui(() -> JournalReminders.reschedule(c));
            long stop = SystemClock.elapsedRealtime()+90000;
            while (manager.getActiveNotifications().length<2 && SystemClock.elapsedRealtime()<stop) SystemClock.sleep(250);
            expect(manager.getActiveNotifications().length==2, "two real alarm notifications");
            for (android.service.notification.StatusBarNotification alert : manager.getActiveNotifications()) {
                android.app.Notification n = alert.getNotification();
                expect(n.visibility==android.app.Notification.VISIBILITY_SECRET &&
                    "You have a reminder.".equals(n.extras.getString(android.app.Notification.EXTRA_TEXT)), "private alert");
                boolean change = alert.getId()==Once.CHANGE.id();
                n.contentIntent.send();
                awaitControl(change ? "Add milestone" : "Review report");
                tap(change ? "Close" : "Cancel");
            }
            for (Once item : Once.values()) expect(item.read(settings)==null, "one-shot consumed");
            expect(ai.getAll().isEmpty() && plan.sends==0 && before.equals(data.notes.getAll()), "no consent, sends or journal edits");
        } finally {
            manager.cancelAll();
            settings.edit().remove(Once.CHANGE.key()).remove(Once.APPOINTMENT.key()).remove("reminder/WEEK").commit();
            ui(() -> JournalReminders.reschedule(c));
        }
    }

    // Exercise the real phone Keystore using the offline first-day fixture.
    // No storage provider is selected and no job is scheduled by this test.
    private void checkAutomaticBackup(Context context) throws Exception {
        expect(AutomaticBackup.load(context) == null && !AutomaticBackup.scheduled(context), "no existing schedule");
        expect(data.notes.getAll().toString().contains("QA reflection kept in original journal"), "fictional journal only");
        SharedPreferences replies = context.getSharedPreferences("ai-summaries", 0);
        expect(replies.getAll().isEmpty(), "no connected account");
        Map<String, ?> before = new HashMap<>(data.notes.getAll());
        String key = BackupCrypto.newKey();
        char[] password = "Fictional journey 🌿 041".toCharArray();
        JSONObject settings = new JSONObject().put("id", UUID.randomUUID().toString())
            .put("file0", "fixture-A").put("file1", "fixture-B");
        try {
            AutomaticBackup.protect(settings, password, key);
            AutomaticBackup.store(context, settings);
            JSONObject reopened = AutomaticBackup.load(context);
            expect(!reopened.toString().contains(key) && !reopened.toString().contains("Fictional"), "protected credentials");
            byte[] encrypted = AutomaticBackup.seal(context, reopened);
            for (boolean useKey : new boolean[]{false, true}) {
                char[] secret = useKey ? key.toCharArray() : password;
                JournalBackup copy = JournalBackup.decode(BackupCrypto.open(encrypted, secret, useKey));
                expect(copy.review(data.notes, data.settings, replies).result() == JournalBackup.Comparison.MATCH,
                    "portable file matches fictional records");
            }
            expect(before.equals(data.notes.getAll()), "original journal preserved");
        } finally {
            AutomaticBackup.disable(context, null);
        }
        expect(AutomaticBackup.load(context) == null && !AutomaticBackup.scheduled(context), "disabled and removed");
    }

    // Hold the first of three fictional requests until the user has stopped the review.
    // The late answer must never trigger the next part or become a saved summary.
    private void checkStoppedReview(Context context) throws Exception {
        expect(START_QA.equals(context.getPackageName())
            && context.checkSelfPermission("android.permission.INTERNET") != 0, "offline onboarding sandbox only");
        SharedPreferences ai = context.getSharedPreferences("ai-summaries", Context.MODE_PRIVATE);
        ChatGptAccountStore store = new ChatGptAccountStore(context);
        expect(ai.getAll().isEmpty() && store.registrations().length() == 0, "clean fictional account store");
        Map<String, ?> original = new HashMap<>(data.notes.getAll());
        SharedPreferences notes = context.getSharedPreferences("qa-stop-review", Context.MODE_PRIVATE);
        TestPlan plan = new TestPlan() {
            @Override String generate(Credentials credentials, String model, String part) throws Exception {
                sends++;
                pending.countDown();
                if (!release.await(30, TimeUnit.SECONDS)) throw new AssertionError("test reply timed out");
                returned.countDown();
                return "Fictional late reply";
            }
        };
        String id = store.save(new ChatGptPlanClient.Credentials("oaiapp_synthetic", "synthetic-user",
            "fresh", "old", System.currentTimeMillis() + 3600000), "Synthetic account", store.revision());
        try {
            expect(ai.edit().putBoolean("enabled", true).commit(), "fictional opt-in");
            launch();
            awaitControl("Today");
            JournalData isolated = useTestJournal(context, notes);
            String body = "Fictional long review " + new String(new char[51000]).replace((char)0, 'x');
            expect(isolated.save(Period.DAY, LocalDate.now(), new JSONObject().put("body", body)), "long fixture");
            Map<String, ?> before = new HashMap<>(notes.getAll());
            ui(() -> app.chatFactory = () -> plan);
            openAiSummaries();
            tap("Include daily writing");
            tap("Include habit logs");
            tap("Generate insights");
            tap("Load ChatGPT models");
            awaitControl("Send to ChatGPT");
            tap("Send to ChatGPT");
            expect(plan.pending.await(8, TimeUnit.SECONDS), "first part in progress");
            awaitControl("Reviewing journal · Request 1 of 3");
            ui(() -> {
                View cancel = named("Cancel request");
                android.graphics.Rect visible = new android.graphics.Rect();
                expect(cancel.isEnabled() && cancel.getGlobalVisibleRect(visible)
                    && visible.height() == cancel.getHeight(), "cancel is fully visible without scrolling");
                expect(!enabled("Send to ChatGPT"), "cannot double-send");
            });
            tap("Cancel request");
            tap("Withdraw AI consent");
            tap("Delete summaries and turn off");
            awaitControl("Enable AI summaries");
            expect(plan.disconnected.await(5, TimeUnit.SECONDS), "simulated provider disconnected");
            expect(store.activeId().isEmpty() && !store.connected(id), "local account disconnected");
            plan.release.countDown();
            expect(plan.returned.await(5, TimeUnit.SECONDS), "late answer returned");

            // Drain the existing serial worker and UI queue rather than guessing a delay.
            java.lang.reflect.Field field = JournalChatGpt.class.getDeclaredField("WORK");
            field.setAccessible(true);
            java.util.concurrent.ExecutorService queue = (java.util.concurrent.ExecutorService)field.get(null);
            queue.submit(() -> {}).get(10, TimeUnit.SECONDS);
            waitForIdleSync();
            expect(plan.sends == 1 && ai.getAll().isEmpty(), "no later part, consent or saved reply");
            expect(before.equals(notes.getAll()) && original.equals(data.notes.getAll()), "both journals unchanged");
        } finally {
            plan.release.countDown();
            if (app != null) ui(() -> app.finish());
            store.clearAllCredentials();
            expect(ai.edit().clear().commit() && notes.edit().clear().commit(), "remove fictional data");
        }
    }

    private void onboarding(Context c) throws Exception {
        if ("stop-review".equals(phase)) { checkStoppedReview(c); return; }
        SharedPreferences ai=c.getSharedPreferences("ai-summaries",0);
        if ("first-day".equals(phase)) {
            expect(data.notes.getAll().isEmpty() && !data.settings.contains("tourSeen"),"fresh offline install");
            launch();awaitControl("Start your journal");
            tap("Write now");
            awaitControl("Finish writing");
            ui(() -> expect(edit("What’s on my mind?").isFocused(), "write shortcut focuses reflection"));
            tap("Finish writing");
            expect(data.notes.getAll().isEmpty() && ai.getAll().isEmpty(), "shortcut creates no writing or consent");
            tap("Menu"); tap("App tour"); awaitControl("Start your journal");
            for(String title:new String[]{"Log a meal and mood","Write a sentence","Look for patterns","Choose your settings"}) {

                ui(()->{
                    View next=lookup(v->v instanceof TextView && "Next".contentEquals(((TextView)v).getText())
                        && v.getParent() instanceof LinearLayout && v.getParent().getParent().getParent().getParent() instanceof JournalTour);
                    expect(next!=null,"tour next");next.performClick();
                });
                awaitControl(title);
            }
            tap("Keep settings");
            expect(data.notes.getAll().isEmpty() && ai.getAll().isEmpty(),"tour creates no records or consent");
            tap("Log Meal");type("What did you have?","Sample breakfast");tap("Save");
            tap("Log Mood");tap("Save mood 4 out of 5");
            type("What’s on my mind?","QA reflection kept in original journal");
            tap("Today");
            tap("Menu");tap("Help and troubleshooting");awaitControl("Find a pattern");tap("Close");
            return;
        }
        if ("day-reopen".equals(phase)) {
            launch();checkHeader();
            ui(()->expect(named("Log Meal, 1 logged")!=null && named("Log Mood, 4 / 5")!=null
                && "QA reflection kept in original journal".contentEquals(edit("What’s on my mind?").getText())
                && named("Start your journal")==null,"offline journal reopened without repeat tour"));
            tap("Menu");tap("App tour");awaitControl("Start your journal");tap("Skip");
            if(PILOT_QA.equals(c.getPackageName())){
                tap("Menu");
                ui(()->expect(named("AI summaries")==null && named("Ask My Journal")==null,"offline menu omits AI"));
                // Verify the Help page matches the installed version on every pilot upgrade.
                String version = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
                tap("Help and troubleshooting");
                awaitControl("Enchiridion " + version + " · Offline pilot");
                ui(()->expect(named("Test ChatGPT")==null,"no pilot connection instructions"));
                tap("Close");
            } else {
                openAiSummaries();awaitControl("Enable AI summaries");tap("Close");
            }
            expect(ai.getAll().isEmpty(),"consent remains optional");
            expect(new ChatGptAccountStore(c).activeId().isEmpty(),"reopen never activates credentials");
            return;
        }
        if ("denied-reminders".equals(phase)) { deniedReminders(c); return; }
        if ("reminders".equals(phase)) { reminders(c, ai); return; }
        if ("connection-recovery".equals(phase)) {
            checkRecovery(c,false);checkRecovery(c,true);return;
        }
        if (!"quota-retry".equals(phase)) throw new AssertionError("unknown onboarding phase");
        steps += ChatGptProtocolChecks.run();
        ChatGptAccountStore store=new ChatGptAccountStore(c);
        String id=store.save(new ChatGptPlanClient.Credentials("oaiapp_synthetic","synthetic-user","fresh","old",
            System.currentTimeMillis()+3600000),"Synthetic account",store.revision());
        TestPlan plan=new TestPlan();
        try {
            expect(ai.edit().putBoolean("enabled",true).commit(),"synthetic consent");
            launch();ui(()->app.chatFactory=()->plan);
            openAiSummaries();tap("Try a fictional example");tap("Preview exact text");
            ui(()->expect(aiPrompt().equals(JournalQuestion.example().interpretation()),"fixed example only"));
            tap("Close");expect(plan.sends==0,"cancel preview");
            tap("Try a fictional example");tap("Load ChatGPT models");awaitControl("Send to ChatGPT");
            tap("Send to ChatGPT");awaitControl(JournalChatGpt.explain("usage_unavailable"));
            expect(plan.sends==1 && !ai.contains("summaries"),"no automatic retry or partial save");
            tap("Send to ChatGPT");awaitControl("Fictional data only. This is not a finding about you.");
            String archive=ai.getString("summaries","[]");
            expect(plan.sends==2 && new JSONArray(archive).length()==1,"deliberate retry saved one reply");
            tap("Close");tap("Try a fictional example");tap("Load ChatGPT models");awaitControl("Send to ChatGPT");
            tap("Send to ChatGPT");
            expect(plan.pending.await(5,TimeUnit.SECONDS),"request pending");tap("Cancel request");
            plan.release.countDown();
            expect(plan.returned.await(5,TimeUnit.SECONDS),"late reply");
            waitForIdleSync();
            expect(archive.equals(ai.getString("summaries","")) && plan.sends==3,"cancel preserved archive");
            java.util.concurrent.atomic.AtomicLong clock = new java.util.concurrent.atomic.AtomicLong();
            ui(() -> app.elapsed = clock::get);
            plan.history=true;plan.failAt=4;
            tap("Try a fictional example");tap("Load ChatGPT models");awaitControl("Send to ChatGPT");
            tap("Send to ChatGPT");awaitControl(JournalChatGpt.explain("usage_unavailable"));
            expect(plan.sends==4 && archive.equals(ai.getString("summaries","")), "failure preserves completed reply");
            clock.set(900000);
            tap("Send to ChatGPT");awaitControl(JournalChatGpt.explain("preview_expired"));
            expect(plan.sends==4 && archive.equals(ai.getString("summaries","")), "expired retry blocked");
            tap("Close");
            Map<String,?> before=new HashMap<>(data.notes.getAll());
            tap("Withdraw AI consent");tap("Cancel");
            expect(ai.getBoolean("enabled",false) && archive.equals(ai.getString("summaries","")) && store.connected(id),
                "cancelling withdrawal preserves consent and archive");
            tap("Withdraw AI consent");tap("Delete summaries and turn off");
            awaitControl("Enable AI summaries");
            expect(plan.disconnected.await(5,TimeUnit.SECONDS) && !store.connected(id) && store.activeId().isEmpty(),
                "withdrawal removed active access");
            expect(ai.getAll().isEmpty() && before.equals(data.notes.getAll()),"withdrawal removes replies and preserves journal");
        } finally {
            plan.release.countDown();store.clear(id);
            ai.edit().remove("enabled").remove("summaries").remove("model/"+id).commit();
        }
    }

    // Owner-operated only. Do not simulate the system dialog or send android-wide keys.
    private void checkOwnerCancellation() throws Exception {
        java.lang.reflect.Field request = JournalActivity.class.getDeclaredField("biometric");
        request.setAccessible(true);
        tap("Use biometrics");
        android.os.CancellationSignal[] captured = {null};
        ui(() -> {
            try { captured[0] = (android.os.CancellationSignal) request.get(app); }
            catch (IllegalAccessException e) { throw new AssertionError(e); }
        });
        expect(captured[0] != null, "waiting for Android authentication");
        // The app cancels this signal on the negative button or on pause. Success
        // clears the request without cancelling it and must never count as a pass.
        long deadline = SystemClock.elapsedRealtime() + 90000;
        while (!captured[0].isCanceled() && SystemClock.elapsedRealtime() < deadline) {
            boolean[] finished = {false};
            ui(() -> {
                expect(named("Menu") == null, "biometric approval is not cancellation");
                try { finished[0] = request.get(app) == null; }
                catch (IllegalAccessException e) { throw new AssertionError(e); }
            });
            if (finished[0]) break;
            SystemClock.sleep(200);
        }
        expect(captured[0].isCanceled(), "choose Use journal PIN in the Android prompt");
        awaitBackupView("Journal PIN");
    }

    private void privacyPhase(Context c,Bundle result) throws Exception {
        SharedPreferences p=c.getSharedPreferences("privacy",0);
        // Never modify privacy settings in a real installation.
        expect(RECOVERY_QA.equals(c.getPackageName()) || PLAY_QA.equals(c.getPackageName()), "dedicated privacy sandbox");
        if ("privacy-setup".equals(phase)) {
            expect(p.edit().clear().commit(),"fresh synthetic preferences");
            launch();tap("Menu");tap("App lock");
            ui(()->{
                ListView list=(ListView)lookup(v->v instanceof ListView);
                expect(list!=null && "Set journal PIN".equals(list.getItemAtPosition(1)),"PIN option");
                list.performItemClick(list.getChildAt(1),1,list.getItemIdAtPosition(1));
            });
            awaitBackupView("New journal PIN");
            type("New journal PIN","654321");type("Repeat journal PIN","654320");tap("Continue");
            awaitBackupView("Enter the same 6–12 digits twice.");
            ActivityMonitor auth=new ActivityMonitor(){
                @Override public ActivityResult onStartActivity(Intent intent){
                    if(intent.getAction()!=null && intent.getAction().startsWith("android.app.action.CONFIRM_DEVICE_CREDENTIAL"))
                        return new ActivityResult(Activity.RESULT_OK,null);
                    return null;
                }
            };
            addMonitor(auth);
            try {
                type("Repeat journal PIN","654321");tap("Continue");
                awaitBackupWork("Enter your 6–12 digit PIN.");
                expect(p.contains("pinVerifier") && p.getBoolean("locked",false),"PIN saved");
                ui(()->{
                    app.onActivityResult(2,Activity.RESULT_OK,null);
                    expect(named("Menu")==null && !edit("Journal PIN").isSaveEnabled(),"unsolicited approval cannot unlock");
                });
                type("Journal PIN","123456");tap("Unlock Enchiridion");
                awaitBackupWork("Could not verify PIN. Try again.");
                expect(p.getInt("pinFailures",0)==1,"persisted rejection");
            } finally {removeMonitor(auth);}
        } else if ("privacy-verify".equals(phase)) {
            expect(p.getInt("pinFailures",0)==1,"failed attempt survives restart");
            launch();awaitBackupView("Journal PIN");
            type("Journal PIN","654321");tap("Unlock Enchiridion");
            awaitBackupWork("Menu");
            expect(p.getInt("pinFailures",1)==0,"successful PIN resets attempt count");
            expect(p.edit().putLong("idleMillis",30000).commit(),"short timeout");
            ui(()->{
                callActivityOnPause(app);
                expect(named("Menu")==null && named("Journal PIN")!=null,"hide on app switch");
                callActivityOnResume(app);
                expect(named("Journal PIN")!=null,"immediate lock");
            });
            expect(p.edit().clear().commit(),"reset test PIN");
        } else if ("privacy-idle".equals(phase)) {
            expect(p.edit().clear().putBoolean("locked",true).putLong("idleMillis",30000).putBoolean("immediate",false).commit(),"timed lock");
            launch();ui(()->fixtureUnlock(Activity.RESULT_OK));
            awaitBackupView("Menu");
            String body="What’s on my mind?";
            SharedPreferences isolated=BackupChecks.store(c,"privacy-draft");
            useTestJournal(c,isolated);type(body,"Unfinished sample");
            ui(()->{
                app.onUserInteraction();
                callActivityOnPause(app);
                expect(edit(body)==null,"switch hides text");
                callActivityOnResume(app);
                expect(edit(body)!=null,"quick return within timeout");
            });
            awaitBackupView("Unlock Enchiridion",42000);
            ui(()->{
                expect(edit(body)==null,"idle hides draft");
                fixtureUnlock(Activity.RESULT_OK);
                expect("Unfinished sample".contentEquals(edit(body).getText()),"draft preserved");
            });
            expect(p.edit().clear().commit(),"restore preferences");
        } else if ("privacy-wait".equals(phase)) {
            // Start with an existing delay. No incorrect device or journal PINs are entered.
            expect(p.edit().clear().commit(), "fresh fictional lock");
            try {
                expect(new JournalPinStore(p).set("654321".toCharArray()), "test verifier");
                expect(p.edit().putInt("pinFailures", 5)
                    .putLong("pinRetryAt", System.currentTimeMillis() + 10000).commit(), "existing wait");
                launch();
                awaitBackupView("Journal PIN");
                ui(() -> expect(lookup(v -> v instanceof TextView &&
                    ((TextView)v).getText().toString().startsWith("Wait ")) != null, "wait visible immediately"));
                type("Journal PIN", "654321");
                tap("Unlock Enchiridion");
                expect(p.getInt("pinFailures", 0) == 5, "early tap did not spend an attempt");
                awaitBackupView("Enter your 6–12 digit PIN.", 15000);
                ui(() -> expect(named("Menu") == null, "expiry alone never unlocks"));
                tap("Unlock Enchiridion");
                awaitBackupWork("Menu");
                expect(p.getInt("pinFailures", -1) == 0, "deliberate retry unlocked");
            } finally {
                expect(p.edit().clear().commit(), "remove fictional delay");
            }
        } else if ("privacy-fallback".equals(phase) || "privacy-cancel".equals(phase)) {
            // Exercise the real Android prompt when available. No device credential is entered.
            int status = c.getSystemService(android.hardware.biometrics.BiometricManager.class)
                .canAuthenticate(android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK);
            expect(p.edit().clear().putBoolean("biometric", true).commit(), "start fictional lock test");
            try {
                expect(new JournalPinStore(p).set("654321".toCharArray()), "set fictional PIN");
                launch();
                awaitBackupView("Journal PIN");
                if ("privacy-cancel".equals(phase)) {
                    expect(status == 0, "requires an available biometric");
                    checkOwnerCancellation();
                    result.putString("availability", "Biometric request ended without unlocking. PIN fallback verified.");
                } else if (status == 0) {
                    // Leave the page in the same UI turn as the request. This checks lifecycle
                    // cancellation independently of whether a person touches the sensor.
                    java.lang.reflect.Field pending = JournalActivity.class.getDeclaredField("biometric");
                    pending.setAccessible(true);
                    ui(() -> {
                        try {
                            expect(named("Use biometrics") != null, "biometric option available");
                            named("Use biometrics").performClick();
                            android.os.CancellationSignal signal = (android.os.CancellationSignal) pending.get(app);
                            expect(signal != null && !signal.isCanceled(), "Android authentication requested");
                            callActivityOnPause(app);
                            expect(signal.isCanceled() && pending.get(app) == null, "pause cancels request");
                            callActivityOnResume(app);
                        } catch (IllegalAccessException e) { throw new AssertionError(e); }
                    });
                    result.putString("availability", "Android biometric request cancelled on simulated app switch");
                } else {
                    ui(() -> expect(named("Use biometrics") == null, "hide unavailable biometrics"));
                    result.putString("availability", "Android biometric status " + status);
                }
                awaitBackupView("Journal PIN");
                ui(() -> expect(named("Menu") == null, "journal still locked before PIN"));
                type("Journal PIN", "654321");
                tap("Unlock Enchiridion");
                awaitBackupWork("Menu");
                expect(p.getInt("pinFailures", -1) == 0, "PIN fallback succeeded");
            } finally {
                expect(p.edit().clear().commit(), "remove fictional lock");
            }
        } else if ("privacy-biometric".equals(phase)) {
            int status=c.getSystemService(android.hardware.biometrics.BiometricManager.class).canAuthenticate(
                android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK);
            if(status!=0) {
                result.putString("availability","Android biometric status "+status);
                expect(p.edit().clear().putBoolean("locked",true).putBoolean("biometric",true).commit(),"fallback");
                launch();awaitBackupView("Unlock Enchiridion");
                ui(()->expect(named("Menu")==null && named("Use biometrics")==null
                    && named("Unlock Enchiridion")!=null,"unsupported biometrics hidden, fallback remains available"));
                expect(p.edit().clear().commit(),"reset fixture");
            } else {
                expect(p.edit().clear().putBoolean("locked",true).putBoolean("biometric",true).commit(),"biometric fixture");
                launch();tap("Use biometrics");awaitBackupWork("Menu");
                result.putString("availability","Real biometric unlock passed");
                expect(p.edit().clear().commit(),"reset biometric fixture");
            }
        } else throw new AssertionError("Unknown privacy phase");
        result.putString("checks","Passed "+phase+" with "+steps+" checks and actions");
    }

    private void fixtureUnlock(int result) {
        // Older lock and interrupted-restore phases simulate a requested system result.
        try {
            java.lang.reflect.Field f=JournalActivity.class.getDeclaredField("pendingUnlock");
            f.setAccessible(true); f.setBoolean(app,true);
            app.onActivityResult(2,result,null);
        } catch(ReflectiveOperationException e){throw new AssertionError(e);}
    }

    // The sandbox redirects both Android prompts to a private fictional document.
    private String reviewSampleBackup(String password) {
        tap("Create encrypted backup"); awaitBackupView("Backup password");
        type("Backup password",password); type("Repeat password",password);
        tap("Show recovery key"); awaitBackupView("I saved the key");
        String[] key={null};
        ui(()->{
            TextView code=(TextView)lookup(v->v instanceof TextView &&
                ((TextView)v).getText().toString().matches("[0-9a-f]{4}(-[0-9a-f]{4}){7}"));
            expect(code!=null && !code.isTextSelectable(),"protected sample key");
            key[0]=code.getText().toString();
        });
        type("Last four characters",key[0].substring(key[0].length()-4));
        tap("I saved the key"); tap("Review backup");
        awaitBackupWork("Check what you’re saving");
        return key[0];
    }

    private void checkBackupReview(Context c,SharedPreferences notes,SharedPreferences options,
                                   SharedPreferences replies,int[] pickerCalls) throws Exception {
        String password="Fictional backup review";
        Map<String,?> original=notes.getAll();
        reviewSampleBackup(password);
        awaitBackupView("Save without entries or reviews");
        tap("Cancel"); awaitBackupView("No file saved. Your journal is unchanged.");
        expect(pickerCalls[0]==0 && notes.getAll().equals(original),"cancel before picker preserves drafts");

        LocalDate date=LocalDate.of(2024,2,29);
        SharedPreferences.Editor editor=notes.edit();
        for (Period period:Period.values()) editor.putString(period.key(date),"{\"body\":\"Sample\"}");
        expect(editor.putString("draft/"+Period.DAY.key(date),"{\"body\":\"Unfinished\"}").commit(),"seed periods");
        expect(replies.edit().putString("summaries","[{\"date\":\"2024-02-29\",\"text\":\"Sample reply\"}]").commit(),"seed reply");
        JournalBackup snapshot=JournalBackup.capture(notes,options,replies);
        String key=reviewSampleBackup(password);
        String counts="Daily · 1\nWeekly · 1\nMonthly · 1\nQuarterly · 1\nYearly · 1\n1 journal draft(s), 1 report draft(s)\nSaved summaries · 1";
        awaitBackupView(counts);
        expect(pickerCalls[0]==0,"review precedes picker");
        // A faulty save picker might return an existing document. It must never be opened for writing.
        java.io.File prior = java.io.File.createTempFile("qa-occupied-", ".enc", c.getCacheDir());
        BackupTestDocument.occupied = prior;
        byte[] previous = {9, 4, 7};
        java.nio.file.Files.write(prior.toPath(), previous, java.nio.file.StandardOpenOption.WRITE);
        tap("Save to Downloads"); awaitBackupWork("Check file just saved");
        expect(Arrays.equals(previous, java.nio.file.Files.readAllBytes(prior.toPath())), "previous document preserved");
        BackupTestDocument.occupied = null;
        expect(prior.delete(), "remove only the unchanged fictional document");
        tap("Check file just saved"); awaitBackupView("Verify file");
        expect(pickerCalls[0]==0,"saving and checking the new download need no picker");
        type("Password or recovery key",password); tap("Verify file");
        awaitBackupWork("Password verified. You can also check your stored recovery key.");
        awaitBackupView(counts);

        // Simulate the provider returning different bytes for the second credential.
        java.io.File file=new java.io.File(c.getCacheDir(),"qa-manual.enc");
        byte[] saved=JournalBackup.read(new java.io.FileInputStream(file));
        try (java.io.FileOutputStream out=new java.io.FileOutputStream(file)) { out.write(1); }
        tap("Verify with recovery key"); type("Password or recovery key",key); tap("Verify file");
        awaitBackupView("This file changed after saving. Check the location and keep your previous backups. Nothing was restored.");
        ui(()->expect(named("Restore on this phone")==null && named("Check file just saved")==null,"changed copy blocked"));

        // Reopen the original test bytes through the ordinary picker and check both credentials.
        try (java.io.FileOutputStream out=new java.io.FileOutputStream(file)) { out.write(saved); }
        tap("Check or restore a backup"); awaitBackupView("Verify file");
        type("Password or recovery key",key); tap("Use my recovery key"); tap("Verify file");
        awaitBackupWork("Recovery key verified. You can also check your stored password.");
        tap("Verify with password"); type("Password or recovery key",password); tap("Verify file");
        awaitBackupWork("Both password and recovery key verified for this file.");
        awaitBackupView(counts);
        expect(snapshot.review(notes,options,replies).result()==JournalBackup.Comparison.MATCH,"source unchanged");
        expect(file.delete(),"remove fictional document");
    }

    private void checkBackupReadFailure(BackupActivity backup, SharedPreferences notes,
                                        SharedPreferences options, SharedPreferences replies,
                                        int[] pickerCalls, int[] confirmations) throws Exception {
        Context context = getTargetContext();
        boolean denied = "backup-access".equals(phase);
        expect(notes.edit().putString("day/2024-02-29", "{\"body\":\"Sample\"}").commit(), "seed entry");
        expect(options.edit().putString("waterUnit", "L").commit(), "seed settings");
        expect(replies.edit().putString("summaries", "[{\"date\":\"2024-02-29\",\"text\":\"Sample\"}]").commit(), "seed reply");
        JournalBackup original = JournalBackup.capture(notes, options, replies);
        String password = UUID.randomUUID().toString();
        int startReads = BackupTestDocument.readAttempts();
        String key = reviewSampleBackup(password);
        tap("Save to Downloads");
        awaitBackupWork("Check file just saved");
        java.io.File file = new java.io.File(context.getCacheDir(), "qa-manual.enc");
        byte[] saved = JournalBackup.read(new java.io.FileInputStream(file));

        // A valid first check must actually offer restore before the fault removes it.
        SharedPreferences[] empty = { BackupChecks.store(context, "read-notes"),
            BackupChecks.store(context, "read-settings"), BackupChecks.store(context, "read-replies") };
        backupStores(backup, empty);
        tap("Check file just saved");
        awaitBackupView("Verify file");
        if (!denied) tap("Use my recovery key");
        type("Password or recovery key", denied ? password : key);
        tap("Verify file");
        awaitBackupWork("Restore on this phone");
        expect(pickerCalls[0] == 0 && confirmations[0] == 2, "save and shortcut confirmed separately");
        expect(BackupTestDocument.readAttempts() == startReads + 3, "two save checks and first credential read succeeded");
        interruptSecondCheck(denied, password, key);
        expect(original.review(notes, options, replies).result() == JournalBackup.Comparison.MATCH, "source unchanged");
        for (SharedPreferences store : empty) expect(store.getAll().isEmpty(), "no destination writes");
        expect(Arrays.equals(saved, JournalBackup.read(new java.io.FileInputStream(file))), "original file unchanged");
        checkReadWarning(denied, password, key);
        retryBothChecks(denied, password, key, pickerCalls, confirmations);
        for (SharedPreferences store : empty) expect(store.getAll().isEmpty(), "checking is not restoring");
        expect(file.delete(), "remove fictional test document");
    }

    private void interruptSecondCheck(boolean denied, String password, String key) throws Exception {
        BackupTestDocument.Fault fault = denied ? BackupTestDocument.Fault.ACCESS_DENIED
            : BackupTestDocument.Fault.READ_INTERRUPTED;
        int reads = BackupTestDocument.readAttempts();
        tap(denied ? "Verify with recovery key" : "Verify with password");
        BackupTestDocument.failNextRead(fault);
        type("Password or recovery key", denied ? key : password);
        ui(() -> {
            EditText input = edit("Password or recovery key");
            expect(!input.isSaveEnabled() && input.length() > 0, "credential not saved in view state");
            named("Verify file").performClick();
            expect(input.length() == 0, "submitted credential cleared");
        });
        // The worker posts its result before the next queue item runs. Drain the UI too.
        BackupActivity.WORK.submit(() -> {}).get(30, TimeUnit.SECONDS);
        waitForIdleSync();
        expect(BackupTestDocument.deliveredFault() == fault && BackupTestDocument.readAttempts() == reads + 1,
            "only the second credential read failed");
    }

    private void checkReadWarning(boolean denied, String password, String key) {
        ui(() -> {
            expect(named("Restore on this phone") == null && named("Backup verified") == null
                && named("Check file just saved") == null && named("Restore this backup?") == null, "no stale result");
            expect(lookup(v -> v instanceof TextView && (((TextView)v).getText().toString().contains(password)
                || ((TextView)v).getText().toString().contains(key))) == null, "no credentials displayed");
            expect(named(denied ? "Access to this backup was denied. Choose “Check or restore a backup” and select the file again. Nothing was restored." :
                "Could not read the whole backup. Check that the file is available, then choose “Check or restore a backup” and select it again. Nothing was restored.") != null, "storage retry guidance, not a credential error");
        });
    }

    private void retryBothChecks(boolean denied, String password, String key, int[] pickerCalls, int[] confirmations) {
        // Re-select the identical bytes. Only the fresh credential may count this time.
        tap("Check or restore a backup");
        awaitBackupView("Verify file");
        expect(pickerCalls[0] == 1 && confirmations[0] == 3, "retry requires fresh selection and confirmation");
        ui(() -> expect(edit("Password or recovery key").length() == 0, "retry starts blank"));
        if (denied) tap("Use my recovery key");
        type("Password or recovery key", denied ? key : password);
        tap("Verify file");
        awaitBackupWork(denied ? "Verify with password" : "Verify with recovery key");
        tap(denied ? "Verify with password" : "Verify with recovery key");
        type("Password or recovery key", denied ? password : key);
        tap("Verify file");
        awaitBackupWork("Both password and recovery key verified for this file.");
        awaitBackupView("Restore on this phone");
    }

    // Never run a system prompt by default. Only the explicit owner-operated phases
    // use real Android confirmation and file selection; rehearsal intercepts both.
    private void runFieldCheck(Context context, Bundle result) throws Exception {
        boolean simulated = phase.startsWith("field-rehearsal");
        boolean play = PLAY_QA.equals(context.getPackageName());
        SharedPreferences proof = context.getSharedPreferences("qa-field-completion", Context.MODE_PRIVATE);
        if ("field-verify".equals(phase) || "field-rehearsal-verify".equals(phase)) {
            // Older recovery-only fixtures predate the process marker.
            if (play || simulated || proof.contains("pid")) {
                expect(proof.contains("pid") && proof.getInt("pid", -1) != android.os.Process.myPid(),
                    "completed field check in an earlier process");
                expect(proof.getBoolean("simulated", !simulated) == simulated, "matching prompt type");
            }
            verifyFieldStores(context);
            result.putString("checks", simulated ? "Passed simulated field restores after restart"
                : "Passed both restores after restart");
            return;
        }
        expect("field-recovery".equals(phase) || "field-save".equals(phase) || "field-rehearsal".equals(phase),
            "unknown field phase");
        expect(proof.edit().putInt("pid", android.os.Process.myPid()).remove("simulated").commit(),
            "invalidate earlier field result");
        if (simulated) rehearseFieldRecovery(context);
        else fieldRecovery(context);
        expect(proof.edit().putBoolean("simulated", simulated).commit(), "record completed prompt type");
        result.putString("checks", simulated ? "Passed simulated field prompts and both restores"
            : "Passed real picker, authentication, password and key restores");
    }

    private void verifyFieldStores(Context c) {
        String[] names={"notes","settings","replies"};
        for(int i=0;i<3;i++){
            Map<String,?> source=c.getSharedPreferences("qa-backup-field-"+names[i],0).getAll();
            expect(!source.isEmpty(),"nonempty source");
            for(String method:new String[]{"p","k"})
                expect(source.equals(c.getSharedPreferences("qa-backup-field-"+method+i,0).getAll()),"cold restore match");
        }
    }

    private volatile android.net.Uri fieldDownload;

    private void rehearseFieldRecovery(Context context) throws Exception {
        int[] confirmations = {0};
        List<String> pickerActions = new ArrayList<>();
        ActivityMonitor monitor = new ActivityMonitor() {
            @Override public ActivityResult onStartActivity(Intent intent) {
                String action = intent.getAction();
                if (action != null && action.startsWith("android.app.action.CONFIRM_DEVICE_CREDENTIAL")) {
                    return new ActivityResult(++confirmations[0] == 1 ? Activity.RESULT_CANCELED : Activity.RESULT_OK, null);
                }
                if (Intent.ACTION_OPEN_DOCUMENT.equals(action) || Intent.ACTION_CREATE_DOCUMENT.equals(action)) {
                    pickerActions.add(action);
                    if (pickerActions.size() == 1) return new ActivityResult(Activity.RESULT_CANCELED, null);
                    return new ActivityResult(Activity.RESULT_OK, new Intent().setData(fieldDownload));
                }
                return null;
            }
        };
        addMonitor(monitor);
        try {
            fieldRecovery(context);
            expect(confirmations[0] == 3, "three device confirmations");
            expect(pickerActions.equals(Arrays.asList(Intent.ACTION_OPEN_DOCUMENT, Intent.ACTION_OPEN_DOCUMENT)),
                "cancel open, no write picker, reopen");
        } finally { removeMonitor(monitor); }
    }

    private void fieldRecovery(Context c) throws Exception {
        SharedPreferences n=BackupChecks.store(c,"field-notes"),s=BackupChecks.store(c,"field-settings"),a=BackupChecks.store(c,"field-replies");
        ReportDraft draft=ReportDraft.create("Sample appointment","Fictional report");
        expect(n.edit().putString(draft.key,draft.json()).putString("day/2024-02-29","{\"body\":\"Sample\"}").commit(),"sample entries");
        expect(s.edit().putString("waterUnit","L").commit(),"sample unit");
        expect(a.edit().putString("summaries","[{\"text\":\"Sample\",\"date\":\"2024-02-29\"}]").commit(),"sample summary");
        JournalBackup expected=JournalBackup.capture(n,s,a);
        ActivityMonitor opened=addMonitor(BackupActivity.class.getName(),null,false);
        launch(); tap("Menu"); tap("Backup & recovery");
        BackupActivity backup=(BackupActivity)waitForMonitorWithTimeout(opened,8000);
        removeMonitor(opened);
        awaitBackupView("Create encrypted backup");
        backupStores(backup,n,s,a);
        if (!"field-save".equals(phase)) {
            tap("Check or restore a backup");
            awaitBackupWork("File selection cancelled. Nothing changed.");
            tap("Create encrypted backup");
            awaitBackupWork("Authentication cancelled. Nothing changed.");
        }
        tap("Create encrypted backup");
        awaitBackupWork("Backup password");
        String pass=UUID.randomUUID().toString();
        type("Backup password",pass);type("Repeat password",pass);tap("Show recovery key");
        String[] key={null};
        ui(()->key[0]=((TextView)lookup(v->v instanceof TextView && ((TextView)v).getText().toString()
            .matches("[0-9a-f]{4}(-[0-9a-f]{4}){7}"))).getText().toString());
        type("Last four characters",key[0].substring(key[0].length()-4));tap("I saved the key");tap("Review backup");
        awaitBackupWork("Save to Downloads");
        tap("Save to Downloads");
        awaitBackupView("Check file just saved",300000);
        java.lang.reflect.Field f=BackupActivity.class.getDeclaredField("source");f.setAccessible(true);
        fieldDownload = (android.net.Uri)f.get(backup);
        expect(fieldDownload != null && "media".equals(fieldDownload.getAuthority()), "new Downloads row");
        try (android.database.Cursor row = c.getContentResolver().query(fieldDownload,
                new String[]{android.provider.MediaStore.MediaColumns.IS_PENDING, android.provider.MediaStore.MediaColumns.SIZE,
                    android.provider.MediaStore.MediaColumns.DISPLAY_NAME, android.provider.MediaStore.MediaColumns.RELATIVE_PATH},
                null, null, null)) {
            expect(row != null && row.moveToFirst() && !row.isNull(0) && row.getInt(0) == 0 && row.getLong(1) > 0,
                "new visible Downloads file");
            expect(BackupNames.validManual(row.getString(2)), "dated manual file");
            expect((android.os.Environment.DIRECTORY_DOWNLOADS + "/" + BackupNames.FOLDER).equals(row.getString(3)),
                "generated file in Enchiridion Backups");
        }
        byte[] saved = JournalBackup.read(c.getContentResolver().openInputStream(fieldDownload));
        SharedPreferences[] dest={BackupChecks.store(c,"field-p0"),BackupChecks.store(c,"field-p1"),BackupChecks.store(c,"field-p2")};
        backupStores(backup,dest);
        tap("Check or restore a backup");awaitBackupView("Verify file",300000);
        type("Password or recovery key",pass);tap("Verify file");
        awaitBackupWork("Restore on this phone");
        android.net.Uri uri=(android.net.Uri)f.get(backup);
        byte[] sealed=JournalBackup.read(c.getContentResolver().openInputStream(uri));
        expect(Arrays.equals(saved, sealed), "same bytes on reopening");
        JournalBackup other=JournalBackup.decode(BackupCrypto.open(sealed,key[0].toCharArray(),true));
        SharedPreferences kn=BackupChecks.store(c,"field-k0"),ks=BackupChecks.store(c,"field-k1"),ka=BackupChecks.store(c,"field-k2");
        other.restore(kn,ks,ka);
        expect(expected.review(kn,ks,ka).result()==JournalBackup.Comparison.MATCH,"independent key restore");
        tap("Restore on this phone");tap("Restore");awaitBackupView("Journal restored",20000);
        expect(expected.review(dest[0],dest[1],dest[2]).result()==JournalBackup.Comparison.MATCH,"password restore");
        // Only the automated rehearsal owns this new, disposable Downloads row.
        // Never delete a picker result, a changed document or a user-operated field backup.
        if ("field-rehearsal".equals(phase)) {
            expect(fieldDownload.equals(uri), "rehearsal reopened the generated row");
            byte[] current = JournalBackup.read(c.getContentResolver().openInputStream(fieldDownload));
            expect(Arrays.equals(saved, current), "generated file still unchanged");
            expect(c.getContentResolver().delete(fieldDownload, null, null) == 1, "remove simulated download");
        }
        tap("Open journal");
    }

    // This package has its own empty journal and Android Keystore on each phone.
    private static final String SCHEDULE_QA = "au.equinoxsolstice.enchiridion.schedule.journalqa";

    private void fillBackupField(String label, String value) {
        ui(() -> {
            EditText input = (EditText) lookup(view -> view instanceof EditText &&
                label.equals(view.getContentDescription()));
            expect(input != null, "find " + label);
            input.setText(value);
        });
    }

    // This sandbox has no launcher. Reproduce only the preparation normally
    // started when the journal opens. Leave dispatch and timing to Android.
    private void prepareDailyCheck(Context context) throws Exception {
        JSONObject before = AutomaticBackup.load(context);
        expect(before != null && AutomaticBackup.scheduled(context), "existing daily schedule");
        SharedPreferences replies = context.getSharedPreferences("ai-summaries", Context.MODE_PRIVATE);
        expect(ReplacementChecks.fixture(context).review(data.notes, data.settings, replies).result()
            == JournalBackup.Comparison.MATCH, "only fictional records");

        AutomaticBackup.prepareNext(context);
        long deadline = android.os.SystemClock.elapsedRealtime() + 180000;
        while (!AutomaticBackup.load(context).has("prepared")
                && android.os.SystemClock.elapsedRealtime() < deadline) {
            Thread.sleep(250);
        }
        JSONObject after = AutomaticBackup.load(context);
        expect(after.has("prepared"), "next header ready");
        for (String field : new String[]{"id", "file0", "file1", "hash0", "hash1", "verified", "last", "status"}) {
            expect(before.get(field).equals(after.get(field)), "daily receipt unchanged");
        }
    }

    private void scheduleSetup(Context context) throws Exception {
        expect(AutomaticBackup.load(context) == null, "no existing schedule");
        JournalBackup fixture = ReplacementChecks.fixture(context);
        SharedPreferences replies = context.getSharedPreferences("ai-summaries", Context.MODE_PRIVATE);
        fixture.restore(data.notes, data.settings, replies);
        expect(fixture.review(data.notes, data.settings, replies).result() == JournalBackup.Comparison.MATCH,
            "only fictional records");

        // The person holding the phone handles Android authentication.
        startActivitySync(new Intent(context, BackupActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        tap("Set up automatic backups");
        tap("Cancel");
        expect(!AutomaticBackup.scheduled(context), "cancel leaves daily job off");
        tap("Set up automatic backups");
        tap("Choose two files");
        awaitBackupView("I saved the key", 300000);

        // Keep the generated test key in memory only. Never include it in test output.
        String[] key = new String[1];
        ui(() -> {
            TextView label = (TextView) lookup(view -> view instanceof TextView &&
                ((TextView)view).getText().toString().matches("[0-9a-f]{4}(-[0-9a-f]{4}){7}"));
            expect(label != null, "generated test key");
            key[0] = label.getText().toString();
        });
        tap("I saved the key");
        String submit = "Turn on and back up now";
        tap(submit);
        awaitBackupView("Check the entire recovery key.");
        fillBackupField("Full recovery key including hyphens", key[0]);
        fillBackupField("New backup password", "Fictional schedule check");
        tap(submit);
        awaitBackupView("Check the password length and make sure the passwords match.");
        expect(AutomaticBackup.load(context) == null, "invalid inputs keep schedule off");
        fillBackupField("Repeat password", "Fictional schedule check");
        tap(submit);
        awaitBackupView("Refresh backup status", 120000);
        checkSchedule(context, 0);
    }

    private void checkSchedule(Context context, int slot) throws Exception {
        android.app.job.JobInfo job = context.getSystemService(android.app.job.JobScheduler.class).getPendingJob(4101);
        expect(job != null && job.isPersisted() && job.isPeriodic() &&
            job.getIntervalMillis() == TimeUnit.DAYS.toMillis(1) &&
            job.getFlexMillis() == TimeUnit.HOURS.toMillis(4) && job.getRequiredNetwork() != null,
            "daily network job survives reboot");
        expect(context.getContentResolver().getPersistedUriPermissions().size() == 2, "two grants");
        JSONObject state = AutomaticBackup.load(context);
        expect("checked".equals(state.getString("status")) && state.getInt("last") == slot,
            "expected verified slot " + slot);
    }

    // Open both actual provider documents after the job has finished.
    private void checkDriveCopies(Context context, JSONObject state) throws Exception {
        for (int slot = 0; slot < 2; slot++) {
            android.net.Uri uri = android.net.Uri.parse(state.getString("file" + slot));
            byte[] encrypted = AutomaticBackup.file(context.getContentResolver(), uri).readBack();
            expect(BackupRotation.hash(encrypted).equals(state.getString("hash" + slot)), "provider readback");
            byte[] plain = BackupCrypto.open(encrypted, "Fictional schedule check".toCharArray(), false);
            JournalBackup copy = JournalBackup.decode(plain);
            SharedPreferences replies = context.getSharedPreferences("ai-summaries", Context.MODE_PRIVATE);
            expect(copy.review(data.notes, data.settings, replies).result() == JournalBackup.Comparison.MATCH,
                "scheduled file matches the synthetic journal");
        }
    }

    private void checkOffline(Context context) throws Exception {
        checkSchedule(context, 1);
        JSONObject before = AutomaticBackup.load(context);
        checkDriveCopies(context, before);
        // Simulate an unvalidated connection without disconnecting the person's phone.
        boolean retry = AutomaticBackup.runBackup(context, before.getString("id"), () -> true, () -> false);
        JSONObject after = AutomaticBackup.load(context);
        expect(retry && after.getString("status").equals("offline"), "request Android retry");
        expect(after.getLong("verified") == before.getLong("verified") && after.getInt("last") == 1,
            "offline does not advance success");
    }

    // Mimic a provider refusing to open B. Never fill a real Drive account.
    private void checkFullStorage(Context context, JSONObject state) throws Exception {
        BackupWrite.Destination[] files = new BackupWrite.Destination[2];
        for (int slot = 0; slot < 2; slot++) {
            android.net.Uri uri = android.net.Uri.parse(state.getString("file" + slot));
            BackupWrite.Destination real = AutomaticBackup.file(context.getContentResolver(), uri);
            files[slot] = new BackupWrite.Destination() {
                public byte[] readBack() throws java.io.IOException { return real.readBack(); }
                public java.io.OutputStream open() throws java.io.IOException {
                    throw new java.io.IOException("Test quota exceeded");
                }
            };
        }
        java.io.File marker = new java.io.File(context.getCacheDir(), "qa-quota-pending");
        long verified = state.getLong("verified");
        try {
            BackupRotation.write(state, files, new byte[]{1}, marker, () -> true, System.currentTimeMillis());
            throw new AssertionError("full storage was accepted");
        } catch (java.io.IOException failure) {
            expect("Test quota exceeded".equals(failure.getMessage()), "quota failure reached");
            expect(marker.exists() && state.getLong("verified") == verified && state.getInt("last") == 0,
                "failed write leaves warning and last success intact");
            expect(marker.delete(), "remove test marker");
        }
    }

    private void checkLostAccessAndDisable(Context context) throws Exception {
        checkSchedule(context, 0);
        JSONObject before = AutomaticBackup.load(context);
        checkDriveCopies(context, before);
        checkFullStorage(context, before);

        // Drop just the sandbox's grant for B and start a fresh attempt.
        String id = before.getString("id");
        android.net.Uri target = android.net.Uri.parse(before.getString("file1"));
        context.getContentResolver().releasePersistableUriPermission(target,
            Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        expect(!AutomaticBackup.runBackup(context, id, () -> true), "no blind retry after revocation");
        JSONObject failed = AutomaticBackup.load(context);
        expect("access".equals(failed.getString("status")) &&
            failed.getLong("verified") == before.getLong("verified"), "lost access preserves success time");

        startActivitySync(new Intent(context, BackupActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        tap("Turn off automatic backups");
        tap("Cancel");
        expect(AutomaticBackup.scheduled(context), "cancel keeps schedule");
        tap("Turn off automatic backups");
        tap("Turn off");
        awaitBackupView("Automatic backups are off.");
        checkDisabled(context, id);
    }

    private void checkDisabled(Context context, String id) throws Exception {
        expect(!AutomaticBackup.runBackup(context, id, () -> true), "late callback cannot retry");
        expect(!AutomaticBackup.scheduled(context) && AutomaticBackup.load(context) == null, "schedule removed");
        expect(context.getContentResolver().getPersistedUriPermissions().isEmpty(), "grants released");
        java.security.KeyStore keys = java.security.KeyStore.getInstance("AndroidKeyStore");
        keys.load(null);
        expect(!keys.containsAlias("enchiridion.automatic.v1"), "device key removed");
    }

    // The quick check uses a private document. The device phases use Android's actual picker.
    private void pdfEditor(Context context) throws Exception {
        boolean realPicker = !"pdf".equals(phase);
        if (realPicker) {
            app = (PdfPickerChecks) startActivitySync(new Intent(context, PdfPickerChecks.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        } else launch();
        java.lang.reflect.Method editor = JournalActivity.class.getDeclaredMethod("reportEditor",
            String.class, String.class, ReportDraft.class, Runnable.class, Runnable.class);
        editor.setAccessible(true);
        ui(() -> {
            try {
                editor.invoke(app, "Unused title", "Remove before export", null, null, (Runnable) () -> {});
            } catch (ReflectiveOperationException failure) { throw new AssertionError(failure); }
        });
        awaitBackupView("Summary to share");
        type("Summary to share", realPicker ? PdfPickerChecks.report() : "Only this fictional edit should appear.");
        tap("Save password-protected PDF");
        awaitBackupView("PDF password");
        type("PDF password", "Fictional PDF check");
        tap("Choose location");
        expectPdfError("Repeat PDF password", "Repeat the PDF password");
        tap("Cancel");
        awaitBackupView("Save password-protected PDF");
        tap("Save password-protected PDF");
        awaitBackupView("PDF password");
        ui(() -> expect(edit("PDF password").length() == 0, "cancel clears password"));
        type("PDF password", "Fictional PDF check");
        type("Repeat PDF password", "Fictional PDF check");

        if (realPicker) {
            tap("Choose location");
            PdfPickerChecks activity = (PdfPickerChecks) app;
            expect(activity.returned.await(4, TimeUnit.MINUTES), "picker returned");
            pdfQueue().submit(() -> {}).get(60, TimeUnit.SECONDS);
            activity.checkResult(phase);
            return;
        }
        android.content.IntentFilter filter = new android.content.IntentFilter(Intent.ACTION_CREATE_DOCUMENT);
        filter.addCategory(Intent.CATEGORY_OPENABLE);
        filter.addDataType("application/pdf");
        android.net.Uri uri = android.net.Uri.parse("content://" + context.getPackageName() + ".backup/fixture");
        ActivityMonitor picker = addMonitor(filter, new ActivityResult(Activity.RESULT_OK, new Intent().setData(uri)), true);
        java.io.File output = new java.io.File(context.getCacheDir(), "qa-roundtrip.enc");
        long before = output.lastModified();
        tap("Choose location");
        long deadline = SystemClock.elapsedRealtime() + 30000;
        while (output.lastModified() == before && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(100);
        expect(picker.getHits() == 1 && output.lastModified() != before, "new PDF in private document");
        removeMonitor(picker);
        java.util.concurrent.ExecutorService queue = pdfQueue();
        queue.submit(() -> {}).get(10, TimeUnit.SECONDS);
        try (com.tom_roush.pdfbox.pdmodel.PDDocument document =
                com.tom_roush.pdfbox.pdmodel.PDDocument.load(output, "Fictional PDF check")) {
            expect(document.isEncrypted() && document.getNumberOfPages() == 1, "saved encrypted edit");
            // Inspect the actual exported page, not just the text in the editor.
            String page = new com.tom_roush.pdfbox.text.PDFTextStripper().getText(document).replaceAll("\\s+", " ");
            expect(page.contains("Only this fictional edit should appear."), "edited text in PDF");
            expect(!page.contains("Remove before export") && !page.contains("Unused title"), "excluded text absent");
        }
    }

    private java.util.concurrent.ExecutorService pdfQueue() throws Exception {
        java.lang.reflect.Field worker = JournalActivity.class.getDeclaredField("PDF_WORK");
        worker.setAccessible(true);
        return (java.util.concurrent.ExecutorService) worker.get(null);
    }

    // Use the real menu and the fictional demo. Never open a report draft.
    private void sharingDemo() {
        launch();
        awaitBackupView("Menu");
        tap("Menu");
        tap("Sharing demo");
        awaitBackupView("Review a sample report");
        String approve = "I approve this sample copy for Sam Reed at Fern Practice";
        ui(() -> expect(!named("Create demo link").isEnabled(), "consent starts off"));
        tap(approve);
        tap("24 hours");
        ui(() -> expect(!named("Create demo link").isEnabled(), "expiry change resets consent"));
        tap(approve);
        tap("Create demo link");
        awaitBackupView("Manage access");
        awaitBackupView(ReportInvitation.HOST);
        tap("Replace demo link");
        tap("Cancel");
        ui(() -> expect(named("Try the old link") == null, "cancel leaves link active"));
        tap("Replace demo link");
        tap("Confirm");
        awaitBackupView("Link replaced. The old address no longer works.");
        tap("Try the old link");
        awaitBackupView("Access denied");
        tap("Done");
        for (String actor : new String[]{"Open as another practitioner", "Open as the clinic inbox"}) {
            tap(actor);
            awaitBackupView("Access denied");
            tap("Done");
        }
        tap("Open as Sam Reed");
        awaitBackupView("Sample report");
        tap("Done");
        awaitBackupView("Demo alert · Sam Reed opened the report");
        tap("Simulate a directory outage");
        awaitBackupView("Access paused");
        ui(() -> expect(named("Replace demo link") == null, "cannot replace while paused"));
        tap("Open as Sam Reed");
        awaitBackupView("Access denied");
        tap("Done");
        tap("Restore directory check");
        tap("Open as Sam Reed");
        awaitBackupView("Sample report");
        tap("Done");
        tap("Simulate a directory outage");
        tap("Show access alerts in this demo");
        tap("Revoke access");
        tap("Cancel");
        tap("Revoke access");
        tap("Confirm");
        awaitBackupView("Access revoked");
        tap("Open as Sam Reed");
        awaitBackupView("Access denied");
        tap("Done");
        ui(() -> expect(named("Demo alert · Access attempt blocked") == null, "alerts off"));
        for (String change : new String[]{"Sam leaves the practice", "Sam loses verification"}) {
            tap("Reset demo and clear history");
            tap(approve);
            tap("Create demo link");
            tap(change);
            awaitBackupView("Access ended");
            tap("Open as Sam Reed");
            awaitBackupView("Access denied");
            tap("Done");
            ui(() -> expect(named("Replace demo link") == null, "ended links cannot be reissued"));
        }
        tap("Reset demo and clear history");
        tap(approve);
        tap("Create demo link");
        tap("Simulate expiry");
        tap("Open as Sam Reed");
        awaitBackupView("Access denied");
        tap("Done");
        tap("Close demo");
        awaitBackupView("Menu");
    }

    // This separate, fictional test build can drive its own Wi-Fi screen.
    // The owner package has neither this runner nor a pairing-code export.
    private void chooseVisitAction(String label) {
        awaitBackupView(label, 25000);
        tap(label);
    }

    private void collaborativeVisit() {
        if (phase.contains("maya")) {
            chooseVisitAction("Suggest twice this week");
            awaitBackupView("Waiting for Sam to agree to your change.");
        } else {
            chooseVisitAction("Accept this goal");
        }
        chooseVisitAction("Share one completion with Sam");
        awaitBackupView("Stop sharing progress");
        chooseVisitAction("Share earlier summary for comparison");
        awaitBackupView("Stop the comparison");
        chooseVisitAction("Allow preparation for this visit");
        awaitBackupView("Withdraw preparation permission");
        long until = SystemClock.elapsedRealtime() + 20000;
        boolean[] seen = {false};
        while (!seen[0] && SystemClock.elapsedRealtime() < until) {
            ui(() -> seen[0] = lookup(v -> v instanceof TextView
                && ((TextView)v).getText().toString().startsWith("Sam requested 1 brief.")) != null);
            SystemClock.sleep(100);
        }
        expect(seen[0], "patient sees preparation use");
        chooseVisitAction("Withdraw preparation permission");
        awaitBackupView("Allow preparation for this visit");
        chooseVisitAction("Stop sharing progress");
        awaitBackupView("Share one completion with Sam");
        chooseVisitAction("Stop the comparison");
        awaitBackupView("Share earlier summary for comparison");
        if (phase.contains("maya")) {
            tap("Cancel visit and end access");
            awaitBackupView("Visit cancelled. Access ended.");
        } else {
            tap("Move visit and end access");
            awaitBackupView("Visit moved. A new approval is required.");
        }
    }

    // The two periods are already in Riley's approved report. The other
    // phone leaves the screen while this patient negotiates a goal.
    private void rileyPilot() {
        chooseVisitAction("Suggest twice this week");
        chooseVisitAction("Share one completion with Sam");
        awaitBackupView("Stop sharing progress");
        chooseVisitAction("Allow preparation for this visit");
        long until = SystemClock.elapsedRealtime() + 25000;
        boolean[] seen = {false};
        while (!seen[0] && SystemClock.elapsedRealtime() < until) {
            ui(() -> seen[0] = lookup(v -> v instanceof TextView &&
                ((TextView)v).getText().toString().startsWith("Sam requested 2 briefs.")) != null);
            SystemClock.sleep(120);
        }
        expect(seen[0], "Riley sees both preparation requests");
        chooseVisitAction("Withdraw preparation permission");
        awaitBackupView("Allow preparation for this visit");
        chooseVisitAction("Stop sharing progress");
        awaitBackupView("Share one completion with Sam");
        awaitBackupView("The practice dashboard is off. Sam can still read your approved report.",20000);
        SystemClock.sleep(1000);
        if ("T450H".equals(android.os.Build.MODEL)) {
            tap("Move visit and end access");
            awaitBackupView("Visit moved. A new approval is required.");
        } else {
            tap("Cancel visit and end access");
            awaitBackupView("Visit cancelled. Access ended.");
        }
    }

    private void wirelessTrial() {
        launch();
        awaitBackupView("Menu");
        tap("Menu");
        tap("Fern Practice");
        boolean riley = phase.contains("riley");
        String patient = riley ? "Riley Hart  ·  Eight weeks" :
                phase.contains("maya") ? "Maya Chen  ·  Sleep" : "Noah Bell  ·  Walking";
        awaitBackupView(patient);
        tap(patient);
        awaitBackupView("Enter this code in the computer inbox");
        ui(() -> {
            TextView code = (TextView) lookup(view -> view instanceof TextView
                && ((TextView)view).getText().toString().matches("[0-9]{3} [0-9]{4} [0-9]{4}"));
            expect(code != null, "Wi-Fi pairing screen");
            Bundle status = new Bundle();
            status.putString("testPair", code.getText().toString().replace(" ", ""));
            sendStatus(1, status);
        });
        String share = "Share with Fern Practice";
        String approve = "I approve this copy for Sam Reed at Fern Practice";
        awaitBackupView(share, 30000);
        ui(() -> expect(!named(share).isEnabled(), "consent starts off"));
        ui(() -> expect(((android.widget.RadioButton) named("60 minutes")).isChecked(), "one-hour default"));
        tap(approve);
        tap(phase.endsWith("-expire") ? "5 minutes" : "15 minutes");
        ui(() -> expect(!named(share).isEnabled(), "duration change clears consent"));
        if (!phase.endsWith("-expire")) tap("60 minutes");
        tap(approve);
        String summary = riley ? "Include both four-week summaries" : "Include the seven-day summary";
        tap(summary);
        ui(() -> expect(!named(share).isEnabled(), "consent clears when changing summary"));
        if (phase.endsWith("-short")) tap(summary);
        tap(approve);
        tap(share);
        awaitBackupView("Report shared");
        awaitBackupView("Sam Reed opened this report at Fern Practice.", 30000);
        if (phase.endsWith("-chat")) {
            chooseVisitAction("Allow ChatGPT for this visit");
            awaitBackupView("Sam reviewed the ChatGPT brief", 120000);
            chooseVisitAction("Stop ChatGPT access");
            awaitBackupView("Allow ChatGPT for this visit");
            SystemClock.sleep(1500);
        }
        if (phase.endsWith("-expire")) {
            awaitBackupView("Access ended",320000);
        } else if (phase.endsWith("-pilot")) {
            rileyPilot();
        } else if (phase.endsWith("-goals")) {
            collaborativeVisit();
        } else if (phase.endsWith("-close")) {
            // Simulate leaving the activity while the report is still available.
            ui(() -> {
                android.content.Context current = named("Withdraw access").getContext();
                while (!(current instanceof Activity) && current instanceof ContextWrapper)
                    current = ((ContextWrapper)current).getBaseContext();
                ((Activity)current).finish();
            });
            awaitBackupView("Menu");
        } else {
            tap("End Sam’s access to this report");
            tap("Withdraw access");
            awaitBackupView("Access withdrawn");
        }
    }

    // Only the field journal reaches this path. Check both original files before
    // offering the normal on-screen retry. Never supply a device credential.
    private void fieldRetry(Context c, boolean simulated) throws Exception {
        FieldChecks.run(c, "before-retry");
        Intent intent = new Intent(c, BackupActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        Activity screen = startActivitySync(intent);
        ActivityMonitor confirmation = new ActivityMonitor() {
            @Override public ActivityResult onStartActivity(Intent request) {
                if ("android.app.action.CONFIRM_DEVICE_CREDENTIAL".equals(request.getAction()))
                    return new ActivityResult(Activity.RESULT_OK, null);
                return null;
            }
        };
        if (simulated) addMonitor(confirmation);
        try {
            awaitBackupView("Back up now");
            ui(() -> expect(lookup(v -> v instanceof TextView && ((TextView)v).getText()
                .toString().startsWith("Latest backup unconfirmed.")) != null, "recovery guidance"));
            tap("Back up now");
            awaitBackupWork("Verified backup A. Your storage app handles syncing.");
            FieldChecks.run(c, "verify-next");
        } finally {
            if (simulated) removeMonitor(confirmation);
            ui(screen::finish);
        }
    }

    // Only the dedicated offline package can seed or remove these synthetic replies.
    private void checkPersonalReplies(Context c, boolean restart) throws Exception {
        SharedPreferences replies = c.getSharedPreferences("ai-summaries", Context.MODE_PRIVATE);
        SharedPreferences marker = c.getSharedPreferences("qa-reply-process", Context.MODE_PRIVATE);
        if (restart) {
            int previous = marker.getInt("pid", -1);
            expect(previous > 0 && previous != android.os.Process.myPid(), "fresh process");
            expect("[]".equals(replies.getString("summaries", "")), "deletion survived restart");
        } else {
            expect(!marker.contains("pid"), "finish earlier check first");
            JournalBackup fixture = ReplacementChecks.fixture(c);
            JSONObject document = new JSONObject(new String(fixture.bytes(), java.nio.charset.StandardCharsets.UTF_8));
            document.getJSONArray("summaries").put(new JSONObject().put("date", "2024-03-01")
                .put("question", "Fictional question").put("text", "Fictional answer"));
            JournalBackup incoming = JournalBackup.decode(document.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            incoming.restore(data.notes, data.settings, replies);
            expect(incoming.review(data.notes, data.settings, replies).result() == JournalBackup.Comparison.MATCH,
                "connected fixture restored without account settings");
        }
        expect(!replies.contains("enabled"), "no consent imported");
        expect(data.settings.edit().putBoolean("tourSeen", true).commit(), "skip tour");
        Map<String, ?> notes = data.notes.getAll();
        expect(!notes.isEmpty(), "journal present");
        launch();
        try {
            tap("Menu"); tap("Privacy and data");
            ui(() -> expect(named("Optional ChatGPT") == null && named("Practice sharing") == null,
                "no connected guidance"));
            tap("Review saved replies");
            if (!restart) {
                tap("View reply");
                ui(() -> expect(named("Fictional question") != null && named("Fictional answer") != null
                    && named("Ask a follow-up") == null, "offline question and answer"));
                tap("Delete summary"); tap("Cancel");
                expect(new JSONArray(replies.getString("summaries", "[]")).length() == 2, "cancel preserved both");
                tap("View reply"); tap("Delete summary"); tap("Delete");
                expect(new JSONArray(replies.getString("summaries", "[]")).length() == 1, "single deletion");
                tap("View reply");
                ui(() -> expect(named("Sample") != null && named("Share summary") == null, "ordinary reply stays local"));
                tap("Delete summary"); tap("Delete");
            }
            awaitControl("No saved replies on this phone.");
            expect(notes.equals(data.notes.getAll()) && !replies.contains("enabled"), "journal and consent unchanged");
            expect(new JSONObject(new String(JournalBackup.capture(data.notes, data.settings, replies).bytes(),
                java.nio.charset.StandardCharsets.UTF_8)).getJSONArray("summaries").length() == 0, "future backup excludes replies");
            if (restart) expect(marker.edit().remove("pid").commit(), "complete restart check");
            else expect(marker.edit().putInt("pid", android.os.Process.myPid()).commit(), "remember process");
        } finally {
            ui(() -> app.finish());
        }
    }

    // Exercise real navigation with the restored fictional history, without a network account.
    // In the offline fixture, walk all four steps from both ends of the page.
    // Scroll the selected control into view so the owner can follow the test.
    private void checkPeriodShortcuts() throws Exception {
        for (String position : new String[]{"top", "bottom"}) {
            launch();
            try {
                // Use a distinct fictional day. At year end this also exercises
                // a week that starts in December and continues into January.
                LocalDate selected = LocalDate.now().plusDays(3);
                for (int day = 0; day < 3; day++) tap("Next");
                final String writing = "Fictional period navigation check";
                boolean wrote = false;
                if ("top".equals(position) && !data.notes.contains(Period.DAY.key(selected))
                        && !data.hasDraft(Period.DAY, selected)) {
                    ui(() -> {
                        EditText field = (EditText) lookup(v -> v instanceof EditText && "writing/body".equals(v.getTag()));
                        expect(field != null, "daily writing available");
                        field.setText(writing);
                    });
                    wrote = true;
                }
                // On a repeat, compare the original writing without overwriting it.
                final String expected = wrote ? writing : data.read(Period.DAY, selected).optString("body");
                boolean returning = false;
                for (Period target : new Period[]{Period.WEEK, Period.MONTH, Period.QUARTER, Period.YEAR,
                        Period.QUARTER, Period.MONTH, Period.WEEK, Period.DAY}) {
                    final String prefix = returning ? "smaller-period-" : "larger-period-";
                    ui(() -> {
                        View top = lookup(v -> (prefix + "top").equals(v.getTag()));
                        View bottom = lookup(v -> (prefix + "bottom").equals(v.getTag()));
                        expect(top != null && bottom != null, "both shortcuts");
                        expect(((View) top.getParent()).getTop() < ((View) bottom.getParent()).getTop(), "shortcut order");
                        View control = "top".equals(position) ? top : bottom;
                        expect(("Go to " + target.label).contentEquals(((Button) control).getText()), "next level");
                        control.requestRectangleOnScreen(new android.graphics.Rect(0,0,control.getWidth(),control.getHeight()),true);
                    });
                    SystemClock.sleep(3000);
                    ui(() -> {
                        View control = lookup(v -> (prefix + position).equals(v.getTag()));
                        expect(control.getGlobalVisibleRect(new android.graphics.Rect()), "shortcut visible");
                        control.performClick();
                    });
                    waitForIdleSync();
                    if (target == Period.DAY) {
                        ui(() -> {
                            EditText body = (EditText) lookup(v -> "writing/body".equals(v.getTag()));
                            expect(body != null && expected.contentEquals(body.getText()), "returned to selected daily writing");
                            String dateLabel = "Open daily calendar, " + selected.format(DateTimeFormatter.ofPattern("EEEE, d MMMM"))
                                + (selected.getYear() == LocalDate.now().getYear() ? "" : " " + selected.getYear());
                            expect(named(dateLabel) != null, "returned to selected day");
                        });
                    } else awaitControl(target.title(selected));
                    if (target == Period.YEAR) {
                        returning = true;
                        ui(() -> expect(lookup(v -> String.valueOf(v.getTag()).startsWith("larger-period-")) == null,
                            "Yearly has no larger period"));
                    }
                    if (target == Period.WEEK)
                        expect(expected.equals(data.read(Period.DAY, selected).optString("body")), "daily writing persisted");
                }
                ui(() -> expect(lookup(v -> String.valueOf(v.getTag()).startsWith("smaller-period-")) == null,
                    "Daily has no smaller period"));
                SystemClock.sleep(2500);
            } finally { ui(() -> app.finish()); waitForIdleSync(); }
        }
    }

    private void checkPersonalScreens() {
        launch();
        try {
            tap("Menu");
            ui(() -> expect(named("AI summaries") == null && named("Ask My Journal") == null,
                "connected menu actions hidden"));
            tap("App tour");
            for (String title : new String[]{"Start your journal", "Log a meal and mood", "Write a sentence",
                    "Look for patterns", "Choose your settings"}) {
                awaitControl(title);
                ui(() -> {
                    expect(lookup(v -> v instanceof TextView && ((TextView)v).getText().toString()
                        .matches("(?s).*(ChatGPT|made-up entries|fictional entries).*")) == null, "personal tour text");
                    if ("Choose your settings".equals(title)) return;
                    View next = lookup(v -> v instanceof TextView && "Next".contentEquals(((TextView)v).getText())
                        && v.getParent() instanceof LinearLayout && v.getParent().getParent().getParent().getParent() instanceof JournalTour);
                    expect(next != null, "next tour page");
                    next.performClick();
                });
            }
            tap("Keep settings");
            tap("Menu"); tap("Help and troubleshooting"); awaitControl("Find a pattern");
            ui(() -> expect(named("Test ChatGPT") == null && lookup(v -> v instanceof TextView
                && ((TextView)v).getText().toString().endsWith(" · Personal")) != null, "Personal help"));
            tap("Close");
            tap("Insights"); awaitControl("Year by year");
            ui(() -> expect(named("AI summaries") == null, "local insights only"));
            tap("Year by year"); awaitControl("Explore 2024");
            // The imported fixture has writing, but no numeric tracker values.
            tap("Explore 2024"); awaitControl("Choose free writing");
            tap("Choose free writing"); awaitControl("Select dates to read your writing on this phone.");
            ui(() -> expect(named("Ask about this year") == null && named("Monthly chart") == null,
                "writing only, no connected question or invented chart"));
        } finally {
            ui(() -> app.finish());
        }
    }

    // Observe the real keyboard on the test phone, without changing device settings.
    private void awaitDraftKeyboard(String search, boolean visible) {
        boolean[] matched = {false};
        for (int attempt = 0; attempt < 60 && !matched[0]; attempt++) {
            ui(() -> {
                android.view.WindowInsets insets = edit(search).getRootWindowInsets();
                matched[0] = insets != null && insets.isVisible(android.view.WindowInsets.Type.ime()) == visible;
            });
            if (!matched[0]) SystemClock.sleep(100);
        }
        expect(matched[0], visible ? "draft keyboard opens" : "draft keyboard hidden");
    }

    private void focusDraftSearch(String search) {
        ui(() -> expect(edit(search).requestFocus(), "focus draft search"));
        // A dialog can have a focused field before Android connects its input method.
        // Request the keyboard once the field is active, then verify real visibility separately.
        boolean[] requested = {false};
        for (int attempt = 0; attempt < 60 && !requested[0]; attempt++) {
            ui(() -> {
                EditText query = edit(search);
                android.view.inputmethod.InputMethodManager keyboard =
                    query.getContext().getSystemService(android.view.inputmethod.InputMethodManager.class);
                if (query.hasWindowFocus() && query.hasFocus() && keyboard.isActive(query)) {
                    requested[0] = keyboard.showSoftInput(query,
                        android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
                }
            });
            if (!requested[0]) SystemClock.sleep(100);
        }
        expect(requested[0], "draft search connected to the keyboard");
        awaitDraftKeyboard(search, true);
    }

    private void checkDraftSearch(String search, String description) {
        ui(() -> {
            EditText query = edit(search);
            if ("draft-large".equals(phase))
                expect(query.getResources().getConfiguration().fontScale == 2f, "double draft text scale");
            expect(!query.hasFocus(), "list starts with no typing focus");
            int options = query.getImeOptions();
            int privacy = android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
                | android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI;
            expect((options & privacy) == privacy, "private keyboard flags retained");
            expect((options & android.view.inputmethod.EditorInfo.IME_MASK_ACTION)
                == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH, "keyboard offers search");
        });
        awaitDraftKeyboard(search, false);
        focusDraftSearch(search);
        type(search, "No such draft");
        awaitControl("No matching names. Try another name or clear the search.");
        tap("Clear search");
        awaitDraftKeyboard(search, false);
        awaitControl("Open Different");
        focusDraftSearch(search);
        type(search, "VISIT");
        ui(() -> edit(search).onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH));
        awaitDraftKeyboard(search, false);
        awaitControl("Showing 2 of 3 drafts");
        ui(() -> {
            expect(!edit(search).hasFocus() && "VISIT".contentEquals(edit(search).getText()), "keep the query");
            expect(named("Showing 2 of 3 drafts").getAccessibilityLiveRegion()
                == View.ACCESSIBILITY_LIVE_REGION_POLITE, "announce result count");
            for (String name : new String[]{"Clear search", "Open " + description, "Delete draft 1", "Delete draft 2"}) {
                TextView action = (TextView) named(name);
                expect(action != null && action.isShown() && action.getLayout() != null, "laid out draft action");
                int height = action.getHeight() - action.getCompoundPaddingTop() - action.getCompoundPaddingBottom();
                expect(action.getLayout().getHeight() <= height, "full draft action height");
                expect(action.getHeight() >= Math.round(48 * action.getResources().getDisplayMetrics().density),
                    "draft touch target");
                for (int line = 0; line < action.getLineCount(); line++)
                    expect(action.getLayout().getEllipsisCount(line) == 0, "unabridged draft action");
            }
        });
    }

    private void reportDraftStep(String step) {
        Bundle progress = new Bundle();
        progress.putString("draftReader", step);
        sendStatus(1, progress);
    }

    private boolean draftReaderActive() {
        android.view.accessibility.AccessibilityManager manager =
            app.getSystemService(android.view.accessibility.AccessibilityManager.class);
        return manager.isTouchExplorationEnabled() && manager.getEnabledAccessibilityServiceList(
            android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_SPOKEN).stream()
            .anyMatch(service -> service.getId().startsWith("com.google.android.marvin.talkback/"));
    }

    // The operator starts TalkBack only while the fictional list is in front.
    // Do not change device settings in the app or read personal journal text.
    private void checkSpokenDrafts(ReportDraft first, ReportDraft second) {
        ui(() -> expect(named("Open draft 1 · Visit").hasWindowFocus(), "test list in front"));
        reportDraftStep("ready");
        try {
            for (int i = 0; i < 150 && !draftReaderActive(); i++) SystemClock.sleep(200);
            expect(draftReaderActive(), "TalkBack with touch exploration");
            SystemClock.sleep(10000);
            focusDraftAction("Open draft 1 · Visit", first, 1);
            focusDraftAction("Delete draft 1", first, 1);
            focusDraftAction("Open draft 2 · Visit", second, 2);
            ui(() -> {
                View open = named("Open draft 2 · Visit");
                expect(open.hasWindowFocus() && open.isAccessibilityFocused(), "second Open still focused");
                expect(open.performAccessibilityAction(
                    android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK, null), "open via reader");
            });
            awaitControl("Summary to share");
            ui(() -> expect(second.text.contentEquals(edit("Summary to share").getText()),
                "reader opened only the chosen copy"));
            SystemClock.sleep(2500);
        } finally {
            reportDraftStep("finished");
            // Keep the fictional screen in front while the operator restores the reader.
            for (int i = 0; i < 75 && draftReaderActive(); i++) SystemClock.sleep(200);
        }
    }

    private void focusDraftAction(String label, ReportDraft draft, int number) {
        ui(() -> {
            View target = named(label);
            expect(target != null && target.hasWindowFocus(), "draft button in front");
            target.requestRectangleOnScreen(new android.graphics.Rect(0, 0, target.getWidth(), target.getHeight()), true);
        });
        SystemClock.sleep(400);
        ui(() -> {
            View target = named(label);
            expect(target.hasWindowFocus() && target.getGlobalVisibleRect(new android.graphics.Rect()),
                "draft action visible");
            String action = label.startsWith("Open") ? "Open " : "Delete ";
            String description = target.getContentDescription().toString();
            expect(description.startsWith(action + "draft " + number + " · " + draft.title)
                && !description.contains(draft.text) && !description.contains(draft.key), "identify without report body");
            expect(Button.class.getName().contentEquals(target.getAccessibilityClassName()), "button role");
            if (!target.isAccessibilityFocused()) target.performAccessibilityAction(
                android.view.accessibility.AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
            expect(target.isAccessibilityFocused(), "reader on chosen action");
        });
        reportDraftStep(label);
        SystemClock.sleep(7600);
    }

    // Only the dedicated offline companion runs these two phases. The second process
    // must read the encrypted file because the first process removes the source rows.
    private static final String DRAFT_FILE = "qa-fictional-drafts.enc";
    private static final String DRAFT_PASSWORD = "Fictional report exercise only";

    private void packDrafts(Context context, SharedPreferences store, ReportDraft first, ReportDraft second,
            ReportDraft other)
            throws Exception {
        SharedPreferences settings = context.getSharedPreferences("qa-report-settings", Context.MODE_PRIVATE);
        SharedPreferences ai = context.getSharedPreferences("qa-report-ai", Context.MODE_PRIVATE);
        expect(settings.getAll().isEmpty() && ai.getAll().isEmpty(), "empty companion preferences");
        expect(store.edit().clear().putString(first.key, first.json()).putString(second.key, second.json())
            .putString(other.key, other.json()).commit(), "save three fictional copies");
        JournalBackup snapshot = JournalBackup.capture(store, settings, ai);
        byte[] encrypted = BackupCrypto.sealChecked(snapshot.bytes(), DRAFT_PASSWORD.toCharArray(),
            BackupCrypto.newKey());
        try (java.io.FileOutputStream output = context.openFileOutput(DRAFT_FILE, Context.MODE_PRIVATE)) {
            output.write(encrypted);
        }
        expect(context.getFileStreamPath(DRAFT_FILE).length() == encrypted.length, "complete backup file");
    }

    private void recoverDrafts(Context context, SharedPreferences store, ReportDraft first,
            ReportDraft second, ReportDraft other) throws Exception {
        SharedPreferences settings = context.getSharedPreferences("qa-report-settings", Context.MODE_PRIVATE);
        SharedPreferences ai = context.getSharedPreferences("qa-report-ai", Context.MODE_PRIVATE);
        expect(store.getAll().isEmpty(), "source drafts absent after restart");
        byte[] encrypted = JournalBackup.read(context.openFileInput(DRAFT_FILE));
        byte[] plain = BackupCrypto.open(encrypted, DRAFT_PASSWORD.toCharArray(), false);
        JournalBackup backup;
        try {
            backup = JournalBackup.decode(plain);
        } finally {
            java.util.Arrays.fill(plain, (byte)0);
        }
        String inventory = backup.inventory();
        expect(inventory.contains("3 report draft(s)") && !inventory.contains(first.title)
            && !inventory.contains(first.text) && !inventory.contains(second.text), "private count only");

        // Phone-only records must be reviewed before adding anything from this file.
        ReportDraft local = ReportDraft.create("Only here", "Another example");
        expect(store.edit().putString(local.key, local.json()).commit(), "phone-only report");
        expect(backup.review(store, settings, ai).result() == JournalBackup.Comparison.DIFFERENT,
            "extra report blocks automatic recovery");
        try {
            backup.restore(store, settings, ai);
            throw new AssertionError("accepted a phone-only report");
        } catch (JournalBackup.Conflict expected) {
            expect(store.getAll().size() == 1 && local.json().equals(store.getString(local.key, null)),
                "phone-only report kept intact");
        }

        // A newer version arriving after preview must stop the entire restore.
        expect(store.edit().remove(local.key).putString(other.key, other.json()).commit(), "one matching report");
        JournalBackup.Review preview = backup.review(store, settings, ai);
        expect(preview.result() == JournalBackup.Comparison.MISSING
            && preview.missing.equals(java.util.EnumSet.of(JournalBackup.Part.REPORTS)), "only reports missing");
        expect(store.edit().putString(first.key, first.edit("Newer local report").json()).commit(), "late edit");
        Map<String, ?> changed = new HashMap<>(store.getAll());
        try {
            backup.restore(store, settings, ai, preview);
            throw new AssertionError("overwrote a newer report");
        } catch (JournalBackup.Conflict expected) {
            expect(changed.equals(store.getAll()), "conflict preserved every row and made no partial additions");
        }

        // Remove only the simulated conflict and approve a fresh comparison.
        expect(store.edit().remove(first.key).commit(), "reset fictional conflict");
        JournalBackup.Review fresh = backup.review(store, settings, ai);
        expect(fresh.result() == JournalBackup.Comparison.MISSING, "fresh comparison");
        backup.restore(store, settings, ai, fresh);
        expect(store.getAll().size() == 3 && first.json().equals(store.getString(first.key, null))
            && second.json().equals(store.getString(second.key, null))
            && other.json().equals(store.getString(other.key, null)), "recover both copies alongside unrelated report");
        expect(backup.review(store, settings, ai).result() == JournalBackup.Comparison.MATCH,
            "no missing copies after recovery");
        expect(settings.getAll().isEmpty() && ai.getAll().isEmpty(), "no settings or AI records added");
    }

    // Exercise two different reports with the same private name and timestamp.
    // Use a separate fixture so even confirmed deletion cannot touch regular notes.
    private void checkDraftChoice(Context context) throws Exception {
        expect("au.equinoxsolstice.enchiridion.personal.journalqa".equals(context.getPackageName()),
            "dedicated test package only");
        expect(context.checkSelfPermission("android.permission.INTERNET") != 0, "offline test only");
        data = new JournalData(context);
        Map<String, ?> original = new HashMap<>(data.notes.getAll());
        SharedPreferences store = context.getSharedPreferences("qa-draft-choice", Context.MODE_PRIVATE);
        boolean hadTour = data.settings.contains("tourSeen");
        boolean seen = data.settings.getBoolean("tourSeen", false);
        String key = ReportDraft.PREFIX + "00000000-0000-0000-0000-00000000000";
        String time = "2026-12-28T03:45:00Z";
        ReportDraft first = new ReportDraft(key + "1", "Visit", "Morning walk. Remove this detail.", time);
        ReportDraft second = new ReportDraft(key + "2", "Visit", "Second fictional copy", time);
        ReportDraft other = new ReportDraft(key + "3", "Different", "Unrelated example", time);
        String search = "Find by private name";
        try {
            expect(data.settings.edit().putBoolean("tourSeen", true).commit(), "skip tour");
            if ("draft-properties".equals(phase)) {
                PdfChecks.checkReportProperties(context);
                expect(original.equals(data.notes.getAll()), "PDF check leaves notes unchanged");
                return;
            }
            if ("draft-pack".equals(phase)) {
                packDrafts(context, store, first, second, other);
                expect(original.equals(data.notes.getAll()), "regular data unchanged after backup");
                return;
            }
            if ("draft-recover".equals(phase)) {
                try {
                    recoverDrafts(context, store, first, second, other);
                } finally {
                    expect(context.deleteFile(DRAFT_FILE), "remove fictional backup");
                }
            } else {
                expect(store.edit().clear().putString(first.key, first.json()).putString(second.key, second.json())
                    .putString(other.key, other.json()).commit(), "three fictional copies");
            }
            Map<String, ?> before = new HashMap<>(store.getAll());
            launch();
            // A newly started process may still be waiting for the screen to wake.
            awaitControl("Today");
            useTestJournal(context, store);
            tap("Menu"); tap("Report drafts");
            awaitControl(search);
            DraftListItem secondRow = new DraftListItem(second, 2, ZoneId.systemDefault());
            String description = secondRow.actionDescription(true);
            if ("draft-large".equals(phase) || "draft-keyboard".equals(phase)) {
                checkDraftSearch(search, description);
            } else {
                type(search, "VISIT");
                awaitControl("Showing 2 of 3 drafts");
            }
            ui(() -> {
                expect(named("Open draft 1 · Visit") != null && named("Open draft 2 · Visit") != null,
                    "different Open buttons for copies with a matching name");
                expect(named("Open draft 2 · Visit") == named("Open " + description), "matching Open description");
                expect(named("Delete draft 1") != null && named("Delete draft 2") != null, "distinct actions");
                expect(named("Delete draft 2") == named("Delete " + description), "same spoken and visual target");
                expect(named("Open Different") == null, "unrelated row filtered out");
            });
            if ("draft-spoken".equals(phase)) {
                checkSpokenDrafts(first, second);
                expect(before.equals(store.getAll()), "reader made no edits");
                expect(original.equals(data.notes.getAll()), "regular journal unchanged");
                return;
            }
            tap("Delete draft 2");
            awaitControl("Delete report draft?");
            ui(() -> expect(lookup(view -> {
                if (!(view instanceof TextView)) return false;
                String message = ((TextView)view).getText().toString();
                return message.startsWith(secondRow.saved + "\n" + second.title) && message.contains("Another draft has this name")
                    && !message.contains(first.text) && !message.contains(second.text);
            }) != null, "confirmation identifies copy without report text"));
            tap("Cancel");
            expect(before.equals(store.getAll()), "cancel preserves all copies");
            ui(() -> expect("VISIT".contentEquals(edit(search).getText()), "cancel retains filter"));
            tap("Delete draft 2"); tap("Delete");
            awaitControl("Showing 1 of 2 drafts");
            expect(!store.contains(second.key) && first.json().equals(store.getString(first.key, null))
                && other.json().equals(store.getString(other.key, null)), "only selected copy removed");
            ui(() -> expect("VISIT".contentEquals(edit(search).getText()) && named("Open Different") == null,
                "confirmed removal retains filter"));
            if ("draft-export".equals(phase) || "draft-recover".equals(phase)) {
                // Edit the surviving copy for this handoff only. Intercept the chooser in the test.
                Map<String, ?> saved = new HashMap<>(store.getAll());
                tap("Open Visit");
                awaitControl("Summary to share");
                ui(() -> {
                    expect(first.text.contentEquals(edit("Summary to share").getText()), "correct surviving text");
                    expect(first.title.contentEquals(edit("Private draft name").getText()), "private name retained");
                });
                checkChangedDraft(store, first);
                checkEditedExport("Morning walk. Reviewed copy.");
                expect(saved.equals(store.getAll()), "export leaves the saved originals alone");
                expect(original.equals(data.notes.getAll()), "regular data unchanged after export");
                return;
            }
            tap("Clear search");
            awaitControl("Open Different");
            tap("Delete Visit");
            expect(store.edit().putString(first.key, first.edit("Changed while confirming").json()).commit(),
                "simulate changed record");
            tap("Delete");
            expect("Changed while confirming".equals(ReportDraft.read(first.key, store.getString(first.key, null)).text),
                "stale confirmation refused");
            expect(original.equals(data.notes.getAll()), "regular data unchanged");
        } finally {
            if (app != null) ui(() -> app.finish());
            SharedPreferences.Editor settings = data.settings.edit();
            if (hadTour) settings.putBoolean("tourSeen", seen);
            else settings.remove("tourSeen");
            expect(settings.commit() && store.edit().clear().commit(), "remove fixtures and restore settings");
        }
    }

    @Override public void onStart() {
        Bundle result=new Bundle();
        try {
            Context c=getTargetContext();
            if ("logged-list".equals(phase) || "logged-large".equals(phase) || "logged-spoken".equals(phase)) {
                checkLoggedEntries(c);
                result.putString("checks", "Passed " + phase + " with " + steps + " checks");
                finish(Activity.RESULT_OK, result);
                return;
            }
            if (REMINDER_QA.equals(c.getPackageName())) {
                expect(Arrays.asList("channel-denied", "channel-enabled", "channel-blocked", "channel-large")
                    .contains(phase), "reminder channel test only");
                checkReminderChannel(c);
                result.putString("checks", "Passed " + phase + " with " + steps + " checks");
                finish(Activity.RESULT_OK, result);
                return;
            }
            if ("reminder-options".equals(phase) || "reminder-large".equals(phase)) {
                checkReminderOptions(c);
                result.putString("checks", "Passed " + phase + " with " + steps + " checks");
                finish(Activity.RESULT_OK, result);
                return;
            }
            if ("draft-choice".equals(phase) || "draft-export".equals(phase) || "draft-spoken".equals(phase)
                    || "draft-pack".equals(phase) || "draft-recover".equals(phase) || "draft-properties".equals(phase)
                    || "draft-keyboard".equals(phase) || "draft-large".equals(phase)) {
                checkDraftChoice(c);
                result.putString("checks", "Passed " + phase + " with " + steps + " checks");
                finish(Activity.RESULT_OK, result);
                return;
            }
            if ("journal-flow".equals(phase) || "large-journal".equals(phase)
                    || "search-options".equals(phase) || "search-large".equals(phase)
                    || "pdf-device-lock".equals(phase)
                    || "mixed-results".equals(phase) || "mixed-large".equals(phase)
                    || "save-interruption".equals(phase) || "save-reopen".equals(phase)
                    || "everyday-writing".equals(phase) || "large-writing".equals(phase)
                    || "reader-navigation".equals(phase) || "spoken-journal".equals(phase)
                    || "voice-entry".equals(phase) || microphoneTest()) {
                String packageName = c.getPackageName();
                expect(PILOT_QA.equals(packageName)
                    || "au.equinoxsolstice.enchiridion.personal.journalqa".equals(packageName), "isolated app only");
                expect(c.checkSelfPermission("android.permission.INTERNET") != 0, "offline test only");
                data = new JournalData(c);
                if ("voice-entry".equals(phase) || microphoneTest()) checkVoiceEntry(c);
                else if (phase.startsWith("save-")) checkInterruptedWriting(c, "save-reopen".equals(phase));
                else checkJournalFlow(c);
                result.putString("checks", "Passed " + phase + " with " + steps + " checks");
                finish(Activity.RESULT_OK, result);
                return;
            }
            if (MigrationChecks.accepts(c)) {
                if ("scheduled-picker".equals(phase)) {
                    DriveCheckActivity.receiveScheduled(this, c, result, expectedDriveHash, expectedDriveName);
                    finish(Activity.RESULT_OK, result);
                    return;
                }
                data = new JournalData(c);
                MigrationChecks.run(c, data, phase);
                if ("verify".equals(phase)) {
                    launch();
                    try {
                        tap("Menu");
                        ui(() -> expect(named("Ask My Journal") == null && named("AI summaries") == null,
                            "offline menu after migration"));
                        tap("Privacy and data"); tap("Review saved replies"); tap("View reply");
                        awaitControl("Sample");
                        ui(() -> expect(named("Share summary") == null, "offline reply only"));
                    } finally { ui(() -> app.finish()); }
                }
                result.putString("checks", "Passed migration " + phase);
                finish(Activity.RESULT_OK, result);
                return;
            }
            if (FieldChecks.isFieldApp(c)) {
                if ("foreground".equals(phase) || "foreground-simulated".equals(phase))
                    fieldRetry(c, "foreground-simulated".equals(phase));
                else FieldChecks.run(c, phase);
                result.putString("checks", "Passed " + phase);
                finish(Activity.RESULT_OK, result);
                return;
            }
            if ("au.equinoxsolstice.enchiridion.backend.journalqa".equals(c.getPackageName())) {
                if (phase != null && phase.matches("wifi-(maya|noah|riley)(-short|-close|-goals|-chat|-pilot|-expire)?")) {
                    wirelessTrial();
                    result.putString("checks", "Passed Wi-Fi trial");
                    finish(Activity.RESULT_OK, result);
                    return;
                }
                if ("fern".equals(phase)) {
                    FernTrial.run(this, BackendChecks.readTrial(c));
                    result.putString("checks", "Passed Fern trial");
                    finish(Activity.RESULT_OK, result);
                    return;
                }
                expect("backend".equals(phase), "expected backend trial");
                BackendChecks.run(this, c, result);
                finish(Activity.RESULT_OK, result);
                return;
            }
            if ("au.equinoxsolstice.enchiridion.access.journalqa".equals(c.getPackageName())) {
                expect("sharing".equals(phase), "expected sharing demo");
                expect(c.checkSelfPermission("android.permission.INTERNET") != 0, "offline sharing trial");
                sharingDemo();
                result.putString("checks", "Passed sharing demo with " + steps + " checks and actions");
                finish(Activity.RESULT_OK, result);
                return;
            }
            if ("au.equinoxsolstice.enchiridion.pdf.journalqa".equals(c.getPackageName())) {
                expect(c.checkSelfPermission("android.permission.INTERNET") != 0, "offline PDF test");
                if (Arrays.asList("pdf","pdf-local","pdf-drive","pdf-cancel").contains(phase)) {
                    pdfEditor(c);
                    if ("pdf".equals(phase)) PdfChecks.run(c);
                } else PdfPickerChecks.reader(this, phase);
                result.putString("checks", "Passed " + phase);
                finish(Activity.RESULT_OK, result);
                return;
            }
            if (SCHEDULE_QA.equals(c.getPackageName())) {
                expect(c.checkSelfPermission("android.permission.INTERNET") != 0, "isolated app");
                data = new JournalData(c);
                if ("setup".equals(phase)) scheduleSetup(c);
                else if ("prepare-daily".equals(phase)) prepareDailyCheck(c);
                else if ("picker-pair".equals(phase)) {
                    // Real Android Intent and ClipData containers, fictional URIs only.
                    android.net.Uri a = android.net.Uri.parse("content://example/A");
                    android.net.Uri b = android.net.Uri.parse("content://example/B");
                    JSONObject pair = new JSONObject().put("file0", a.toString()).put("file1", b.toString());
                    Intent single = new Intent().setData(a);
                    expect(a.equals(BackupActivity.originalFromPicker(pair, 0, single)), "single A");
                    expect(BackupActivity.originalFromPicker(pair, 1, single) == null, "wrong single");
                    ClipData clip = ClipData.newRawUri("B", b);
                    clip.addItem(new ClipData.Item(a));
                    Intent both = new Intent();
                    both.setClipData(clip);
                    expect(a.equals(BackupActivity.originalFromPicker(pair, 0, both)), "A second");
                    expect(b.equals(BackupActivity.originalFromPicker(pair, 1, both)), "B first");
                    clip.addItem(new ClipData.Item(a));
                    expect(BackupActivity.originalFromPicker(pair, 0, both) == null, "three documents");
                    both.setClipData(ClipData.newPlainText("bad", "A"));
                    expect(BackupActivity.originalFromPicker(pair, 0, both) == null, "text is not a grant");
                    // The test uses a disposable in-memory key. Never touch the installed schedule key.
                    android.net.Uri moved = android.net.Uri.parse("content://example/A2");
                    ClipData choices = ClipData.newRawUri("B", b);
                    choices.addItem(new ClipData.Item(moved));
                    both.setClipData(choices);
                    expect(moved.equals(BackupActivity.reviewCandidate(pair, 0, both)), "one candidate with original B");
                    choices.addItem(new ClipData.Item(a));
                    expect(BackupActivity.reviewCandidate(pair, 0, both) == null, "reject third document");
                    javax.crypto.KeyGenerator generator = javax.crypto.KeyGenerator.getInstance("AES");
                    generator.init(256);
                    java.security.Key temp = generator.generateKey();
                    javax.crypto.Cipher seal = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding");
                    seal.init(javax.crypto.Cipher.ENCRYPT_MODE, temp);
                    seal.updateAAD(("sample\n" + a + "\n" + b).getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    pair.put("id", "sample").put("prepared", "discard").put("candidate", "discard");
                    pair.put("iv", Base64.getEncoder().encodeToString(seal.getIV()));
                    pair.put("wrapped", Base64.getEncoder().encodeToString(seal.doFinal(new byte[]{1,2,3})));
                    JSONObject next = AutomaticBackup.withNewAddress(pair, 0, moved, temp);
                    expect(!next.has("prepared") && !next.has("candidate") && pair.has("prepared"), "old headers retired");
                    expect(a.toString().equals(pair.getString("file0")) && moved.toString().equals(next.getString("file0"))
                        && b.toString().equals(next.getString("file1")), "only reviewed address changed");
                    expect(!next.getString("iv").equals(pair.getString("iv")), "new envelope");
                    JSONObject reverted = AutomaticBackup.withNewAddress(next, 0, a, temp);
                    expect(a.toString().equals(reverted.getString("file0")), "new binding opens");
                    next.put("file0", a.toString());
                    try {
                        AutomaticBackup.withNewAddress(next, 0, moved, temp);
                        throw new AssertionError("accepted unexpected binding");
                    } catch (java.security.GeneralSecurityException expected) { steps++; }
                }
                else if ("return-journal".equals(phase)) {
                    // First open backups alone, like an independently restored screen.
                    BackupActivity direct = (BackupActivity) startActivitySync(new Intent(c, BackupActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
                    expect(direct.isTaskRoot(), "standalone backup screen");
                    ActivityMonitor opened = addMonitor(JournalActivity.class.getName(), null, false);
                    tap("Return to journal");
                    app = (JournalActivity) waitForMonitorWithTimeout(opened, 5000);
                    removeMonitor(opened);
                    expect(app != null, "journal opened from standalone backup screen");
                    awaitBackupView("Menu");

                    // From the drawer, keep the existing journal and avoid a second instance.
                    tap("Menu"); tap("Backup & recovery");
                    awaitBackupView("Return to journal");
                    ActivityMonitor duplicate = addMonitor(JournalActivity.class.getName(), null, false);
                    tap("Return to journal");
                    awaitBackupView("Menu");
                    expect(duplicate.getHits() == 0 && !app.isFinishing(), "original journal retained");
                    removeMonitor(duplicate);
                }
                else if ("reconnect-a".equals(phase)) {
                    JSONObject before = AutomaticBackup.load(c);
                    expect(!AutomaticBackup.hasAccess(c, before, 0) && AutomaticBackup.hasAccess(c, before, 1),
                        "only A needs access");
                    BackupActivity screen = (BackupActivity) startActivitySync(new Intent(c, BackupActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    tap("Reconnect file A");
                    // This is an interactive rehearsal. Keep the real screen
                    // available for retry or cancellation instead of killing
                    // the app as soon as Android returns a picker result.
                    long until = SystemClock.elapsedRealtime() + 600000;
                    String previous = "";
                    boolean accepted = false;
                    while (SystemClock.elapsedRealtime() < until) {
                        String[] visible = {"waiting"};
                        ui(() -> {
                            if (screen.isFinishing() || screen.isDestroyed()) visible[0] = "left";
                            else if (named("File access restored. No backup was written.") != null) visible[0] = "matched";
                            else if (named("Confirm backup location") != null) visible[0] = "review";
                            else if (lookup(v -> v instanceof TextView &&
                                    ((TextView)v).getText().toString().startsWith("You chose file B.")) != null) visible[0] = "other";
                            else if (lookup(v -> v instanceof TextView &&
                                    ((TextView)v).getText().toString().startsWith("Could not")) != null) visible[0] = "retry";
                            else if (named("Authentication cancelled. Nothing changed.") != null ||
                                    named("File selection cancelled. Nothing changed.") != null) visible[0] = "cancelled";
                        });
                        if (!previous.equals(visible[0])) {
                            previous = visible[0];
                            Bundle progress = new Bundle();
                            progress.putString("selection", previous);
                            sendStatus(0, progress);
                        }
                        if ("matched".equals(previous)) { accepted = true; break; }
                        if ("left".equals(previous) || "cancelled".equals(previous)) break;
                        SystemClock.sleep(400);
                    }
                    expect(accepted, "no selection confirmed");
                    JSONObject after = AutomaticBackup.load(c);
                    expect(AutomaticBackup.hasAccess(c, after, 0) && AutomaticBackup.hasAccess(c, after, 1),
                        "both grants restored");
                    for (String field : new String[]{"id","file1","hash0","hash1","last","verified","status"}) {
                        expect(before.get(field).equals(after.get(field)), "reconnection preserves receipts");
                    }
                    checkDriveCopies(c, after);
                    // Give the owner time to read the outcome before the QA session ends.
                    long remaining = SystemClock.elapsedRealtime() + 30000;
                    while (!screen.isDestroyed() && SystemClock.elapsedRealtime() < remaining) SystemClock.sleep(400);
                }
                else if ("reschedule".equals(phase)) {
                    JSONObject state = AutomaticBackup.load(c);
                    AutomaticBackup.scheduleDaily(c, state.getString("id"));
                    expect(AutomaticBackup.scheduled(c), "daily job replaced");
                }
                else if ("offline".equals(phase)) checkOffline(c);
                else if ("disable".equals(phase)) checkLostAccessAndDisable(c);
                else if ("disabled".equals(phase)) checkDisabled(c, "old");
                else if ("stop".equals(phase)) {
                    AutomaticBackup.disable(c, AutomaticBackup.load(c));
                    checkDisabled(c, "old");
                }
                else throw new AssertionError("unknown schedule phase");
                result.putString("checks", "Passed " + phase + " with " + steps + " checks");
                finish(Activity.RESULT_OK, result);
                return;
            }
            if (PERSONAL_QA.equals(c.getPackageName())) {
                expect(c.checkSelfPermission("android.permission.INTERNET") != 0, "offline only");
                data = new JournalData(c);
                if ("screens".equals(phase)) checkPersonalScreens();
                else if ("period-shortcuts".equals(phase)) checkPeriodShortcuts();
                else if ("appointment".equals(phase)) {
                    expect(data.settings.edit().putBoolean("tourSeen", true).commit(), "fixture starts at journal");
                    appointment(c);
                } else if ("draft-restart".equals(phase)) verifyRestoredDrafts(c);
                else if ("pdf".equals(phase)) {
                    pdfEditor(c);
                    PdfChecks.run(c);
                } else {
                    expect("replies".equals(phase) || "replies-restart".equals(phase), "known Personal phase");
                    checkPersonalReplies(c, "replies-restart".equals(phase));
                }
                result.putString("checks", "Passed " + phase + " with " + steps + " checks");
                finish(Activity.RESULT_OK, result);
                return;
            }
            boolean sandbox = offlineSandbox();
            if (!sandbox && !c.getPackageName().equals("au.equinoxsolstice.enchiridion.qacheck")) throw new AssertionError("unexpected test package");
            if (sandbox && c.checkSelfPermission("android.permission.INTERNET") == android.content.pm.PackageManager.PERMISSION_GRANTED)
                throw new AssertionError("sandbox must be offline");
            data=new JournalData(c);
            if (PLAY_QA.equals(c.getPackageName())) {
                expect(data.settings.edit().putBoolean("tourSeen", true).commit(), "skip tour for synthetic tests");
                if ("draft-restart".equals(phase)) {
                    verifyRestoredDrafts(c);
                    result.putString("checks", "Passed restored draft after restart");
                    finish(Activity.RESULT_OK, result);
                    return;
                }
                if ("onedrive-picker".equals(phase)) {
                    DriveCheckActivity.receiveOneDrive(this, c, result, expectedDriveHash, expectedDriveName);
                    finish(Activity.RESULT_OK, result);
                    return;
                }
                if ("scheduled-picker".equals(phase)) {
                    DriveCheckActivity.receiveScheduled(this, c, result, expectedDriveHash, expectedDriveName);
                    finish(Activity.RESULT_OK, result);
                    return;
                }
                if ("schedule-renewal".equals(phase)) {
                    RotationRetryChecks.checkRenewal(c);
                    result.putString("checks", "Passed missing, stale, changed and healthy schedule checks");
                    finish(Activity.RESULT_OK, result);
                    return;
                }
                if ("rotation-retry".equals(phase)) {
                    RotationRetryChecks.run(c);
                    result.putString("checks", "Passed offline retry, cancellation, fallback and both credentials");
                    finish(Activity.RESULT_OK, result);
                    return;
                }
                if ("acknowledge-fixture".equals(phase)) {
                    launch();
                    awaitBackupView("Open journal");
                    tap("Open journal");
                    awaitBackupView("Menu");
                    expect(RestoreSession.state(c) == null, "synthetic outcome acknowledged");
                    result.putString("checks", "Passed recovery notice on relaunch");
                    finish(Activity.RESULT_OK, result);
                    return;
                }
                if (phase != null && phase.matches("transfer-(export|password|key|verify|interrupt|resume|fail|retry|scheduled|scheduled-verify)")) {
                    ReplacementChecks.run(c, phase);
                    result.putString("checks", "Passed " + phase);
                    finish(Activity.RESULT_OK, result);
                    return;
                }
                if (phase != null && phase.matches("privacy-(setup|verify|idle|biometric|fallback|wait|cancel)")) {
                    privacyPhase(c, result);
                    finish(Activity.RESULT_OK, result);
                    return;
                }
                // Run existing isolated tests against the same compiled API 36 application.
                if ("pdf".equals(phase) || "sharing".equals(phase) || "year-history".equals(phase)
                        || "late-recovery".equals(phase) || "single-recovery".equals(phase) || "multipart-recovery".equals(phase)) {
                    switch (phase) {
                        case "pdf": PdfChecks.run(c); break;
                        case "sharing": sharingDemo(); break;
                        case "year-history": yearHistory(c); break;
                        default: checkRecovery(c, "multipart-recovery".equals(phase));
                    }
                    result.putString("checks", "Passed " + phase + " in Play sandbox");
                    finish(Activity.RESULT_OK, result);
                    return;
                }
                if ("recent-summaries".equals(phase)) {
                    recentSummaries(c);
                    result.putString("checks", "Passed " + steps + " recent summary checks and actions");
                    finish(Activity.RESULT_OK, result);
                    return;
                }
            }
            if (START_QA.equals(c.getPackageName()) && "automatic-backup".equals(phase)) {
                checkAutomaticBackup(c);
                result.putString("checks", "Passed automatic-backup with " + steps + " checks");
                finish(Activity.RESULT_OK, result);
                return;
            }
            if (PILOT_QA.equals(c.getPackageName()) && !java.util.Arrays.asList("first-day","day-reopen","discoveries","year-history").contains(phase))
                throw new AssertionError("unexpected offline pilot phase");
            if ((START_QA.equals(c.getPackageName()) || PILOT_QA.equals(c.getPackageName()))
                    && java.util.Arrays.asList("first-day","day-reopen","stop-review","connection-recovery","quota-retry","reminders","denied-reminders").contains(phase)) {
                onboarding(c);result.putString("checks","Passed "+phase+" with "+steps+" checks and actions");
                finish(Activity.RESULT_OK,result);return;
            }
            if (RECOVERY_QA.equals(c.getPackageName())) {
                if ("drive-picker".equals(phase) || "drive-receive".equals(phase)) {
                    boolean receiving = "drive-receive".equals(phase);
                    if (receiving && (expectedDriveHash == null || !expectedDriveHash.matches("[0-9a-f]{64}")))
                        throw new AssertionError("Provide the other phone's SHA-256");
                    DriveCheckActivity.run(this, c, result, receiving ? expectedDriveHash : null);
                    finish(Activity.RESULT_OK, result);
                    return;
                }
                expect(data.settings.edit().putBoolean("tourSeen",true).commit(),"prepare offline test profile");
                if (phase!=null && phase.startsWith("privacy-")) {
                    privacyPhase(c,result);finish(Activity.RESULT_OK,result);return;
                }
                if (phase!=null && phase.startsWith("transfer-")) {
                    ReplacementChecks.run(c,phase);
                    result.putString("checks","Passed "+phase);
                    finish(Activity.RESULT_OK,result); return;
                }
            }
            if (phase != null && phase.startsWith("field-")) {
                expect(PLAY_QA.equals(c.getPackageName()) || RECOVERY_QA.equals(c.getPackageName()),
                    "field checks require an offline recovery companion");
                runFieldCheck(c, result);
                finish(Activity.RESULT_OK, result);
                return;
            }
            if ("manual-lock".equals(phase)) {
                if (!sandbox) throw new AssertionError("offline sandbox required");
                SharedPreferences prefs=c.getSharedPreferences("privacy", Context.MODE_PRIVATE);
                expect(!prefs.getBoolean("locked",false) && !prefs.getBoolean("manualLock",false),"unlocked sandbox");
                expect(data.settings.getBoolean("tourSeen",false),"existing sandbox");
                try {
                    launch(); tap("Menu"); tap("Lock Journal");
                    ui(() -> {
                        expect(named("Unlock Enchiridion")!=null && named("Menu")==null,"journal hidden");
                        fixtureUnlock(Activity.RESULT_CANCELED);
                        expect(named("Unlock Enchiridion")!=null,"cancel stays locked");
                        fixtureUnlock(Activity.RESULT_OK);
                        expect(named("Menu")!=null,"returns to journal");
                    });
                    tap("Menu"); tap("Lock Journal");
                    ui(()->app.finish()); launch();
                    ui(()->{
                        expect(named("Unlock Enchiridion")!=null,"lock survives restart");
                        fixtureUnlock(Activity.RESULT_OK);
                        expect(named("Menu")!=null && !prefs.getBoolean("manualLock",false),"unlock clears one-off lock");
                    });
                    checkPrivateDialog();
                } finally {
                    prefs.edit().remove("manualLock").putBoolean("locked",false).commit();
                }
                result.putString("checks", "Passed "+steps+" manual lock checks and UI actions");
                finish(Activity.RESULT_OK,result); return;
            }
            if ("daily-nav".equals(phase)) {
                if (!sandbox) throw new AssertionError("offline sandbox required");
                SharedPreferences store=c.getSharedPreferences("qa-daily-nav-v24",Context.MODE_PRIVATE);
                LocalDate today=LocalDate.now(); String key=Period.DAY.key(today);
                expect(store.edit().remove(key).remove("draft/"+key).commit(),"prepare blank fixture");
                launch(); JournalData test=useTestJournal(c,store); checkHeader();
                ui(()->{
                    for(String text:new String[]{"Jump to goals","Jump to quick log","Jump to reflection"}) {
                        TextView b=(TextView)named(text);
                        expect(b!=null && b.isShown() && b.getLineCount()==1 && b.getHeight()>=48*app.getResources().getDisplayMetrics().density,
                            "readable shortcut: "+text);
                    }
                });
                tap("Jump to quick log");
                ui(()->{
                    for(String item:new String[]{"Log Meal","Log Mood"}) {
                        View tile=named(item); android.graphics.Rect r=new android.graphics.Rect();
                        expect(tile!=null && tile.getGlobalVisibleRect(r) && r.height()==tile.getHeight(),"shortcut reveals "+item);
                    }
                });
                tap("Jump to reflection");
                String title="What’s on my mind?";
                ui(()->{
                    EditText body=edit(title);
                    expect(body.getGlobalVisibleRect(new android.graphics.Rect()),"body reachable");
                    expect(body.requestFocus(),"focus free writing");
                    expect(named("Finish writing")!=null,"keyboard dismissal available");
                    expect((body.getImeOptions() & android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI)!=0,"keep journal in view");
                });
                tap("Finish writing"); tap("Jump to goals");
                ui(()->expect(named("Menu").getGlobalVisibleRect(new android.graphics.Rect()),"back to start"));
                expect(!store.contains(key) && !test.hasDraft(Period.DAY,today),"navigation creates no entry");
                tap("Jump to reflection");
                String sample="A synthetic paragraph.\nA second line.";
                ui(()->edit(title).requestFocus()); type(title,sample);
                ui(()->expect(named("Writing saved")!=null,"saved status available near keyboard"));
                tap("Finish writing");tap("Jump to goals");tap("Jump to reflection");tap("Prompts");tap("Free writing");
                ui(()->expect(sample.contentEquals(edit(title).getText()),"jumping preserves lines"));
                expect(sample.equals(test.read(Period.DAY,today).optString("body")),"stored on correct date");
                tap("Menu");tap("Weekly");
                ui(()->expect(named("Jump to quick log")==null,"no daily shortcuts in weekly review"));
                result.putString("checks","Passed "+steps+" daily navigation checks and UI actions");
                finish(Activity.RESULT_OK,result);return;
            }
            if ("quick-pair".equals(phase)) {
                if (!sandbox) throw new AssertionError("offline sandbox required");
                LocalDate today=LocalDate.now(); String day=Period.DAY.key(today);
                SharedPreferences store=c.getSharedPreferences("qa-quick-pair-v24",Context.MODE_PRIVATE);
                JSONObject past=new JSONObject().put("Food",new JSONArray()
                    .put(new JSONObject().put("value","Synthetic rice").put("kind","Meal"))
                    .put(new JSONObject().put("value","Synthetic oats").put("kind","Meal"))
                    .put(new JSONObject().put("value","Synthetic snack").put("kind","Snack"))
                    .put(new JSONObject().put("value","Synthetic oats").put("kind","Meal")));
                expect(store.edit().remove(day).remove("draft/"+day)
                    .putString(Period.DAY.key(today.minusDays(1)),past.toString())
                    .putString(Period.DAY.key(today.plusDays(1)),past.toString().replace("oats","future"))
                    .commit(),"set up recent meal fixtures");
                launch(); JournalData test=useTestJournal(c,store);checkHeader();
                tap("Log Mood");
                ui(()->{
                    for(int rating=1;rating<=5;rating++) {
                        View v=named("Save mood "+rating+" out of 5");
                        expect(v!=null && v.isEnabled(),"discrete mood choice "+rating);
                    }
                    expect(edit("Amount (/ 5)")==null,"no keyboard for a new mood");
                });
                tap("Cancel");expect(!store.contains(day),"cancelling mood leaves blank day");
                tap("Log Meal");tap("Use recent meal: Synthetic oats");
                ui(()->{
                    expect("Synthetic oats".contentEquals(edit("What did you have?").getText()),"reuse fills editable meal");
                    expect(named("Use recent meal: Synthetic rice")!=null,"deduplicated meal suggestions");
                    expect(named("Use recent meal: Synthetic snack")==null && named("Use recent meal: Synthetic future")==null,"no snack or future suggestions");
                });
                tap("Cancel");expect(!store.contains(day),"no implicit meal log");
                tap("Log Meal");tap("Use recent meal: Synthetic rice");type("What did you have?","Synthetic rice and peas");tap("Save");
                tap("Log Mood");tap("Save mood 4 out of 5");
                JSONObject note=test.read(Period.DAY,today);
                expect(value(note,"Mood","")==4 && array(note,"Mood").length()==1,"one new mood");
                expect("Synthetic rice and peas".equals(array(note,"Food").getJSONObject(0).getString("value")),"edited meal saved");
                tap("Log Mood, 4 / 5");tap("Save mood 2 out of 5");
                JSONObject both=test.read(Period.DAY,today);
                expect(value(both,"Mood","")==3 && array(both,"Mood").length()==2,"two mood observations averaged");
                tap("Next");tap("Previous");
                ui(()->expect(named("Log Mood, 3 / 5")!=null && named("Log Meal, 1 logged")!=null,"tallies after reopening"));
                result.putString("checks","Passed "+steps+" quick pair checks and UI actions");
                finish(Activity.RESULT_OK,result);return;
            }
            if ("daily-layout".equals(phase)) {
                if (!sandbox) throw new AssertionError("offline sandbox only");
                SharedPreferences store=c.getSharedPreferences("qa-daily-layout-v24",Context.MODE_PRIVATE);
                LocalDate today=LocalDate.now(); String key=Period.DAY.key(today);
                expect(store.edit().remove(key).remove("draft/"+key).commit(),"blank layout fixture");
                launch();useTestJournal(c,store);checkHeader();renderFixture("goals");
                ui(()->{
                    TextView dateTitle=(TextView)named("Open daily calendar, "+Period.DAY.title(today));
                    expect(dateTitle!=null && dateTitle.getLineCount()==1,"date fits the large-text header");
                });
                tap("Jump to quick log");renderFixture("log");
                tap("Jump to reflection");renderFixture("reflect");
                ui(()->{
                    View reflection=named("Daily reflection"); ScrollView sc=(ScrollView)lookup(v->v instanceof ScrollView);
                    int[] at=new int[2], origin=new int[2];
                    reflection.getLocationOnScreen(at);sc.getLocationOnScreen(origin);
                    int offset=at[1]-origin[1]-sc.getPaddingTop();
                    expect(offset>=0 && offset<48*app.getResources().getDisplayMetrics().density,"reflection starts near top: "+offset);
                });
                String title="What’s on my mind?";
                ui(()->{
                    EditText input=edit(title);input.requestFocus();
                    input.setText("I took the coast path before breakfast.\n\nIt was easier to concentrate afterwards.\n\nI’d like to try that walk again next week.");
                    input.setSelection(input.getText().length());
                    android.view.WindowInsets insets=new android.view.WindowInsets.Builder(input.getRootWindowInsets())
                        .setInsets(android.view.WindowInsets.Type.ime(),android.graphics.Insets.of(0,0,0,Math.round(320*app.getResources().getDisplayMetrics().density)))
                        .setVisible(android.view.WindowInsets.Type.ime(),true).build();
                    ((View)lookup(v->v instanceof ScrollView).getParent()).dispatchApplyWindowInsets(insets);
                });
                SystemClock.sleep(350);renderFixture("editing");
                ui(()->{
                    EditText input=edit(title);View done=named("Finish writing");
                    int[] xy=new int[2],dock=new int[2];input.getLocationInWindow(xy);done.getLocationInWindow(dock);
                    int caret=xy[1]+input.getTotalPaddingTop()+input.getLayout().getLineBottom(input.getLayout().getLineForOffset(input.getSelectionStart()))-input.getScrollY();
                    expect(caret<=dock[1],"caret remains above Done with keyboard: "+caret+" vs "+dock[1]);
                    expect(dock[1]+done.getHeight()<=app.findViewById(android.R.id.content).getHeight()-Math.round(320*app.getResources().getDisplayMetrics().density),"keyboard clears Done");
                });
                result.putString("checks","Passed "+steps+" large-text and keyboard layout actions");
                finish(Activity.RESULT_OK,result);return;
            }
            if ("jump-date".equals(phase)) {
                if (!sandbox) throw new AssertionError("offline sandbox required");
                LocalDate today = LocalDate.now(), leap = LocalDate.of(2024, 2, 29);
                String body = "What’s on my mind?", sample = "Synthetic leap day reflection";
                SharedPreferences store = c.getSharedPreferences("qa-jump-v1", Context.MODE_PRIVATE);
                String dayKey = Period.DAY.key(today), leapKey = Period.DAY.key(leap);
                expect(store.edit().remove(dayKey).remove("draft/"+dayKey).remove(leapKey)
                    .remove("draft/"+leapKey).commit(), "prepare isolated dates");
                launch(); JournalData isolated = useTestJournal(c,store);
                checkHeader();
                tap("Open daily calendar, " + Period.DAY.title(today));
                tap("Jump to date");
                ui(()->{
                    DatePicker picker=(DatePicker)lookup(v->v instanceof DatePicker);
                    expect(picker!=null, "native picker");
                    picker.updateDate(2024,1,29);
                });
                tap("Open day");
                ui(()->expect(named("Open daily calendar, "+Period.DAY.title(leap)+" 2024")!=null,"historical year visible"));
                type(body,sample);
                tap("Menu"); tap("Calendar");
                ui(()->expect(named(calendarLabel(leap,true))!=null,"historical save marker"));
                tap("Go to today");
                ui(()->expect(edit(body).length()==0,"no text copied to today"));
                expect(!store.contains(dayKey) && !isolated.hasDraft(Period.DAY,today),"today untouched");
                expect(sample.equals(isolated.read(Period.DAY,leap).optString("body")),"writing retained on correct date");
                tap("Open daily calendar, " + Period.DAY.title(today)); tap("Jump to date"); tap("Cancel");
                tap("Close"); checkHeader();
                result.putString("checks","Passed "+steps+" date navigation checks and UI actions");
                finish(Activity.RESULT_OK,result); return;
            }
            if ("prepare-restore-interrupt".equals(phase) || "verify-restore-interrupt".equals(phase)) {
                if (!sandbox) throw new AssertionError("offline only");
                checkInterruptedRestore(c,"verify-restore-interrupt".equals(phase));
                result.putString("checks","Passed "+steps+" "+phase+" checks and UI actions");
                finish(Activity.RESULT_OK,result); return;
            }
            if ("restore-return".equals(phase)) {
                if (!sandbox) throw new AssertionError("offline only");
                checkRestoreWithUnsavedWriting(c);
                checkRestoreReturn(c,false);
                checkRestoreReturn(c,true);
                result.putString("checks","Passed "+steps+" restore return, lock and write checks");
                finish(Activity.RESULT_OK,result); return;
            }
            if ("backup".equals(phase)) {
                if (!sandbox) throw new AssertionError("backup checks require offline sandbox");
                BackupChecks.run(c);
                result.putString("checks", "Passed backup export, integrity, restore and conflict checks");
                finish(Activity.RESULT_OK,result); return;
            }
            boolean readFailure = "backup-access".equals(phase) || "backup-read-error".equals(phase);
            if ("backup-ui".equals(phase) || "backup-review".equals(phase) || readFailure) {
                if (!sandbox) throw new AssertionError("offline only");
                ActivityMonitor opened=addMonitor(BackupActivity.class.getName(),null,false);
                launch(); checkHeader(); tap("Menu"); tap("Backup & recovery");
                BackupActivity backup=(BackupActivity)waitForMonitorWithTimeout(opened,5000);
                removeMonitor(opened);
                expect(backup!=null,"open backup screen");
                awaitBackupView("Create encrypted backup");
                SharedPreferences notes=BackupChecks.store(c,"ui-notes");
                SharedPreferences options=BackupChecks.store(c,"ui-options");
                SharedPreferences replies=BackupChecks.store(c,"ui-replies");
                expect(!JournalBackup.capture(notes,options,replies).hasJournalRecords(), "empty journal skips automatic rotation");
                ReportDraft draft=ReportDraft.create("Fictional title","Private draft text");
                expect(notes.edit().putString(draft.key,draft.json()).commit(),"seed synthetic report");
                backupStores(backup,notes,options,replies);
                BackupTestDocument.usePrivateDownloads(backup);
                expect(JournalBackup.capture(notes,options,replies).hasJournalRecords(), "report drafts count for recovery");
                tap("Moving to another phone or app");
                awaitBackupView("Keep your original journal");
                tap("Back to backups");
                tap("Check this journal");
                awaitBackupView("Create encrypted backup");
                ui(() -> {
                    View inventory=lookup(v -> v instanceof TextView && ((TextView)v).getText().toString().contains("1 report draft(s)"));
                    expect(inventory!=null && !((TextView)inventory).getText().toString().contains("Private draft text"), "counts without report content");
                });
                final boolean[] allow={false}, fileChosen={false};
                int[] pickerCalls={0}, confirmations={0};
                ActivityMonitor monitor=new ActivityMonitor(){
                    @Override public ActivityResult onStartActivity(Intent intent){
                        if ("android.app.action.CONFIRM_DEVICE_CREDENTIAL".equals(intent.getAction())
                            || "android.app.action.CONFIRM_DEVICE_CREDENTIAL_WITH_USER".equals(intent.getAction())) {
                            confirmations[0]++;
                            return new ActivityResult(allow[0]?Activity.RESULT_OK:Activity.RESULT_CANCELED,null);
                        }
                        if(Intent.ACTION_OPEN_DOCUMENT.equals(intent.getAction()) || Intent.ACTION_CREATE_DOCUMENT.equals(intent.getAction())) {
                            pickerCalls[0]++;
                            if(!fileChosen[0])return new ActivityResult(Activity.RESULT_CANCELED,null);
                            String name = Intent.ACTION_CREATE_DOCUMENT.equals(intent.getAction()) ? "occupied" : "manual";
                            return new ActivityResult(Activity.RESULT_OK,new Intent().setData(android.net.Uri.parse("content://"+c.getPackageName()+".backup/"+name)));
                        }
                        return null;
                    }
                };
                addMonitor(monitor);
                try {
                    if (readFailure) {
                        allow[0] = true;
                        fileChosen[0] = true;
                        checkBackupReadFailure(backup, notes, options, replies, pickerCalls, confirmations);
                        result.putString("checks", "Passed " + steps + " " + phase + " checks and actions");
                        finish(Activity.RESULT_OK, result); return;
                    }
                    if ("backup-review".equals(phase)) {
                        allow[0]=true; fileChosen[0]=true;
                        checkBackupReview(c,notes,options,replies,pickerCalls);
                        result.putString("checks","Passed "+steps+" backup review actions");
                        finish(Activity.RESULT_OK,result); return;
                    }
                    tap("Create encrypted backup"); awaitBackupView("Authentication cancelled. Nothing changed.");
                    allow[0]=true; tap("Create encrypted backup"); awaitBackupView("Backup password");
                    type("Backup password","short"); tap("Show recovery key");
                    awaitBackupView("Use at least 12 characters.");
                    type("Backup password","Synthetic long password"); type("Repeat password","Different password");
                    tap("Show recovery key"); awaitBackupView("Passwords do not match.");
                    type("Repeat password","Synthetic long password"); tap("Show recovery key");
                    awaitBackupView("I saved the key");
                    type("Last four characters","zzzz"); tap("Review backup");
                    awaitBackupView("Check the last four characters of your key.");
                    tap("Cancel"); awaitBackupView("Check or restore a backup");
                    tap("Check or restore a backup"); awaitBackupView("File selection cancelled. Nothing changed.");
                    fileChosen[0]=true;
                    tap("Create encrypted backup"); awaitBackupView("Backup password");
                    type("Backup password","Another synthetic password"); type("Repeat password","Another synthetic password");
                    tap("Show recovery key");awaitBackupView("I saved the key");
                    String[] secret={null};
                    ui(()->{
                        TextView keyText=(TextView)lookup(v->v instanceof TextView && ((TextView)v).getText().toString().matches("[0-9a-f]{4}(-[0-9a-f]{4}){7}"));
                        expect(keyText!=null,"display generated recovery key");
                        secret[0]=keyText.getText().toString();
                        expect(!keyText.isTextSelectable(),"key not selectable");
                    });
                    type("Last four characters",secret[0].substring(secret[0].length()-4));
                    tap("I saved the key");tap("Review backup");
                    awaitBackupWork("Save without entries or reviews");
                    awaitBackupView("Check what you’re saving");
                    tap("Save without entries or reviews");
                    awaitBackupWork("Check file just saved");
                    expect(pickerCalls[0] == 1, "only the cancelled read picker was opened");
                    tap("Check file just saved");awaitBackupView("Verify file");
                    type("Password or recovery key","Wrong synthetic password");tap("Verify file");
                    awaitBackupWork("Could not unlock or verify this file. Check the password or recovery key and try again. Nothing was restored.");
                    type("Password or recovery key","Another synthetic password");tap("Verify file");
                    awaitBackupWork("Password verified. You can also check your stored recovery key.");
                    awaitBackupView("All backed-up entries, dates, drafts, tracker settings and saved summaries match this phone. Nothing was written.");
                    ui(()->expect(named("Restore on this phone")==null,"matching backup is read-only"));
                    SharedPreferences empty=BackupChecks.store(c,"ui-replacement");
                    backupStores(backup,empty,options,replies);
                    tap("Verify with recovery key");
                    type("Password or recovery key",secret[0]);tap("Verify file");
                    awaitBackupView("Both password and recovery key verified for this file.");
                    awaitBackupView("Report drafts missing from this phone");
                    awaitBackupView("Journal records, including drafts and reports\nIdentical: 0 · In file only: 1\nOn phone only: 0 · Changed: 0");
                    tap("Restore on this phone"); awaitBackupView("Restore this backup?");
                    ui(()->{
                        View dialog=named("Restore this backup?").getRootView();
                        expect(dialog!=named("Backup verified").getRootView(),"separate confirmation window");
                        WindowManager.LayoutParams params=(WindowManager.LayoutParams)dialog.getLayoutParams();
                        expect((params.flags & WindowManager.LayoutParams.FLAG_SECURE)!=0,"restore confirmation blocks capture");
                    });
                    tap("Cancel"); awaitBackupView("Restore on this phone");
                    ui(()->expect(named("Restore this backup?")==null,"cancel closes the confirmation"));
                    expect(empty.getAll().isEmpty(),"cancel writes no draft");
                    expect(empty.edit().putString(draft.key,draft.edit("Different report").json()).commit(),"create conflict");
                    tap("Done");
                    opened=addMonitor(BackupActivity.class.getName(),null,false);
                    awaitBackupView("Menu"); tap("Menu"); tap("Backup & recovery");
                    backup=(BackupActivity)waitForMonitorWithTimeout(opened,5000);
                    removeMonitor(opened);
                    expect(backup!=null,"reopen backup screen");
                    awaitBackupView("Check or restore a backup");
                    backupStores(backup,empty,options,replies);
                    tap("Check or restore a backup"); awaitBackupView("Verify file");
                    type("Password or recovery key",secret[0]); tap("Use my recovery key"); tap("Verify file");
                    awaitBackupView("Report drafts differ on this phone");
                    awaitBackupView("Journal records, including drafts and reports\nIdentical: 0 · In file only: 0\nOn phone only: 0 · Changed: 1");
                    ui(()->expect(named("Restore on this phone")==null,"different report blocks restore"));
                    expect(empty.getString(draft.key,"").contains("Different report"),"preserve changed report");
                    expect(new java.io.File(c.getCacheDir(),"qa-manual.enc").delete(),"remove synthetic document");

                } finally { removeMonitor(monitor); }
                result.putString("checks","Passed "+steps+" backup screen actions");finish(Activity.RESULT_OK,result); return;
            }
            if ("verify-unreadable".equals(phase)) {
                if (!sandbox) throw new AssertionError("unreadable test requires offline sandbox");
                checkUnreadable(c);
                result.putString("checks", "Passed "+steps+" unreadable entry checks and UI actions");
                finish(Activity.RESULT_OK, result);
                return;
            }
            if ("year-history".equals(phase) && (START_QA.equals(c.getPackageName()) || PILOT_QA.equals(c.getPackageName()))) {
                yearHistory(c);
                result.putString("checks","Passed "+steps+" year history checks and UI actions");
                finish(Activity.RESULT_OK,result); return;
            }
            if ("ask-journal".equals(phase)) {
                if (!sandbox) throw new AssertionError("requires offline sandbox");
                askJournal(c);
                result.putString("checks", "Passed "+steps+" question checks and UI actions");
                finish(Activity.RESULT_OK,result); return;
            }
            if ("discoveries".equals(phase)) {
                if (!sandbox) throw new AssertionError("requires offline sandbox");
                discoveries(c);
                result.putString("checks", "Passed "+steps+" discovery checks and UI actions");
                finish(Activity.RESULT_OK,result); return;
            }
            if ("appointment".equals(phase)) {
                if (!sandbox) throw new AssertionError("requires offline sandbox");
                appointment(c);
                result.putString("checks", "Passed "+steps+" appointment checks and UI actions");
                finish(Activity.RESULT_OK, result); return;
            }
            if ("milestones".equals(phase)) {
                if (!sandbox) throw new AssertionError("requires offline sandbox");
                milestones(c);
                result.putString("checks", "Passed "+steps+" milestone checks and UI actions");
                finish(Activity.RESULT_OK, result); return;
            }
            if ("search-filters".equals(phase)) {
                if (!sandbox) throw new AssertionError("requires offline sandbox");
                searchFilters(c);
                result.putString("checks", "Passed "+steps+" filter checks and UI actions");
                finish(Activity.RESULT_OK, result); return;
            }
            if ("journal-search".equals(phase)) {
                if (!sandbox) throw new AssertionError("requires offline sandbox");
                journalSearch(c);
                result.putString("checks", "Passed "+steps+" journal search checks and UI actions");
                finish(Activity.RESULT_OK, result); return;
            }
            if ("calendar-periods".equals(phase)) {
                if (!sandbox) throw new AssertionError("requires offline sandbox");
                calendarPeriods(c);
                result.putString("checks", "Passed "+steps+" calendar period checks and UI actions");
                finish(Activity.RESULT_OK, result); return;
            }
            if ("review-flow".equals(phase)) {
                if (!sandbox) throw new AssertionError("requires offline sandbox");
                reviewFlow(c);
                result.putString("checks", "Passed "+steps+" review checks and UI actions");
                finish(Activity.RESULT_OK, result); return;
            }
            if ("insight-windows".equals(phase)) {
                if (!sandbox) throw new AssertionError("requires offline sandbox");
                insightWindows(c);
                result.putString("checks", "Passed "+steps+" Insights window checks and UI actions");
                finish(Activity.RESULT_OK, result); return;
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
