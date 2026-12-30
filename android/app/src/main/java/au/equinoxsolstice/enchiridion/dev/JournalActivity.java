package au.equinoxsolstice.enchiridion.dev;

import static au.equinoxsolstice.enchiridion.dev.JournalData.*;
import au.equinoxsolstice.enchiridion.dev.OfflineInsights.ComparisonType;

import android.app.*;
import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.text.*;
import android.util.Pair;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.*;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import au.equinoxsolstice.enchiridion.dev.JournalReminders.Once;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Consumer;
import org.json.*;

public class JournalActivity extends Activity {
    private static final int INK = 0xff20352f, GREEN = 0xff19634f, MUTED = 0xff51675e;
    private static final int PAPER = 0xffb5cbbd, CARD = 0xffc9dbce, WASH = 0xffdfede4, EDGE = 0xff708e7e;
    private static final DateTimeFormatter SHORT_DATE = DateTimeFormatter.ofPattern("d MMM");
    private static final String SAVE_PENDING = "Save failed. Keep this page open and tap here to retry.";
    private static final String AI_PROMPT_CLIP = "Enchiridion ChatGPT prompt";
    private static final int MAX_AI_REPLY_LENGTH = 24_000;
    private JournalData data;
    private Period period = Period.DAY;
    private LocalDate date = LocalDate.now();
    private JSONObject note;
    private ScrollView screen;
    private DailyBar dailyBar;
    private FrameLayout page;
    private JournalTour tourOverlay;
    private Runnable unregisterTourBack;
    private Dialog navigationDialog;
    private final List<Dialog> dialogs = new ArrayList<>();
    private final View[] tourAnchors = new View[5];
    private LinearLayout fields;
    private TextView status;
    private boolean dirty, locked;
    private Boolean promptsSelected;
    private boolean resumed;
    private JournalChatGpt chat;
    java.util.function.Supplier<ChatGptPlanClient> chatFactory = ChatGptPlanClient::new;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        excludeFromCapture(getWindow());
        if (Build.VERSION.SDK_INT>=33) setRecentsScreenshotEnabled(false);
        data = new JournalData(this);
        if (state == null) destination(getIntent());
        else {
            period = Period.valueOf(state.getString("period"));
            date = LocalDate.parse(state.getString("date"));
        }
        if (extraLock() || privacy().getBoolean("manualLock", false)) gate(); else open(period, date);
        JournalReminders.ensureScheduled(this);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putString("period", period.name());
        state.putString("date", date.toString());
        super.onSaveInstanceState(state);
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        // Browser and launcher returns only bring this task forward. OAuth is validated
        // exclusively through the one-time loopback listener.
        if (Intent.ACTION_VIEW.equals(intent.getAction())
            || (Intent.ACTION_MAIN.equals(intent.getAction()) && intent.hasCategory(Intent.CATEGORY_LAUNCHER))) return;
        if (dirty && !save()) return;
        if (chat != null) chat.cancel();
        clearDictation();
        dismissDialogs();
        destination(intent);
        if (locked || extraLock()) { page = null; screen = null; gate(); }
        else open(period, date);
    }

    private String reminderTarget;
    private void destination(Intent intent) {
        reminderTarget = null;
        if (!JournalReminders.OPEN.equals(intent.getAction())) return;
        try {
            Period target = Period.valueOf(intent.getStringExtra("period"));
            LocalDate day = LocalDate.parse(intent.getStringExtra("date"));
            // An exported launcher can receive dates from outside the app.
            // Leave room for adjacent weeks and years in calendar calculations.
            if (day.getYear() < 1 || day.getYear() > 9999) return;
            period = target;
            date = day;
            reminderTarget = intent.getStringExtra("once");
        } catch (RuntimeException ignored) { }
    }

    private SharedPreferences privacy() { return getSharedPreferences("privacy", MODE_PRIVATE); }
    private boolean pinsEnabled() { return new JournalPinStore(privacy()).enabled(); }
    private boolean extraLock() { return pinsEnabled() || privacy().getBoolean("locked", false); }

    private void lockJournal() {
        if (!getSystemService(KeyguardManager.class).isDeviceSecure()) {
            message("Set up your phone screen lock first.");
            return;
        }
        // Persist the one-off lock independently of the automatic lock preference.
        boolean persisted = privacy().edit().putBoolean("manualLock", true).commit();
        gate();
        if (!persisted) message("Locked for this session only. Could not save the lock for restart.");
    }

    private void gate() {
        if (resetPdfForm != null) resetPdfForm.run();
        clearDictation();
        generation++; cancelBiometric(); returnDeadline=0;
        cancelIdleLock();
        if (chat != null) chat.foreground(false);
        dismissTour();
        if (navigationDialog != null) navigationDialog.dismiss();
        for (Dialog dialog : new ArrayList<>(dialogs)) dialog.hide();
        locked = true;
        LinearLayout layout = column();
        layout.setGravity(Gravity.CENTER);
        layout.setPadding(dp(24), dp(24), dp(24), dp(24));
        label(layout, "Enchiridion", 30, true);
        if (biometricEnabled() && biometricsAvailable()) button(layout,"Use biometrics",this::startBiometric);
        if (pinsEnabled()) pinUnlock(layout);
        else button(layout, "Unlock Enchiridion", () -> {
            Intent prompt = getSystemService(KeyguardManager.class)
                .createConfirmDeviceCredentialIntent("Unlock Enchiridion", "Confirm your phone screen lock");
            if (prompt != null && !pendingUnlock) {
                pendingUnlock = true;
                try { startActivityForResult(prompt, 2); }
                catch (RuntimeException unavailable) { pendingUnlock = false; message("Screen lock unavailable."); }
            }
            else message("Set up a screen lock on this phone first.");
        });
        ScrollView lockPage=new ScrollView(this);
        lockPage.setFillViewport(true);
        lockPage.addView(layout);
        setContentView(lockPage);
    }

    private final Runnable restoreFinished = () -> {
        if (resumed && !locked && !isFinishing()) showRestoreState();
    };

    private boolean showRestoreState() {
        RestoreSession.State state = RestoreSession.state(this);
        if (state == null) return false;
        clearDictation();
        // Never reattach an editor from before a restore, including after authentication.
        cancelIdleLock();
        if (chat != null) chat.cancel();
        dismissDialogs();
        dismissTour();
        page = null;
        screen = null;
        LinearLayout stack = column(), panel = column();
        stack.setBackgroundColor(PAPER);
        panel.setGravity(Gravity.CENTER_VERTICAL);
        panel.setPadding(dp(24), dp(24), dp(24), dp(24));
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(panel);
        stack.addView(scroll, new LinearLayout.LayoutParams(-1, -1));
        scrollInsets(stack, scroll);
        if (state == RestoreSession.State.RUNNING) {
            label(panel, "Restoring journal…", 26, true);
            label(panel, "Keep the app open. You can edit again when the restore finishes.", 17, false);
        } else {
            if (state == RestoreSession.State.COMPLETE) {
                label(panel, "Journal restored", 26, true);
                label(panel, "Check your entries and keep your backup file safe.", 17, false);
            } else {
                boolean conflict = state == RestoreSession.State.CONFLICT;
                label(panel, conflict ? "Restore stopped" : "Restore incomplete", 26, true);
                label(panel, conflict ? "The journal changed. We stopped to protect your records."
                    : "We couldn’t confirm the full restore. To retry, choose the same file in Backup & recovery.", 17, false);
                label(panel, "Some items may already be restored. Keep the file and don’t clear your journal.", 17, false);
            }
            button(panel, "Open journal", () -> {
                if (locked || !resumed || RestoreSession.state(this) == RestoreSession.State.RUNNING) return;
                if (!RestoreSession.acknowledge(this)) message("This notice may appear again next time.");
                open(period, date);
            });
        }
        setContentView(stack);
        return true;
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        long deadline=returnDeadline;
        returnDeadline=0;
        if(locked && deadline>SystemClock.elapsedRealtime() && !privacy().getBoolean("manualLock",false)) {
            unlockJournal();
            idleDeadline=deadline;
            idleHandler.removeCallbacks(idleCheck);
            idleHandler.postDelayed(idleCheck,Math.max(0,deadline-SystemClock.elapsedRealtime()));
        } else refreshIdleLock();
        RestoreSession.onFinished = restoreFinished;
        if (!locked && showRestoreState()) return;
        if (!locked) AutomaticBackup.prepareNext(this);
        if (chat != null) chat.foreground(!locked);
    }

    @Override protected void onPause() {
        resumed = false;
        if (resetPdfForm != null) resetPdfForm.run();
        clearDictation();
        generation++;
        cancelBiometric();
        long deadline=idleDeadline;
        cancelIdleLock();
        if (RestoreSession.onFinished == restoreFinished) RestoreSession.onFinished = null;
        if (chat != null) chat.foreground(false);
        // A partially covering activity can pause the journal without stopping it.
        if (extraLock() && !locked) {
            gate();
            if(pendingChange==null && !privacy().getBoolean("immediate",true)) returnDeadline=deadline;
        }
        super.onPause();
    }

    @Override protected void onStop() {
        super.onStop();
        if (extraLock() && !locked) gate();
    }

    @Override protected void onActivityResult(int request, int result, Intent intent) {
        super.onActivityResult(request, result, intent);
        if (request == SAVE_PDF) {
            finishPdfSave(result, intent);
            return;
        }
        if (request == CHANGE_LOCK) { finishChange(result); return; }
        // Backup completion is independent of the lifetime of BackupActivity.
        if (request == 23) return;
        if (request != 2 || !pendingUnlock) return;
        pendingUnlock = false;
        if (result != RESULT_OK || isFinishing() || pinsEnabled()) return;
        unlockJournal();
    }

    private boolean pendingUnlock;
    private void unlockJournal() {
        if (!locked) return;
        generation++; cancelBiometric(); returnDeadline=0;
        if (privacy().getBoolean("manualLock", false)
                && !privacy().edit().remove("manualLock").commit()) {
            message("Could not save the unlock. Please try again.");
            return;
        }
        locked = false;
        AutomaticBackup.prepareNext(this);
        refreshIdleLock();
        if (showRestoreState()) return;
        if (chat != null) chat.foreground(resumed);
        if (page != null && screen != null) setContentView(page);
        else open(period, date);
        for (Dialog dialog : new ArrayList<>(dialogs)) dialog.show();
    }

    private long idleLimitMillis() {
        try { return JournalLockPolicy.intervalMillis(privacy().getLong("idleMillis", 300_000L)); }
        catch (ClassCastException invalidPreference) { return 300_000L; }
    }
    private final Handler idleHandler = new Handler(Looper.getMainLooper());
    private long idleDeadline;
    private final Runnable idleCheck = this::checkIdleLock;

    private void cancelIdleLock() {
        idleDeadline = 0;
        idleHandler.removeCallbacks(idleCheck);
    }

    private void checkIdleLock() {
        if (idleDeadline == 0 || !resumed || locked || isFinishing() || !extraLock()) {
            cancelIdleLock();
            return;
        }
        long remaining = idleDeadline - SystemClock.elapsedRealtime();
        if (remaining <= 0) gate();
        else idleHandler.postDelayed(idleCheck, remaining);
    }

    private void refreshIdleLock() {
        if (!resumed || locked || isFinishing() || !extraLock()) return;
        long now = SystemClock.elapsedRealtime();
        if (idleDeadline != 0 && now >= idleDeadline) {
            gate();
            return;
        }
        long limit = idleLimitMillis();
        if (idleDeadline == 0) idleHandler.postDelayed(idleCheck, limit);
        idleDeadline = now + limit;
    }

    @Override public void onUserInteraction() {
        super.onUserInteraction();
        refreshIdleLock();
    }

    private static Object proxyIdentity(Object proxy, String name, Object[] args) {
        if (name.equals("equals")) return proxy == args[0];
        if (name.equals("hashCode")) return System.identityHashCode(proxy);
        return "Journal input callback";
    }

    // Membership ends on dismiss; callback ownership lasts for the dialog instance.
    private final java.util.Set<Dialog> wrappedDialogs = java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());

    // Exclude this window and its children from Android content capture without disabling TalkBack.
    static void excludeFromCapture(Window window) {
        if (Build.VERSION.SDK_INT >= 29) window.getDecorView().setImportantForContentCapture(
            View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS);
    }

    private <T extends Dialog> T showDialog(T dialog) {
        Window window = dialog.getWindow();
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        excludeFromCapture(window);
        // Dialog input belongs to its own window, not Activity.onUserInteraction().
        Window.Callback original = window.getCallback();
        if (original != null && wrappedDialogs.add(dialog)) {
            window.setCallback((Window.Callback) java.lang.reflect.Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{Window.Callback.class}, (proxy, method, args) -> {
                    String name = method.getName();
                    if (method.getDeclaringClass() == Object.class) return proxyIdentity(proxy, name, args);
                    boolean input = name.equals("dispatchTouchEvent") || name.equals("dispatchKeyEvent")
                        || name.equals("dispatchKeyShortcutEvent") || name.equals("dispatchTrackballEvent")
                        || (name.equals("dispatchGenericMotionEvent") && args[0] instanceof MotionEvent
                            && ((MotionEvent) args[0]).getActionMasked() == MotionEvent.ACTION_SCROLL);
                    if (input) {
                        if (locked || !resumed || !dialog.isShowing()) return true;
                        refreshIdleLock();
                        if (locked) return true;
                    }
                    try { return method.invoke(original, args); }
                    catch (java.lang.reflect.InvocationTargetException failure) { throw failure.getCause(); }
                }));
        }
        if (!dialogs.contains(dialog)) dialogs.add(dialog);
        dialog.setOnDismissListener(ignored -> dialogs.remove(dialog));
        dialog.show();
        if (locked) dialog.hide();
        return dialog;
    }

    private void dismissDialogs() {
        for (Dialog dialog : new ArrayList<>(dialogs)) dialog.dismiss();
    }

    @Override protected void onDestroy() {
        generation++; cancelBiometric(); pinWorker.shutdown();
        cancelIdleLock();
        if (chat != null) chat.cancel();
        dismissDialogs();
        clearDictation();
        super.onDestroy();
    }

    private static final int CHANGE_LOCK=24;
    private final java.util.concurrent.ExecutorService pinWorker=java.util.concurrent.Executors.newSingleThreadExecutor();
    private CancellationSignal biometric;
    private int generation;
    private boolean pinBusy;
    private Runnable pendingChange;
    private long returnDeadline;
    private static final long[] TIMEOUTS={30_000,60_000,120_000,300_000,900_000};
    private static final String[] DURATIONS={"30 seconds","1 minute","2 minutes","5 minutes","15 minutes"};

    private boolean biometricsAvailable() {
        if (Build.VERSION.SDK_INT < 28) return false;
        if (Build.VERSION.SDK_INT == 28) return getPackageManager().hasSystemFeature("android.hardware.fingerprint");
        try {
            android.hardware.biometrics.BiometricManager manager=getSystemService(android.hardware.biometrics.BiometricManager.class);
            if (manager==null) return false;
            int status=Build.VERSION.SDK_INT>=30
                ? manager.canAuthenticate(android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK)
                : manager.canAuthenticate();
            return status==android.hardware.biometrics.BiometricManager.BIOMETRIC_SUCCESS;
        } catch (RuntimeException unavailable) {return false;}
    }
    private boolean biometricEnabled() {
        return Build.VERSION.SDK_INT>=28 && extraLock() && privacy().getBoolean("biometric",false);
    }
    private void cancelBiometric() {
        CancellationSignal old=biometric;
        biometric=null;
        if(old!=null) old.cancel();
    }
    private void startBiometric() {
        if(!locked || !resumed || !biometricEnabled() || biometric!=null || pinBusy) return;
        CancellationSignal signal=new CancellationSignal();
        biometric=signal;
        try {
            new android.hardware.biometrics.BiometricPrompt.Builder(this)
                .setTitle("Unlock Enchiridion")
                .setNegativeButton(pinsEnabled()?"Use journal PIN":"Use screen lock",getMainExecutor(),
                    (d,w)->{if(biometric==signal) cancelBiometric();})
                .build().authenticate(signal,getMainExecutor(),new android.hardware.biometrics.BiometricPrompt.AuthenticationCallback(){
                    @Override public void onAuthenticationSucceeded(android.hardware.biometrics.BiometricPrompt.AuthenticationResult result) {
                        if(biometric!=signal) return;
                        biometric=null;
                        if(resumed && locked && !isFinishing() && biometricEnabled()) unlockJournal();
                    }
                    @Override public void onAuthenticationError(int code,CharSequence reason) {
                        if(biometric!=signal) return;
                        biometric=null;
                        if(resumed && locked) message(pinsEnabled()?"Use your journal PIN or try again.":"Use your phone screen lock or try again.");
                    }
                });
        } catch(RuntimeException e) {cancelBiometric(); message("Biometrics unavailable. Use the other unlock option.");}
    }

    private EditText pinField(LinearLayout box,String hint) {
        EditText field=new EditText(this);
        field.setHint(hint); field.setContentDescription(hint);
        field.setTextColor(INK);field.setHintTextColor(MUTED);
        field.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        field.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING|EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        field.setSaveEnabled(false);field.setLongClickable(false);
        box.addView(field);return field;
    }

    private void showPinWait(TextView status, String readyMessage) {
        long seconds = new JournalPinStore(privacy()).remainingSeconds(System.currentTimeMillis());
        if (seconds == 0) {
            status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            status.setText(readyMessage);
            return;
        }
        // Avoid announcing every tick to screen readers. The prompt announces readiness once.
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_NONE);
        status.setText("Wait " + seconds + (seconds == 1 ? " second" : " seconds") + " before trying again.");
        status.postDelayed(() -> {
            if (locked && status.isAttachedToWindow() && !pinBusy)
                showPinWait(status, "Enter your 6–12 digit PIN.");
        }, 1000);
    }

    private void pinUnlock(LinearLayout box) {
        EditText field=pinField(box,"Journal PIN");
        TextView status=label(box,"Enter your 6–12 digit PIN.",15,false);
        showPinWait(status, "Enter your 6–12 digit PIN.");
        button(box,"Unlock Enchiridion",()->{
            if (new JournalPinStore(privacy()).remainingSeconds(System.currentTimeMillis()) > 0) return;
            if(pinBusy || !locked || !resumed || biometric!=null) return;
            if(field.length()<6 || field.length()>12){status.setText("Use 6–12 digits.");return;}
            runPin(field,false,status,null);
        });
    }

    private void runPin(EditText field,boolean setup,TextView status,Dialog dialog) {
        int token=generation;
        char[] pin=new char[field.length()];
        field.getText().getChars(0,pin.length,pin,0);
        field.setText("");
        pinBusy=true;
        field.setEnabled(false);
        status.setKeepScreenOn(true);
        status.setText(setup?"Preparing PIN…":"Checking PIN…");
        pinWorker.execute(()->{
            String verifier=null;
            boolean ok=false;
            try {
                if(setup) {verifier=JournalPin.create(pin);ok=true;}
                else ok=new JournalPinStore(privacy()).verify(pin,System.currentTimeMillis());
            } catch(Exception unavailable) { /* Keep the journal locked. */ }
            finally {Arrays.fill(pin,(char)0);}
            final String value=verifier;
            final boolean success=ok;
            runOnUiThread(()->{
                pinBusy=false;
                field.setEnabled(true);
                status.setKeepScreenOn(false);
                status.setText("Please try again.");
                if(token!=generation || !resumed || isFinishing() || isDestroyed()) return;
                if(setup) {
                    if(locked || !dialog.isShowing() || !success) return;
                    dialog.dismiss();
                    confirmChange(()->persistPrivacy(privacy().edit().putString("pinVerifier",value)
                        .putInt("pinFailures",0).putLong("pinRetryAt",0).putLong("pinLastAttempt",0).putBoolean("locked",true)));
                } else if(locked && pinsEnabled()) {
                    if(success) unlockJournal();
                    else {
                        showPinWait(status, "Could not verify PIN. Try again.");
                    }
                }
            });
        });
    }

    private void setupPin() {
        LinearLayout box=column(); box.setPadding(dp(20),dp(8),dp(20),dp(8));
        TextView status=label(box,"Use 6–12 digits. Keep your PIN safe. Your phone screen lock cannot replace a forgotten journal PIN.",15,false);
        EditText first=pinField(box,"New journal PIN"), second=pinField(box,"Repeat journal PIN");
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Journal PIN").setView(box)
            .setNegativeButton("Cancel",null).setPositiveButton("Continue",null).create();
        showDialog(dialog);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            if(locked || !resumed || pinBusy) return;
            if(first.length()<6 || first.length()>12 || !TextUtils.equals(first.getText(),second.getText())) {
                status.setText("Enter the same 6–12 digits twice.");return;
            }
            second.setText("");runPin(first,true,status,dialog);
        });
    }

    private void confirmChange(Runnable change) {
        if(locked || !resumed || pendingChange!=null) return;
        try {
            KeyguardManager manager=getSystemService(KeyguardManager.class);
            Intent prompt=manager.isDeviceSecure()?manager.createConfirmDeviceCredentialIntent("App lock","Confirm your phone screen lock"):null;
            if(prompt==null){message("Set up a phone screen lock first.");return;}
            pendingChange=change;
            startActivityForResult(prompt,CHANGE_LOCK);
        } catch(RuntimeException e){pendingChange=null;message("Screen lock unavailable. Nothing changed.");}
    }
    private void finishChange(int result) {
        Runnable change=pendingChange;
        pendingChange=null;
        if(change!=null && result==RESULT_OK && !isFinishing()) change.run();
    }
    private void persistPrivacy(SharedPreferences.Editor edit) {
        SharedPreferences prefs=privacy();
        Map<String,?> before=prefs.getAll();
        if(!edit.commit()) {
            SharedPreferences.Editor rollback=prefs.edit();
            for(String k:new String[]{"pinVerifier","pinFailures","pinLastAttempt","pinRetryAt","locked","biometric","idleMillis","immediate"}) {
                Object v=before.get(k);
                if(v instanceof Boolean) rollback.putBoolean(k,(Boolean)v);
                else if(v instanceof Integer) rollback.putInt(k,(Integer)v);
                else if(v instanceof Long) rollback.putLong(k,(Long)v);
                else if(v instanceof String) rollback.putString(k,(String)v);
                else rollback.remove(k);
            }
            rollback.commit();
            gate();message("Change not confirmed. Check App lock after restarting.");return;
        }
        // Authorising a preference change must not itself unlock the editor.
        if(extraLock() || locked) gate();
    }
    private void lockSettings() {
        boolean enabled=extraLock(), pin=pinsEnabled(), bio=biometricEnabled(), immediate=privacy().getBoolean("immediate",true);
        List<String> items=new ArrayList<>();
        items.add(enabled?"Turn off app lock":"Use phone screen lock");
        items.add(pin?"Change journal PIN":"Set journal PIN");
        if(pin) items.add("Remove PIN and use phone screen lock");
        if(enabled){
            if(Build.VERSION.SDK_INT>=28) items.add(bio?"Disable biometrics":
                biometricsAvailable()?"Enable biometrics":"Biometrics unavailable");
            long interval=idleLimitMillis();
            int index=0;while(TIMEOUTS[index]!=interval) index++;
            items.add("Lock after "+DURATIONS[index]+" of inactivity");
            items.add(immediate?"Use timer when switching apps":"Lock immediately when switching apps");
        }
        showDialog(new AlertDialog.Builder(this).setTitle("App lock").setItems(items.toArray(new String[0]),(d,i)->{
            if(!resumed || locked) return;
            String option=items.get(i);
            if(i==1) {setupPin();return;}
            if(option.equals("Biometrics unavailable")) {
                message("Android has no available enrolled biometric for this app. Use your PIN or phone lock.");
                return;
            }
            if(option.startsWith("Lock after ")) {
                showDialog(new AlertDialog.Builder(this).setTitle("Inactivity timeout").setItems(DURATIONS,(dlg,n)->
                    confirmChange(()->persistPrivacy(privacy().edit().putLong("idleMillis",TIMEOUTS[n])))).create());
                return;
            }
            confirmChange(()->{
                SharedPreferences.Editor edit=privacy().edit();
                if(i==0 || (pin && i==2)) {
                    edit.putBoolean("locked",i!=0 || !enabled).remove("pinVerifier").remove("pinFailures")
                        .remove("pinLastAttempt").remove("pinRetryAt").remove("biometric").remove("immediate");
                } else if(option.endsWith("biometrics")) edit.putBoolean("biometric",!bio);
                else edit.putBoolean("immediate",!immediate);
                persistPrivacy(edit);
            });
        }).setNegativeButton("Cancel",null).create());
    }

    private void open(Period target, LocalDate anchor) {
        open(target, anchor, null);
    }

    private void open(Period target, LocalDate anchor, JournalSearch.Hit hit) {
        if (showRestoreState() || (dirty && !save())) return;
        try { note = data.read(target, anchor); }
        catch (UnreadableEntry error) { note = null; }
        period = target;
        date = anchor;
        promptsSelected = hit == null ? null : Boolean.valueOf(hit.prompt());
        dirty = note != null && data.hasDraft(period, date);
        draw();
        if (dirty) save();
        if (hit != null && note != null) positionMatch(hit);
        String route = reminderTarget;
        reminderTarget = null;
        if (note != null && period == Period.DAY && !data.settings.getBoolean("tourSeen", false)) tour(0);
        else if (Once.APPOINTMENT.name().equals(route)) appointment();
        else if (Once.CHANGE.name().equals(route)) milestones();
    }

    private boolean save() {
        if (note == null) return false;
        dirty = !data.save(period, date, note);
        updateSaveStatus("Saved on this phone");
        if (dailyBar != null) dailyBar.saved(dirty, true);
        return !dirty;
    }

    // A read-only status must not offer a screen reader an action that does nothing.
    private void updateSaveStatus(String message) {
        status.setOnClickListener(dirty ? view -> save() : null);
        status.setClickable(dirty);
        status.setFocusable(dirty);
        status.setTextColor(dirty ? 0xff873522 : MUTED);
        String label = dirty ? SAVE_PENDING : message;
        if (!label.contentEquals(status.getText())) status.setText(label);
    }

    private void refresh() {
        int offset = screen.getScrollY();
        draw();
        ScrollView target = screen;
        target.post(() -> target.scrollTo(0, offset));
    }

    private void update() { save(); refresh(); }
    private int dp(float value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private void message(String text) { Toast.makeText(this, text, Toast.LENGTH_LONG).show(); }
    private LinearLayout column() {
        LinearLayout view = new LinearLayout(this);
        view.setOrientation(LinearLayout.VERTICAL);
        return view;
    }
    private LinearLayout row(LinearLayout parent) {
        LinearLayout view = new LinearLayout(this);
        view.setGravity(Gravity.CENTER_VERTICAL);
        parent.addView(view);
        return view;
    }
    private TextView label(LinearLayout parent, CharSequence text, int size, boolean bold) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(INK);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        parent.addView(view);
        return view;
    }
    private Button button(LinearLayout parent, String text, Runnable action) {
        Button view = actionButton(text);
        view.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams layout = parent.getOrientation() == LinearLayout.HORIZONTAL
            ? new LinearLayout.LayoutParams(0, -2, 1f) : new LinearLayout.LayoutParams(-1, -2);
        layout.setMargins(dp(2), dp(3), dp(2), dp(3));
        parent.addView(view, layout);
        return view;
    }
    private GradientDrawable surface(int fill, int stroke, int width, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fill);
        shape.setCornerRadius(dp(radius));
        shape.setStroke(dp(width), stroke);
        return shape;
    }

    private android.graphics.drawable.StateListDrawable focusSurface(int fill, int stroke, int radius) {
        android.graphics.drawable.StateListDrawable states = new android.graphics.drawable.StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, surface(fill, GREEN, 2, radius));
        states.addState(new int[0], surface(fill, stroke, 1, radius));
        return states;
    }

    private Button actionButton(String title) {
        Button button = new Button(this);
        button.setText(title);
        button.setAllCaps(false);
        button.setTextSize(15);
        button.setTextColor(GREEN);
        button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setMinHeight(dp(48));
        button.setMinimumHeight(dp(48));
        button.setStateListAnimator(null);
        button.setBackgroundTintList(null);
        button.setBackground(new android.graphics.drawable.RippleDrawable(
            ColorStateList.valueOf(0x2419634f), focusSurface(WASH, 0xffa0bbaa, 13), null));
        button.setPadding(dp(10), dp(6), dp(10), dp(6));
        return button;
    }

    private LinearLayout section(String title) {
        LinearLayout card = column();
        card.setBackground(surface(CARD, 0xff91ac9a, 1, 20));
        card.setPadding(dp(16), dp(14), dp(16), dp(12));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(12);
        fields.addView(card, params);
        TextView heading = label(card, title, 21, true);
        heading.setPadding(0, 0, 0, dp(8));
        if (Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        return card;
    }
    private LinearLayout tourSection(int index, String title) {
        LinearLayout section = section(title);
        tourAnchors[index] = section.getChildAt(0);
        return section;
    }

    private EditText input(LinearLayout layout, String hint, boolean single) {
        EditText field = new EditText(this) {
            @Override public InputConnection onCreateInputConnection(EditorInfo info) {
                InputConnection base = super.onCreateInputConnection(info);
                if (base == null) return null;
                // Intercept the runtime interface, including newer overloads without linking newer SDK types.
                return (InputConnection) java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[]{InputConnection.class}, (proxy, method, args) -> {
                        String name = method.getName();
                        if (method.getDeclaringClass() == Object.class) return proxyIdentity(proxy, name, args);
                        boolean lifecycle = name.equals("getHandler") || name.equals("closeConnection")
                            || name.equals("endBatchEdit") || name.equals("finishComposingText");
                        if (!lifecycle) {
                            if (idleDeadline != 0 && SystemClock.elapsedRealtime() >= idleDeadline) checkIdleLock();
                            if (!resumed || locked || isFinishing() || !hasFocus() || !hasWindowFocus()) {
                                if (method.getReturnType() == boolean.class) return false;
                                if (method.getReturnType() == int.class) return 0;
                                return null;
                            }
                        }
                        boolean editing = name.startsWith("commit") || name.startsWith("deleteSurroundingText")
                            || name.equals("setComposingText") || name.equals("replaceText")
                            || name.equals("performContextMenuAction") || name.equals("performEditorAction")
                            || name.equals("sendKeyEvent") || name.equals("performHandwritingGesture");
                        String before = editing && idleDeadline != 0 ? getText().toString() : null;
                        Object result;
                        try { result = method.invoke(base, args); }
                        catch (java.lang.reflect.InvocationTargetException failure) { throw failure.getCause(); }
                        if (before != null && !Boolean.FALSE.equals(result) && !before.contentEquals(getText()))
                            refreshIdleLock();
                        return result;
                    });
            }
        };
        field.setTextColor(INK);
        field.setHintTextColor(MUTED);
        field.setHint(hint);
        field.setSaveEnabled(false);
        field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        field.setImeOptions(field.getImeOptions() | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        field.setContentDescription(hint);
        field.setTextSize(16);
        field.setSingleLine(single);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            | (single ? 0 : InputType.TYPE_TEXT_FLAG_MULTI_LINE));
        field.setGravity(Gravity.TOP);
        field.setBackgroundTintList(null);
        field.setBackground(focusSurface(WASH, EDGE, 13));
        field.setPadding(dp(12), dp(10), dp(12), dp(10));
        layout.addView(field, new LinearLayout.LayoutParams(-1, -2));
        return field;
    }
    // Accessibility is local to this installation. Showing a microphone does not
    // start listening, change keyboards or grant Enchiridion microphone access.
    private static final int DICTATE = 62;
    private static final int REMINDER_PERMISSION = 3;
    private final List<ImageButton> microphones = new ArrayList<>();
    private EditText dictationField;
    private JournalDictation dictation;
    private String dictatedWords;
    private OfflineSpeech speech;
    private AlertDialog speechPanel;

    private SharedPreferences accessibilityOptions() {
        return getSharedPreferences("journal-accessibility", MODE_PRIVATE);
    }

    private boolean microphoneEnabled() {
        return accessibilityOptions().getBoolean("microphone", false);
    }

    private void accessibilitySettings() {
        LinearLayout content = form();
        CheckBox option = checkbox(content, "Show microphone button", microphoneEnabled());
        option.setMinHeight(dp(48));
        label(content, "Tap the microphone beside a writing field to dictate. Words go at the cursor or at the end if you haven’t selected a spot.", 16, false);
        TextView notice = label(content, "This button uses Android’s on-device speech only. It needs microphone access and a supported offline language. If unavailable, you can still type. Your keyboard has its own voice settings.", 15, false);
        notice.setPadding(0, dp(12), 0, dp(8));
        option.setOnCheckedChangeListener((button, enabled) -> {
            accessibilityOptions().edit().putBoolean("microphone", enabled).apply();
            for (ImageButton microphone : microphones) microphone.setVisibility(enabled ? View.VISIBLE : View.GONE);
            if (!enabled) clearDictation();
        });
        discoverySheet("Accessibility", content, "Close");
    }

    private void addMicrophone(LinearLayout header, EditText field, String title) {
        ImageButton microphone = new ImageButton(this);
        microphone.setImageResource(android.R.drawable.ic_btn_speak_now);
        microphone.setColorFilter(GREEN);
        microphone.setBackground(focusSurface(WASH, EDGE, 14));
        microphone.setPadding(dp(10), dp(10), dp(10), dp(10));
        microphone.setScaleType(ImageView.ScaleType.FIT_CENTER);
        microphone.setContentDescription("Dictate into " + title);
        microphone.setVisibility(microphoneEnabled() ? View.VISIBLE : View.GONE);
        microphone.setOnClickListener(view -> startDictation(field));
        microphones.add(microphone);
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(dp(48), dp(48));
        size.setMargins(dp(8), dp(4), 0, dp(4));
        header.addView(microphone, size);
    }

    private void startDictation(EditText field) {
        if (locked || !resumed || !microphoneEnabled() || !field.isShown() || dictation != null) return;
        if (dirty && !save()) return;
        if (!OfflineSpeech.available(this)) {
            message(OfflineSpeech.UNAVAILABLE);
            return;
        }
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, DICTATE);
            return;
        }
        dictationField = field;
        dictation = new JournalDictation(field.getText().toString(), field.isFocused(),
            field.getSelectionStart(), field.getSelectionEnd());
        showDictation();
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(request, permissions, grants);
        if (request == REMINDER_PERMISSION) {
            reportReminderStatus();
            return;
        }
        if (request != DICTATE) return;
        // Never start listening automatically after leaving the journal for a permission screen.
        message(grants.length > 0 && grants[0] == android.content.pm.PackageManager.PERMISSION_GRANTED
            ? "Microphone ready. Tap it again to dictate on this phone."
            : "Microphone access is off. You can still type or enable it in Android settings.");
    }

    private void showDictation() {
        LinearLayout content = form();
        TextView state = label(content, "Starting on this phone…", 17, true);
        state.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        label(content, "Pause to finish. Cancel discards this phrase.", 15, false);
        OfflineSpeech session = new OfflineSpeech(new OfflineSpeech.Listener() {
            public void status(String text) {
                if (!text.contentEquals(state.getText())) state.setText(text);
            }
            public void complete(String words, String problem) {
                if (problem != null) {
                    clearDictation();
                    message(problem);
                    return;
                }
                dictatedWords = words;
                applyDictation();
            }
        });
        speech = session;
        AlertDialog panel = new AlertDialog.Builder(this).setTitle("Offline dictation").setView(content)
            .setNegativeButton("Cancel", (dialog, which) -> clearDictation())
            .setPositiveButton("Finish", null).create();
        speechPanel = panel;
        panel.setOnCancelListener(dialog -> { if (speech == session) clearDictation(); });
        showDialog(panel);
        panel.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(button -> {
            button.setEnabled(false);
            session.stop();
        });
        session.start(this);
    }

    private void applyDictation() {
        if (locked || !resumed || isFinishing() || dictatedWords == null) return;
        EditText field = dictationField;
        int position = dictation.position;
        String addition = dictation.insertion(field.getText(), dictatedWords);
        clearDictation();
        if (!microphoneEnabled() || page == null || !field.isShown()
                || field.getRootView() != page.getRootView() || addition.isEmpty()) {
            message("The entry changed. Please dictate again.");
            return;
        }
        // Use the normal text watcher so saving and Retry work just like typing.
        field.requestFocus();
        field.getText().insert(position, addition);
        field.setSelection(position + addition.length());
        field.bringPointIntoView(field.getSelectionStart());
    }

    private void clearDictation() {
        if (speech != null) speech.cancel();
        speech = null;
        if (speechPanel != null) speechPanel.dismiss();
        speechPanel = null;
        dictationField = null;
        dictation = null;
        dictatedWords = null;
    }

    private EditText writing(LinearLayout card, String key, String title, int lines) {
        LinearLayout header = row(card);
        if (period == Period.DAY || !key.equals("body")) {
            TextView caption = label(header, title, 16, true);
            caption.setPadding(0, dp(9), 0, dp(5));
            caption.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        } else {
            card.setPadding(0, dp(12), 0, 0);
            header.setGravity(Gravity.END);
        }
        EditText input = input(card, "Write here", false);
        addMicrophone(header, input, title);
        input.setTag("writing/" + key);
        input.setContentDescription(title);
        input.setMinLines(lines);
        input.setLineSpacing(dp(2), 1.06f);
        input.setMinimumHeight(dp(48));
        input.setImeOptions(input.getImeOptions() | EditorInfo.IME_FLAG_NO_EXTRACT_UI
            | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        input.setOnFocusChangeListener((v, focused) -> {
            if (dailyBar == null || page == null || v.getRootView() != page.getRootView()) return;
            dailyBar.editing(focused);
            if (focused) dailyBar.saved(dirty, data.notes.contains(period.key(date)));
        });
        input.setText(note.optString(key));
        input.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            public void afterTextChanged(Editable text) {}
            public void onTextChanged(CharSequence text, int start, int before, int count) {
                put(note, key, text.toString());
                save();
            }
        });
        return input;
    }
    private void finishWriting() {
        // Keep the editor and its retry action in place until the write succeeds.
        if (dirty && !save()) return;
        getSystemService(android.view.inputmethod.InputMethodManager.class)
            .hideSoftInputFromWindow(screen.getWindowToken(), 0);
        fields.requestFocus();
        if (dailyBar != null) dailyBar.editing(false);
    }

    private void draw() {
        clearDictation();
        microphones.clear();
        dismissTour();
        dailyBar = null;
        Arrays.fill(tourAnchors, null);
        page = new FrameLayout(this);
        screen = new ScrollView(this);
        screen.setFillViewport(true);
        screen.setBackgroundColor(PAPER);
        fields = column();
        fields.setPadding(dp(16), dp(10), dp(16), dp(28));
        fields.setFocusableInTouchMode(true);
        screen.addView(fields);
        LinearLayout stack = column();
        stack.setBackgroundColor(PAPER);
        stack.addView(screen, new LinearLayout.LayoutParams(-1, 0, 1));
        scrollInsets(stack, screen);
        page.addView(stack, new FrameLayout.LayoutParams(-1, -1));
        setContentView(page);
        drawContent();
        if (note != null) {
            dailyBar = new DailyBar(this, screen, tourAnchors, period, this::finishWriting, () -> { if (dirty) save(); });
            stack.addView(dailyBar, new LinearLayout.LayoutParams(-1, -2));
            if (dirty) dailyBar.saved(true, true);
        }
    }

    private void scrollInsets(LinearLayout stack, ScrollView journal) {
        stack.setOnApplyWindowInsetsListener((view, insets) -> {
            int left, top, right, bottom;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets pad = insets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                left = pad.left; top = pad.top; right = pad.right; bottom = pad.bottom;
            } else {
                left = insets.getSystemWindowInsetLeft(); top = insets.getSystemWindowInsetTop();
                right = insets.getSystemWindowInsetRight(); bottom = insets.getSystemWindowInsetBottom();
            }
            boolean barShown = stack.getChildCount() > 1 && stack.getChildAt(1).getVisibility() == View.VISIBLE;
            journal.setPadding(left, top, right, barShown ? 0 : bottom);
            stack.setPadding(0, 0, 0, barShown ? bottom : 0);
            if (barShown) {
                View bar = stack.getChildAt(1);
                bar.setPadding(left + dp(6), dp(6), right + dp(6), dp(6));
                View focused = journal.findFocus();
                if (focused instanceof EditText) {
                    EditText editor = (EditText) focused;
                    editor.post(() -> {
                        if (editor.isFocused() && editor.getSelectionStart() >= 0)
                            editor.bringPointIntoView(editor.getSelectionStart());
                    });
                }
            }
            return insets;
        });
    }

    // Give long labels their own line when several equal-width buttons would split words.
    private boolean stackJournalActions() {
        android.content.res.Configuration config = getResources().getConfiguration();
        return config.fontScale >= 1.4f || config.screenWidthDp < 340;
    }

    private LinearLayout journalActions(LinearLayout parent) {
        LinearLayout actions = row(parent);
        if (stackJournalActions()) actions.setOrientation(LinearLayout.VERTICAL);
        return actions;
    }

    private void drawContent() {
        LinearLayout header = journalActions(fields);
        boolean stacked = header.getOrientation() == LinearLayout.VERTICAL;
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.enchiridion_mark);
        if (!stacked) header.addView(logo, new LinearLayout.LayoutParams(dp(36), dp(36)));
        TextView title = label(header, "Enchiridion", 22, true);
        title.setPadding(stacked ? 0 : dp(8), 0, 0, 0);
        title.setLayoutParams(stacked ? new LinearLayout.LayoutParams(-1, -2)
            : new LinearLayout.LayoutParams(0, -2, 1));
        Button menu = actionButton("Menu");
        menu.setContentDescription("Open navigation and settings");
        menu.setOnClickListener(view -> menu());
        header.addView(menu);
        tourAnchors[4] = menu;
        boolean daily = period == Period.DAY;
        boolean otherYear = daily && date.getYear() != LocalDate.now().getYear();
        String heading = period.title(date) + (otherYear ? " " + date.getYear() : "");
        TextView dateTitle = label(fields, heading, otherYear ? 25 : 30, false);
        if (daily) {
            dateTitle.setContentDescription("Open daily calendar, " + heading);
            // Keep the full spoken date. Abbreviate only when the actual font needs it.
            String compact = date.format(DateTimeFormatter.ofPattern(otherYear ? "EEE, d MMM uuuu" : "EEE, d MMM"));
            String shortest = date.format(DateTimeFormatter.ofPattern(otherYear ? "d MMM uuuu" : "d MMM"));
            dateTitle.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                int room = v.getWidth() - dateTitle.getCompoundPaddingLeft() - dateTitle.getCompoundPaddingRight();
                String display = dateTitle.getPaint().measureText(heading) <= room ? heading
                    : dateTitle.getPaint().measureText(compact) <= room ? compact : shortest;
                if (!display.contentEquals(dateTitle.getText())) dateTitle.setText(display);
            });
            dateTitle.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, android.R.drawable.ic_menu_today, 0);
            dateTitle.setCompoundDrawableTintList(ColorStateList.valueOf(GREEN));
            dateTitle.setCompoundDrawablePadding(dp(6));
            dateTitle.setMinHeight(dp(48));
            dateTitle.setGravity(Gravity.CENTER_VERTICAL);
            dateTitle.setOnClickListener(v -> calendar());
        }
        dateTitle.setTypeface(Typeface.create("serif", Typeface.BOLD));
        dateTitle.setPadding(0, dp(10), 0, dp(2));
        if (Build.VERSION.SDK_INT >= 28) dateTitle.setAccessibilityHeading(true);
        if (period == Period.WEEK) {
            LocalDate start = period.start(date);
            label(fields, start.format(SHORT_DATE) + " – " + start.plusDays(6).format(SHORT_DATE), 15, false);
        }
        LinearLayout statusRow = journalActions(fields);
        status = label(statusRow, "", 13, false);
        status.setMinHeight(dp(48));
        status.setGravity(Gravity.CENTER_VERTICAL);
        updateSaveStatus(note == null ? "Editing paused" :
            data.notes.contains(period.key(date)) ? "Saved on this phone" : "Empty entry");
        status.setLayoutParams(stacked ? new LinearLayout.LayoutParams(-1, -2)
            : new LinearLayout.LayoutParams(0, -2, 1));
        Button insights = actionButton("✦  Insights");
        insights.setContentDescription("Insights");
        tourAnchors[3] = insights;
        accent(insights);
        insights.setOnClickListener(v -> { if (!dirty || save()) offlineInsights(); });
        statusRow.addView(insights);
        LinearLayout nav = journalActions(fields);
        String unit = period.name().toLowerCase(java.util.Locale.ROOT);
        button(nav, "Previous", () -> open(period, period.shift(date, -1)))
            .setContentDescription("Previous " + unit);
        Button current = button(nav, period == Period.DAY ? "Today" : "Current", () -> open(period, LocalDate.now()));
        if (!daily) current.setContentDescription("Current " + unit);
        button(nav, "Next", () -> open(period, period.shift(date, 1)))
            .setContentDescription("Next " + unit);
        periodShortcuts("top");
        if (note == null) {
            LinearLayout warning = section("This entry could not be read");
            label(warning, "The saved entry and any draft have been left untouched. You can still open another date.", 16, false);
            button(warning, "Try reading again", () -> open(period, date));
            return;
        }
        switch (period) {
            case DAY: daily(); break;
            case WEEK: weekly(); break;
            case MONTH: monthly(); break;
            case QUARTER: quarterly(); break;
            case YEAR: yearly(); break;
        }
        periodShortcuts("bottom");
    }

    // Keep the selected day, even if its week began in a different month.
    // open() saves pending writing first and stays here if saving fails.
    private void periodShortcuts(String position) {
        LinearLayout shortcuts = row(fields);
        // Period is ordered from Daily to Yearly, like the main menu.
        Period[] levels = Period.values();
        int current = period.ordinal();
        if (current > 0) periodButton(shortcuts, levels[current - 1], "smaller", position);
        if (current + 1 < levels.length) periodButton(shortcuts, levels[current + 1], "larger", position);
    }

    private void periodButton(LinearLayout shortcuts, Period destination, String direction, String position) {
        LocalDate selectedDay = date;
        String label = "Go to " + destination.label;
        Button shortcut = button(shortcuts, label, () -> open(destination, selectedDay));
        shortcut.setTag(direction + "-period-" + position);
        String title = destination.title(selectedDay);
        if (destination == Period.DAY) title += " " + selectedDay.getYear();
        shortcut.setContentDescription(label + ", " + title);
    }

    private void calendar() {
        Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setTitle("Journal calendar");
        LinearLayout content = column();
        content.setPadding(dp(10), dp(12), dp(10), dp(10));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);
        dialog.setContentView(scroll);
        Window window = dialog.getWindow();
        window.setBackgroundDrawable(surface(0xfff3f8f4, EDGE, 1, 21));
        window.setLayout(Math.min(dp(510), page.getWidth() - dp(12)), -2);
        navigationDialog = dialog;
        calendarMonth(content, date.withDayOfMonth(1), dialog);
        showDialog(dialog);
    }

    private void calendarHeader(LinearLayout content, String unit, String title, Runnable back,
                                Runnable choose, Runnable next) {
        content.removeAllViews();
        LinearLayout bar = row(content);
        Button left = actionButton("‹"), right = actionButton("›");
        left.setContentDescription("Previous " + unit);
        right.setContentDescription("Next " + unit);
        left.setOnClickListener(v -> back.run());
        right.setOnClickListener(v -> next.run());
        left.setTextSize(22);
        right.setTextSize(22);
        bar.addView(left, new LinearLayout.LayoutParams(dp(48), -2));
        Button heading = button(bar, title, choose);
        heading.setTextSize(16);
        heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        heading.setContentDescription(unit.equals("month") ? "Choose month and year" : "Return to calendar");
        if (Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        bar.addView(right, new LinearLayout.LayoutParams(dp(48), -2));
    }

    private int calendarColour(Period kind) {
        switch (kind) {
            case WEEK: return 0xff355c81;
            case MONTH: return 0xff695281;
            case QUARTER: return 0xff894522;
            case YEAR: return 0xff17636b;
            default: return GREEN;
        }
    }

    private void calendarTile(LinearLayout line, Period kind, String title, String spoken,
                              boolean saved, boolean current, Runnable openEntry) {
        int tint = calendarColour(kind);
        boolean compact = kind == Period.DAY || kind == Period.WEEK;
        Button tile = actionButton(title);
        tile.setContentDescription(spoken);
        tile.setOnClickListener(view -> openEntry.run());
        tile.setSelected(current);
        tile.setTextSize(compact ? 14 : 13);
        tile.setTextColor(saved ? 0xffffffff : tint);
        tile.setPadding(0, dp(2), 0, dp(2));
        tile.setIncludeFontPadding(false);
        if (current) tile.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        int light = kind == Period.DAY ? 0xfff3f8f4 : 0x12000000 | (tint & 0xffffff);
        int edge = current ? (saved ? 0xffb0e1bf : tint) : (saved ? tint : light);
        GradientDrawable fill = surface(saved ? tint : light, edge, current ? 2 : 0, 12);
        tile.setBackground(new android.graphics.drawable.RippleDrawable(
            ColorStateList.valueOf(0x35347862), fill, null));
        LinearLayout.LayoutParams cell = new LinearLayout.LayoutParams(0, -1, 1);
        cell.setMargins(dp(1), dp(1), dp(1), dp(1));
        line.addView(tile, cell);
    }

    private void calendarReview(LinearLayout row, Period kind, LocalDate anchor, String caption, Dialog dialog) {
        boolean saved = data.hasEntry(kind, anchor);
        String description = kind.label + " review, " + kind.title(anchor) + (saved ? ", entry saved" : ", empty");
        String text = kind == Period.WEEK ? caption + (saved ? "\n•" : "")
            : kind.label + "\n" + caption + (saved ? " •" : "");
        calendarTile(row, kind, text, description, saved, false, () -> { dialog.dismiss(); open(kind, anchor); });
    }

    private void calendarMonth(LinearLayout content, LocalDate month, Dialog dialog) {
        String monthName = Period.MONTH.title(month);
        calendarHeader(content, "month", monthName + "  ▾",
            () -> calendarMonth(content, month.minusMonths(1), dialog),
            () -> calendarYear(content, month, dialog),
            () -> calendarMonth(content, month.plusMonths(1), dialog));
        LinearLayout weekdays = row(content);
        for (DayOfWeek weekday : DayOfWeek.values()) {
            String name = weekday.getDisplayName(stackJournalActions() ? java.time.format.TextStyle.NARROW
                : java.time.format.TextStyle.SHORT, Locale.getDefault());
            TextView day = label(weekdays, name, 12, true);
            day.setContentDescription(weekday.getDisplayName(java.time.format.TextStyle.FULL, Locale.getDefault()));
            day.setPadding(0, dp(7), 0, dp(4));
            day.setTextColor(MUTED);
            day.setGravity(Gravity.CENTER);
            day.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        }
        LocalDate firstWeek = Period.WEEK.start(month);
        LocalDate end = month.plusMonths(1);
        for (LocalDate monday = firstWeek; monday.isBefore(end); monday = monday.plusWeeks(1)) {
            LinearLayout week = row(content);
            for (int col = 0; col < 7; col++) {
                LocalDate day = monday.plusDays(col);
                if (day.isBefore(month) || !day.isBefore(end)) {
                    // Match the buttons' height policy. A wrap-content Space collapses partial weeks.
                    LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(0, -1, 1);
                    gap.setMargins(dp(1), 0, dp(1), 0);
                    week.addView(new Space(this), gap);
                    continue;
                }
                boolean saved = data.hasEntry(Period.DAY, day);
                boolean event = false;
                if (saved) {
                    try { event = array(data.read(Period.DAY, day), "milestones").length() > 0; }
                    catch (UnreadableEntry ignored) { /* Keep the recorded marker. */ }
                }
                String spoken = day.format(DateTimeFormatter.ofPattern("EEEE d MMMM uuuu"))
                    + (saved ? ", entry saved" : ", empty") + (event ? ", milestone" : "");
                calendarTile(week, Period.DAY, day.getDayOfMonth() + (event ? "\n★" : saved ? "\n•" : ""), spoken,
                    saved, day.equals(date), () -> { dialog.dismiss(); open(Period.DAY, day); });
            }
        }
        LinearLayout key = row(content);
        key.setPadding(dp(3), dp(9), dp(3), dp(4));
        TextView weeks = label(key, "Weekly reviews", 14, true);
        weeks.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        label(key, "• Entry recorded", 12, false).setTextColor(MUTED);
        LinearLayout numbers = row(content);
        for (LocalDate monday = firstWeek; monday.isBefore(end); monday = monday.plusWeeks(1)) {
            // A shared week must open the same review from either month, keeping the browsed month in view.
            LocalDate anchor = monday.isBefore(month) ? month : monday;
            calendarReview(numbers, Period.WEEK, anchor, "W" + Period.WEEK.weekNumber(anchor), dialog);
        }
        LinearLayout longer = row(content);
        longer.setPadding(0, dp(6), 0, dp(7));
        calendarReview(longer, Period.MONTH, month, month.format(DateTimeFormatter.ofPattern("MMM")), dialog);
        calendarReview(longer, Period.QUARTER, month, Period.QUARTER.title(month).split(" · ")[0], dialog);
        calendarReview(longer, Period.YEAR, month, Period.YEAR.title(month), dialog);
        LinearLayout actions = journalActions(content);
        button(actions, "Jump to date", () -> {
            LocalDate initial = month.equals(date.withDayOfMonth(1)) ? date : month;
            DatePickerDialog picker = new DatePickerDialog(this, (view, year, monthIndex, day) -> {
                dialog.dismiss();
                open(Period.DAY, LocalDate.of(year, monthIndex + 1, day));
            }, initial.getYear(), initial.getMonthValue() - 1, initial.getDayOfMonth());
            picker.setButton(DialogInterface.BUTTON_POSITIVE, "Open day", picker);
            picker.setButton(DialogInterface.BUTTON_NEGATIVE, "Cancel", picker);
            showDialog(picker);
        });
        button(actions, "Go to today", () -> { dialog.dismiss(); open(Period.DAY, LocalDate.now()); });
        button(actions, "Close", dialog::dismiss);
        if (month.equals(date.withDayOfMonth(1))) calendarNeighbours(content, dialog);
    }

    // Offer recorded days around the selected date, even across gaps of several years.
    private void calendarNeighbours(LinearLayout content, Dialog dialog) {
        LinearLayout links = journalActions(content);
        LocalDate selected = date;
        INSIGHT_WORK.execute(() -> {
            EntryNeighbours entries;
            try {
                entries = new EntryNeighbours(data.dates(Period.DAY), selected,
                    day -> data.hasEntry(Period.DAY, day));
            } catch (RuntimeException unreadable) {
                // Keep the calendar usable even if a stored date cannot be indexed.
                return;
            }
            runOnUiThread(() -> {
                // Changing months removes the old row. Never populate a closed or locked view.
                if (locked || !resumed || !dialog.isShowing() || links.getParent() != content) return;
                calendarEntryLink(links, dialog, "Earlier entry", entries.earlier);
                calendarEntryLink(links, dialog, "Later entry", entries.later);
            });
        });
    }

    private void calendarEntryLink(LinearLayout links, Dialog dialog, String caption, LocalDate target) {
        if (target == null) return;
        button(links, caption + "\n" + target.format(EVENT_DATE), () -> {
            if (locked || !resumed) return;
            // open() blocks a failed save. Close the calendar so Retry is accessible.
            dialog.dismiss();
            open(Period.DAY, target);
        });
    }

    private void calendarYear(LinearLayout content, LocalDate selected, Dialog dialog) {
        calendarHeader(content, "year", Period.YEAR.title(selected) + "  ▴",
            () -> calendarYear(content, selected.minusYears(1), dialog),
            () -> calendarMonth(content, selected, dialog),
            () -> calendarYear(content, selected.plusYears(1), dialog));
        label(content, "• Monthly entry recorded", 14, false).setPadding(dp(5), dp(10), 0, dp(8));
        for (int start = 1; start <= 12; start += 3) {
            LinearLayout months = row(content);
            for (int col = 0; col < 3; col++) {
                LocalDate month = selected.withMonth(start + col);
                boolean saved = data.hasEntry(Period.MONTH, month);
                String title = month.format(DateTimeFormatter.ofPattern("MMM")) + (saved ? " •" : "");
                String spoken = Period.MONTH.title(month) + (saved ? ", monthly entry saved" : ", empty");
                calendarTile(months, Period.MONTH, title, spoken, saved, month.equals(selected),
                    () -> calendarMonth(content, month, dialog));
            }
        }
        button(content, "Back to calendar", () -> calendarMonth(content, selected, dialog));
    }

    private LinearLayout form() {
        LinearLayout form = column();
        form.setPadding(dp(22), dp(6), dp(22), 0);
        return form;
    }

    private Spinner picker(LinearLayout form, String description, String[] values) {
        Spinner picker = new Spinner(this);
        picker.setContentDescription(description);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, values);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        picker.setAdapter(adapter);
        form.addView(picker, new LinearLayout.LayoutParams(-1, dp(48)));
        return picker;
    }

    private void editDialog(String title, LinearLayout form, EditText focus, Consumer<AlertDialog> submit) {
        editDialog(title, form, focus, submit, null);
    }

    private void editDialog(String title, LinearLayout form, EditText focus, Consumer<AlertDialog> submit, Runnable remove) {
        ScrollView editor = new ScrollView(this);
        editor.addView(form);
        AlertDialog.Builder builder = new AlertDialog.Builder(this).setTitle(title).setView(editor)
            .setNegativeButton("Cancel", null).setPositiveButton("Save", null);
        if (remove != null) builder.setNeutralButton("Remove", (dialog, which) ->
            showDialog(new AlertDialog.Builder(this).setMessage("Remove this log?")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Remove", (confirmation, action) -> remove.run()).create()));
        AlertDialog dialog = builder.create();
        focus.requestFocus();
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
            | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        showDialog(dialog);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> submit.accept(dialog));
        focus.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI
            | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        focus.setOnEditorActionListener((view, event, key) -> {
            if (event != EditorInfo.IME_ACTION_DONE) return false;
            submit.accept(dialog);
            return true;
        });
    }

    private void daily() {
        dailyGoals();
        quickLog();
        dailyWriting();
    }

    private void dailyGoals() {
        LinearLayout plan = tourSection(0, "🎯 Goals and intentions");
        for (JSONObject event : objects(array(note, "milestones")))
            button(plan, "★  " + event.optString("title"), () -> {
                if (!dirty || save()) milestoneDetail(null, date, event);
            });
        writing(plan, "intention", "What is my intention today?", 1);
        if (note.opt("goals") instanceof String) writing(plan, "goals", "Earlier goals for today", 2);
        List<JSONObject> weekly, tasks;
        try {
            weekly = data.goals(Period.WEEK, date);
            tasks = data.goals(Period.DAY, date);
        } catch (UnreadableEntry error) {
            label(plan, error.getMessage() + " Carried goals are unavailable.", 15, false);
            for (JSONObject task : objects(array(note, "tasks"))) check(plan, task, "", "done");
            if (note.has("step")) writing(plan, "step", "My small step towards this week’s goals", 2);
            return;
        }
        for (JSONObject task : tasks) {
            CheckBox box = check(plan, task, linkedText(task, weekly), "done");
            JSONObject local = findGoal("tasks", task.optString("id"));
            if (local != null) {
                box.setOnLongClickListener(view -> {
                    goalEditor("tasks", "Daily goal", "weekly goal", weekly, local);
                    return true;
                });
            }
        }
        button(plan, "Add daily goal", () -> goalEditor("tasks", "Daily goal", "weekly goal", weekly, null));
        if (!weekly.isEmpty()) {
            label(plan, "This week", 15, true);
            for (JSONObject goal : weekly) label(plan, goal.optString("text"), 16, false);
            button(plan, "Open weekly goals", () -> open(Period.WEEK, date));
        }
        if (note.has("step")) writing(plan, "step", "My small step towards this week’s goals", 2);
    }

    private RadioButton writingChoice(RadioGroup group, String title) {
        RadioButton choice = new RadioButton(this);
        choice.setId(View.generateViewId());
        choice.setText(title);
        choice.setTextSize(15);
        choice.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        choice.setGravity(Gravity.CENTER);
        choice.setButtonDrawable(null);
        choice.setMinHeight(dp(48));
        choice.setPadding(dp(6), dp(6), dp(6), dp(6));
        int[][] states = {{android.R.attr.state_checked}, {}};
        choice.setTextColor(new ColorStateList(states, new int[]{0xffffffff, GREEN}));
        android.graphics.drawable.StateListDrawable background = new android.graphics.drawable.StateListDrawable();
        background.addState(states[0], surface(GREEN, GREEN, 1, 13));
        background.addState(states[1], focusSurface(WASH, EDGE, 13));
        choice.setBackground(background);
        boolean stacked = group.getOrientation() == LinearLayout.VERTICAL;
        RadioGroup.LayoutParams sizing = stacked ? new RadioGroup.LayoutParams(-1, -2)
            : new RadioGroup.LayoutParams(0, -2, 1);
        sizing.setMargins(dp(2), 0, dp(2), stacked ? dp(4) : 0);
        group.addView(choice, sizing);
        return choice;
    }

    private void dailyWriting() {
        String[][] questions = {
            {"feel", "How did the day go?"},
            {"thanks", "What was I grateful for today?"},
            {"happened", "What happened today?"},
            {"well", "What went well?"},
            {"challenge", "What challenged me, and what did I learn?"},
            {"nourish", "How did movement, food, water and rest affect how I felt?"},
            {"connect", "Who did I connect with?"},
            {"notice", "What did I pause and notice?"},
            {"learn", "What did I learn or practise?"},
            {"give", "What kindness or help did I offer?"},
            {"helped", "What helped me take these steps, and what got in the way?"},
            {"support", "What support, rest or boundary did I need?"},
            {"tomorrow", "What did today teach me about what would help tomorrow?"}
        };
        reflection("Daily reflection", "What’s on my mind?", "Write here", questions);
    }

    private void reflection(String title, String bodyLabel, String hint, String[][] questions) {
        LinearLayout card = tourSection(2, title);
        RadioGroup modes = new RadioGroup(this);
        modes.setOrientation(stackJournalActions() ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        card.addView(modes, new LinearLayout.LayoutParams(-1, -2));
        RadioButton free = writingChoice(modes, "Free writing");
        free.setTag("reflection/free");
        RadioButton prompts = writingChoice(modes, "Prompts");
        LinearLayout journal = column(), reminders = column();
        card.addView(journal);
        card.addView(reminders);
        EditText body = writing(journal, "body", bodyLabel, 4);
        body.setHint(hint);
        // Give the last card a full reading area so Reflect can scroll past the trackers.
        // A soft keyboard must not shrink the editor around the insertion point.
        ScrollView viewport = screen;
        int endPadding = fields.getPaddingBottom();
        viewport.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (body.isFocused() && r - l == or - ol && b - t < ob - ot) return;
            int available = viewport.getHeight() - viewport.getPaddingTop() - viewport.getPaddingBottom();
            int space = available - journal.getTop() - body.getTop() - card.getPaddingBottom() - endPadding;
            int minimum = Math.max(dp(48), space);
            if (body.getMinimumHeight() != minimum) body.setMinimumHeight(minimum);
        });
        label(reminders, "Optional reminders. Answer any that help.", 15, false)
            .setPadding(0, dp(12), 0, dp(4));
        guided(reminders, questions);

        // Keep both editors alive. Changing the view must never save a blank day.
        modes.setOnCheckedChangeListener((group, id) -> {
            promptsSelected = id == prompts.getId();
            journal.setVisibility(promptsSelected ? View.GONE : View.VISIBLE);
            reminders.setVisibility(promptsSelected ? View.VISIBLE : View.GONE);
        });
        if (promptsSelected == null) {
            promptsSelected = note.optString("body").trim().isEmpty()
                && Arrays.stream(questions).anyMatch(q -> !note.optString(q[0]).trim().isEmpty());
        }
        modes.check(promptsSelected ? prompts.getId() : free.getId());
    }

    private void guided(LinearLayout card, String[][] prompts) {
        for (String[] prompt : prompts) writing(card, prompt[0], prompt[1], 2);
    }

    private CheckBox check(LinearLayout card, JSONObject item, String detail, String key) {
        String id = item.optString("id");
        CheckBox check = new CheckBox(this);
        check.setTextColor(INK);
        check.setButtonTintList(ColorStateList.valueOf(GREEN));
        check.setText(item.optString("text") + (detail.isEmpty() ? "" : "\n" + detail));
        JSONObject stored = note.optJSONObject(key);
        check.setChecked(stored != null && stored.optBoolean(id));
        check.setOnCheckedChangeListener((view, checked) -> {
            JSONObject flags = note.optJSONObject(key);
            if (flags == null) {
                flags = new JSONObject();
                put(note, key, flags);
            }
            put(flags, id, checked);
            save();
        });
        card.addView(check);
        return check;
    }

    private String linkedText(JSONObject item, List<JSONObject> links) {
        String id = item.optString("parent");
        for (JSONObject link : links) if (id.equals(link.optString("id"))) return link.optString("text");
        return item.optString("parentText");
    }

    private void goalEditor(String field, String title, String link, List<JSONObject> links, JSONObject existing) {
        LinearLayout form = form();
        EditText text = input(form, title, true);
        if (existing != null) text.setText(existing.optString("text"));
        List<String> names = new ArrayList<>();
        names.add("No linked " + link);
        for (JSONObject item : links) names.add(item.optString("text"));
        Spinner selection = links.isEmpty() ? null : picker(form, "Linked " + link, names.toArray(new String[0]));
        if (selection != null && existing != null) {
            for (int index = 0; index < links.size(); index++) {
                if (existing.optString("parent").equals(links.get(index).optString("id"))) selection.setSelection(index + 1);
            }
        }
        editDialog(title, form, text, dialog -> {
            String value = text.getText().toString().trim();
            if (value.isEmpty()) { text.setError("Enter a goal"); return; }
            int selected = selection == null ? 0 : selection.getSelectedItemPosition();
            JSONObject parent = selected == 0 ? new JSONObject() : links.get(selected - 1);
            JSONObject goal = existing == null ? item(value, "") : existing;
            put(goal, "text", value);
            if (selection != null || existing == null) {
                put(goal, "parent", parent.optString("id"));
                put(goal, "parentText", parent.optString("text"));
            }
            JSONArray goals = array(note, field);
            if (existing == null) goals.put(goal);
            put(note, field, goals);
            dialog.dismiss();
            update();
        });
    }

    private JSONObject findGoal(String field, String id) {
        for (JSONObject goal : objects(array(note, field))) {
            if (id.equals(goal.optString("id"))) return goal;
        }
        return null;
    }

    private void weeklyGoals(LinearLayout goals) {
        List<JSONObject> active = data.goals(Period.WEEK, date);
        List<JSONObject> currentIntentions = data.intentions(date);
        button(goals, "Add a goal for this week",
            () -> goalEditor("currentGoals", "This week's goal", "monthly intention", currentIntentions, null));
        if (active.isEmpty()) label(goals, "Goals planned in the previous week also appear here.", 15, false);
        for (JSONObject goal : active) {
            String detail = linkedText(goal, currentIntentions);
            String progress;
            try {
                int count = data.actionCount(goal.optString("id"), date);
                progress = count + (count == 1 ? " daily action completed" : " daily actions completed");
            } catch (UnreadableEntry error) { progress = "Daily progress unavailable"; }
            CheckBox box = check(goals, goal, detail.isEmpty() ? progress : detail + " · " + progress, "done");
            JSONObject local = findGoal("currentGoals", goal.optString("id"));
            if (local != null) box.setOnLongClickListener(view -> {
                goalEditor("currentGoals", "This week's goal", "monthly intention", currentIntentions, local);
                return true;
            });
        }
    }

    private void weekly() {
        LinearLayout goals = tourSection(0, "This week’s goals");
        try { weeklyGoals(goals); }
        catch (UnreadableEntry error) { label(goals, error.getMessage() + " Weekly goals are unavailable.", 15, false); }
        String plan = "";
        try { plan = data.read(Period.WEEK, date.minusWeeks(1)).optString("plan"); }
        catch (UnreadableEntry error) { label(goals, error.getMessage(), 15, false); }
        if (!plan.isEmpty()) {
            label(goals, "Last week’s plan", 15, true);
            label(goals, plan, 16, false);
        }
        charts(Period.WEEK);
        reflection("Weekly reflection", "Reflection on the past week",
            "What helped this week? What would I try next week?", new String[][] {
            {"plan", "What will I put into practice next week?"},
            {"improved", "Did I improve?"}, {"how", "How did I improve?"},
            {"amount", "How much improvement did I notice?"}, {"further", "How could I improve further?"},
            {"better", "How could I have done better this week?"}
        });
        LinearLayout next = section("Goals for next week");
        LocalDate nextWeek = Period.WEEK.shift(date, 1);
        List<JSONObject> intentions;
        try { intentions = data.intentions(nextWeek); }
        catch (UnreadableEntry error) { label(next, error.getMessage(), 15, false); return; }
        for (JSONObject goal : objects(array(note, "goals"))) {
            String description = linkedText(goal, intentions);
            button(next, goal.optString("text") + (description.isEmpty() ? "" : "\n" + description),
                () -> goalEditor("goals", "Weekly goal", "monthly intention", intentions, goal));
        }
        button(next, "Add a goal for next week", () -> goalEditor("goals", "Weekly goal", "monthly intention", intentions, null));
        monthLink(next, nextWeek);
        LocalDate weekEnd = nextWeek.plusDays(6);
        if (nextWeek.getMonth() != weekEnd.getMonth()) monthLink(next, weekEnd);
    }

    private void monthLink(LinearLayout card, LocalDate day) {
        button(card, day.format(DateTimeFormatter.ofPattern("MMMM")) + " intentions", () -> open(Period.MONTH, day));
    }

    private void monthly() {
        LinearLayout plan = tourSection(0, "🌱 Monthly intentions");
        List<JSONObject> intentions = objects(array(note, "intentions"));
        for (JSONObject intention : intentions) check(plan, intention, "", "intentionsDone");
        button(plan, "Add intention", () -> goalEditor("intentions", "Monthly intention", "", Collections.emptyList(), null));

        LinearLayout goals = section("Goals for this month");
        for (JSONObject goal : objects(array(note, "monthlyGoals"))) {
            CheckBox box = check(goals, goal, linkedText(goal, intentions), "done");
            box.setOnLongClickListener(view -> {
                goalEditor("monthlyGoals", "Monthly goal", "monthly intention", intentions, goal);
                return true;
            });
        }
        button(goals, "Add monthly goal",
            () -> goalEditor("monthlyGoals", "Monthly goal", "monthly intention", intentions, null));

        LinearLayout achievements = section("Weekly goal achievements");
        try { monthlyWeeklyGoals(achievements); }
        catch (UnreadableEntry error) { label(achievements, error.getMessage() + " Achievements are unavailable.", 15, false); }
        LinearLayout links = section("Weekly reviews");
        for (LocalDate week = Period.WEEK.start(Period.MONTH.start(date));
             week.isBefore(Period.MONTH.shift(date, 1)); week = week.plusWeeks(1)) {
            reviewLink(links, Period.WEEK, week, "body", "plan", "improved", "how", "amount", "further", "better");
        }
        charts(Period.MONTH);
        reflection("Monthly reflection", "Reflection on the month",
            "Which weeks felt different? What changed in my routine?", new String[][] {
            {"monthReview", "What progress did I make on my goals this month?"},
            {"differences", "What might explain the differences between weeks?"}, {"mitigate", "What could I change to help?"}
        });
    }

    private void monthlyWeeklyGoals(LinearLayout card) {
        Map<String, JSONObject> goals = new LinkedHashMap<>();
        Set<String> completedInWeek = new HashSet<>();
        LocalDate first = Period.MONTH.start(date);
        for (LocalDate week = Period.WEEK.start(first); week.isBefore(first.plusMonths(1)); week = week.plusWeeks(1)) {
            JSONObject review = data.read(Period.WEEK, week);
            for (JSONObject goal : data.goals(Period.WEEK, week)) {
                String id = goal.optString("id");
                if (id.isEmpty()) continue;
                goals.put(id, goal);
                if (completed(review, goal)) completedInWeek.add(id);
            }
        }
        if (goals.isEmpty()) label(card, "Weekly goals appear here when you have one for this month.", 15, false);
        JSONObject results = note.optJSONObject("weeklyAchievements");
        for (Map.Entry<String, JSONObject> entry : goals.entrySet()) {
            String id = entry.getKey();
            String name = entry.getValue().optString("text");
            label(card, name, 16, true);
            RadioGroup choices = new RadioGroup(this);
            choices.setOrientation(getResources().getConfiguration().fontScale > 1.3f
                ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
            RadioButton yes = outcomeChoice(choices, "Achieved", name);
            RadioButton no = outcomeChoice(choices, "Not achieved", name);
            if (results != null && results.has(id)) choices.check(results.optBoolean(id) ? yes.getId() : no.getId());
            else if (completedInWeek.contains(id)) choices.check(yes.getId());
            choices.setOnCheckedChangeListener((group, checked) -> {
                JSONObject stored = note.optJSONObject("weeklyAchievements");
                if (stored == null) { stored = new JSONObject(); put(note, "weeklyAchievements", stored); }
                put(stored, id, checked == yes.getId());
                save();
            });
            card.addView(choices);
        }
    }

    private RadioButton outcomeChoice(RadioGroup group, String title, String goal) {
        RadioButton choice = new RadioButton(this);
        choice.setId(View.generateViewId());
        choice.setText(title);
        choice.setContentDescription(goal + ", " + title);
        choice.setMinHeight(dp(48));
        group.addView(choice);
        return choice;
    }

    private void quarterly() {
        LinearLayout links = tourSection(0, "Review these three months");
        for (int index = 0; index < 3; index++) {
            LocalDate month = Period.QUARTER.start(date).plusMonths(index);
            reviewLink(links, Period.MONTH, month, "body", "monthReview", "differences", "mitigate");
        }
        charts(Period.QUARTER);
        reflection("Quarterly reflection", "Reflection on the quarter",
            "Looking across three months, which changes lasted?", new String[][] {
            {"quarterReview", "What stands out across these three months?"}
        });
    }

    private void yearly() {
        LinearLayout links = tourSection(0, "Quarterly reviews");
        for (int index = 0; index < 4; index++) {
            LocalDate quarter = Period.YEAR.start(date).plusMonths(index * 3L);
            reviewLink(links, Period.QUARTER, quarter, "body", "quarterReview");
        }
        charts(Period.YEAR);
        reflection("Yearly reflection", "Reflection on the year",
            "What were my turning points this year? What do I want to carry forward?", new String[][] {
            {"best", "What mattered most this year?"}, {"learnt", "What did I learn about what supported me?"},
            {"next", "What would I like to carry into next year?"}
        });
    }

    private void reviewLink(LinearLayout card, Period period, LocalDate anchor, String... keys) {
        button(card, period.title(anchor), () -> open(period, anchor));
        JSONObject review;
        try { review = data.read(period, anchor); }
        catch (UnreadableEntry error) { label(card, error.getMessage(), 14, false); return; }
        for (String key : keys) {
            String excerpt = review.optString(key).trim();
            if (excerpt.isEmpty()) continue;
            TextView preview = label(card, excerpt, 15, false);
            preview.setMaxLines(3);
            preview.setEllipsize(TextUtils.TruncateAt.END);
            preview.setPadding(dp(8), 0, dp(8), dp(8));
            return;
        }

    }

    private JSONObject habits() { return parse(data.settings.getString("habits", "{}")); }

    private List<String> trackers(boolean hidden) {
        List<String> keys = new ArrayList<>(Arrays.asList(BUILT_INS));
        habits().keys().forEachRemaining(keys::add);
        if (!hidden) keys.removeIf(key -> !data.settings.getBoolean("enabled/" + key, true));
        return keys;
    }

    private String trackerName(String key) { return habits().optString(key, key); }
    private String waterUnit() { return data.settings.getString("waterUnit", "L"); }

    private String unit(String key) {
        switch (key) {
            case "Water": return waterUnit();
            case "Sleep": return "hours";
            case "Mood": return "/ 5";
            case "Energy": return "/ 10";
            case "Exercise": case "Meditation": return "min";
            default: return data.settings.getString("unit/" + key, "count");
        }
    }

    private void quickLog() {
        LinearLayout card = tourSection(1, "🌿 Quick log");
        List<String> enabled = trackers(false);
        if (enabled.isEmpty()) button(card, "Choose trackers", this::trackerMenu);
        // Keep the morning actions first without reordering the review charts.
        List<Pair<String, String>> tiles = new ArrayList<>();
        boolean meals = enabled.remove("Food");
        if (meals) tiles.add(Pair.create("Food", "Meal"));
        if (enabled.remove("Mood")) tiles.add(Pair.create("Mood", "Mood"));
        if (meals) tiles.add(Pair.create("Food", "Snack"));
        for (String key : enabled) tiles.add(Pair.create(key, trackerName(key)));
        int columns = getResources().getConfiguration().fontScale >= 1.5f
            || getResources().getConfiguration().screenWidthDp < 320 ? 1 : 2;
        LinearLayout line = null;
        int index = 0;
        for (Pair<String, String> item : tiles) {
            String key = item.first, name = item.second;
            if (index % columns == 0) line = row(card);
            Runnable log = key.equals("Socialising") ? this::socialEditor
                : key.equals("Mood") ? this::quickMood
                : () -> record(key, -1, key.equals("Food") ? name : "");
            Button tile = button(line, name, log);
            if (key.equals("Mood") || (key.equals("Food") && name.equals("Meal"))) {
                tile.setBackground(new android.graphics.drawable.RippleDrawable(
                    ColorStateList.valueOf(0x2419634f), focusSurface(0xfff5f9f2, 0xff719984, 13), null));
                tile.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            }
            tile.getLayoutParams().height = LinearLayout.LayoutParams.MATCH_PARENT;
            tile.setMinHeight(dp(52));
            tile.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            tile.setPadding(dp(14), dp(9), dp(12), dp(9));
            String tally = trackerTally(key, name);
            if (!tally.isEmpty()) {
                SpannableString caption = new SpannableString(name + "\n" + tally);
                caption.setSpan(new android.text.style.RelativeSizeSpan(.86f), name.length() + 1,
                    caption.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                tile.setText(caption);
            }
            tile.setContentDescription("Log " + name + (tally.isEmpty() ? "" : ", " + tally));
            index++;
        }
        if (columns == 2 && index % 2 == 1) line.addView(new Space(this), new LinearLayout.LayoutParams(0, 1, 1));
        loggedEntries(card);
    }

    private String trackerTally(String key, String name) {
        if (key.equals("Socialising")) {
            double answer = socialResult(note);
            if (Double.isNaN(answer)) return "";
            return answer == 1 ? "Yes" : "No";
        }
        double value = JournalData.value(note, key, name);
        if (!Double.isFinite(value)) return "";
        if (key.equals("Food")) return format(value) + " logged";
        return format(displayValue(key, value)) + " " + unit(key);
    }

    private void loggedEntries(LinearLayout card) {
        LinearLayout list = column();
        for (String key : trackers(true)) {
            if (key.equals("Socialising") && !Double.isNaN(socialResult(note))) {
                JSONObject social = note.optJSONObject("social");
                String who = social == null ? "" : social.optString("who");
                String detail = socialResult(note) == 1 ? "Yes" : "No";
                logEntry(list, "Socialising", detail + (who.isEmpty() ? "" : " · " + who), "", this::socialEditor);
                continue;
            }
            JSONArray entries = array(note, key);
            for (int index = 0; index < entries.length(); index++) {
                JSONObject entry = entries.optJSONObject(index);
                if (entry == null) continue;
                int position = index;
                boolean food = key.equals("Food");
                String kind = entry.optString("kind", "Meal");
                String name = food ? kind : trackerName(key);
                String detail = entry.optString("value") + (food ? "" : " " + entry.optString("unit", unit(key)));
                String time = entry.optString("time");
                logEntry(list, name, detail, time,
                    () -> record(key, position, kind));
            }
        }
        if (list.getChildCount() == 0) return;

        LinearLayout group = column();
        card.addView(group);
        LinearLayout heading = row(group);
        heading.setPadding(dp(2), dp(18), dp(2), dp(9));
        TextView title = label(heading, "Logged entries", 17, true);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        if (Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        TextView count = label(heading, String.valueOf(list.getChildCount()), 13, true);
        count.setTextColor(GREEN);
        count.setBackground(surface(WASH, WASH, 0, 20));
        count.setPadding(dp(10), dp(2), dp(10), dp(2));
        count.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        title.setContentDescription("Logged entries, " + list.getChildCount());
        addLoggedShortcut(card, title, list.getChildCount());

        // Use one continuous surface. Dividers do not create extra focus stops.
        list.setBackground(surface(0xfff3f8f3, 0xffb0c8b8, 1, 15));
        list.setClipToOutline(true);
        GradientDrawable divider = new GradientDrawable();
        divider.setColor(0xffc8dbce);
        divider.setSize(1, dp(1));
        list.setDividerDrawable(divider);
        list.setDividerPadding(dp(14));
        list.setShowDividers(LinearLayout.SHOW_DIVIDER_MIDDLE);
        group.addView(list);
    }

    // Skip the tracker grid when the user just wants to review an earlier log.
    private void addLoggedShortcut(LinearLayout card, TextView destination, int count) {
        TextView heading = (TextView)tourAnchors[1];
        String summary = count + (count == 1 ? " entry" : " entries");
        Button shortcut = actionButton(summary + " ↓");
        shortcut.setTextSize(14);
        shortcut.setContentDescription("Jump to logged entries, " + count);
        shortcut.setOnClickListener(view -> {
            if (dailyBar != null && destination.isAttachedToWindow()) dailyBar.showLoggedEntries(destination);
        });

        // Measure the labels with the current font, including Android's large-text scaling.
        int width = getResources().getConfiguration().screenWidthDp;
        float required = heading.getPaint().measureText(heading.getText().toString())
            + shortcut.getPaint().measureText(shortcut.getText().toString()) + dp(36);
        if (required > dp(width) - dp(64)) {
            card.addView(shortcut, 1, new LinearLayout.LayoutParams(-1, -2));
            return;
        }
        card.removeView(heading);
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(0, 0, 0, dp(6));
        heading.setPadding(0, 0, dp(8), 0);
        header.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        header.addView(shortcut, new LinearLayout.LayoutParams(-2, -2));
        card.addView(header, 0);
    }

    private void logEntry(LinearLayout list, String name, String detail, String time, Runnable edit) {
        // The whole row is one button. TalkBack should never have to navigate
        // through the icon, time and value separately to reach the editor.
        LinearLayout entry = new LinearLayout(this) {
            @Override public CharSequence getAccessibilityClassName() { return Button.class.getName(); }
        };
        entry.setGravity(Gravity.CENTER_VERTICAL);
        entry.setMinimumHeight(dp(56));
        entry.setPadding(dp(14), dp(10), dp(14), dp(10));
        entry.setBackground(new android.graphics.drawable.RippleDrawable(
            ColorStateList.valueOf(0x2419634f), focusSurface(0, 0, 12), null));
        entry.setContentDescription("Edit " + name + " · " + detail + (time.isEmpty() ? "" : " · " + time));
        entry.setFocusable(true);
        entry.setOnClickListener(v -> edit.run());
        list.addView(entry);

        LinearLayout text = column();
        text.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        entry.addView(text, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout caption = row(text);
        TextView tracker = label(caption, name, 15, true);
        tracker.setTextColor(GREEN);
        tracker.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        if (!time.isEmpty()) {
            // Allow room for the full tracker name on narrow displays and at large text sizes.
            boolean stack = getResources().getConfiguration().fontScale > 1.6f
                || getResources().getConfiguration().screenWidthDp < 340 || time.length() > 8;
            TextView clock = label(stack ? text : caption, time, 13, false);
            clock.setTextColor(MUTED);
            clock.setFontFeatureSettings("tnum");
            if (!stack) clock.setPaddingRelative(dp(8), 0, 0, 0);
        }
        TextView value = label(text, detail, 15, false);
        value.setPadding(0, dp(2), 0, 0);
        ImageView pencil = new ImageView(this);
        pencil.setImageResource(R.drawable.logged_edit);
        pencil.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams icon = new LinearLayout.LayoutParams(dp(18), dp(18));
        icon.setMarginStart(dp(12));
        entry.addView(pencil, icon);
    }

    private void socialEditor() {
        JSONObject old = note.optJSONObject("social");
        LinearLayout form = form();
        RadioGroup answers = new RadioGroup(this);
        answers.setOrientation(LinearLayout.HORIZONTAL);
        RadioButton yes = new RadioButton(this);
        yes.setId(View.generateViewId());
        yes.setText("Yes");
        answers.addView(yes);
        RadioButton no = new RadioButton(this);
        no.setId(View.generateViewId());
        no.setText("No");
        answers.addView(no);
        form.addView(answers);
        EditText who = input(form, "Who was it with? (optional)", true);
        TextView help = label(form, "Separate people or groups with commas.", 14, false);
        double existing = socialResult(note);
        if (!Double.isNaN(existing)) answers.check(existing == 1 ? yes.getId() : no.getId());
        if (old != null) who.setText(old.optString("who"));
        boolean show = answers.getCheckedRadioButtonId() == yes.getId();
        who.setVisibility(show ? View.VISIBLE : View.GONE);
        help.setVisibility(show ? View.VISIBLE : View.GONE);
        answers.setOnCheckedChangeListener((group, id) -> {
            boolean showField = id == yes.getId();
            who.setVisibility(showField ? View.VISIBLE : View.GONE);
            help.setVisibility(showField ? View.VISIBLE : View.GONE);
        });
        AlertDialog.Builder builder = new AlertDialog.Builder(this).setTitle("Did I socialise?")
            .setView(form).setNegativeButton("Cancel", null).setPositiveButton("Save", null);
        if (!Double.isNaN(existing)) builder.setNeutralButton("Remove", (editor, which) ->
            showDialog(new AlertDialog.Builder(this).setMessage("Remove this day's socialising check-in and its contact details?")
                .setNegativeButton("Cancel", null).setPositiveButton("Remove", (confirmation, action) -> {
                    note.remove("social");
                    // Older builds may also have stored this day's check-in as minutes.
                    note.remove("Socialising");
                    update();
                }).create()));
        AlertDialog dialog = builder.create();
        showDialog(dialog);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            int choice = answers.getCheckedRadioButtonId();
            if (choice == View.NO_ID) { message("Choose Yes or No."); return; }
            JSONObject result = new JSONObject();
            put(result, "yes", choice == yes.getId());
            put(result, "who", choice == yes.getId() ? who.getText().toString().trim() : "");
            put(note, "social", result);
            dialog.dismiss();
            update();
        });
    }

    private void quickMood() {
        LinearLayout panel = form();
        label(panel, "Tap a rating to save it.", 16, false);
        LinearLayout labels = row(panel);
        TextView low = label(labels, "1 · Low", 14, true);
        low.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        label(labels, "5 · High", 14, true);
        labels.setPadding(dp(3), dp(16), dp(3), dp(5));
        LinearLayout choices = row(panel);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("How is your mood?")
            .setView(panel).setNegativeButton("Cancel", null).create();
        for (int n = 1; n <= 5; n++) {
            String score = String.valueOf(n);
            Button choice = button(choices, score, () -> {
                if (!dialog.isShowing() || locked) return;
                dialog.dismiss();
                JSONObject entry = new JSONObject();
                put(entry, "value", score);
                put(entry, "unit", unit("Mood"));
                appendRecord("Mood", array(note, "Mood"), entry);
                update();
            });
            choice.setPadding(0, dp(6), 0, dp(6));
            choice.setTextSize(18);
            choice.setMinHeight(dp(54));
            choice.setContentDescription("Save mood " + score + " out of 5");
        }
        showDialog(dialog);
    }

    // Stay on this device. Never suggest food from later dates, snacks or damaged records.
    private void recentMeals(LinearLayout panel, EditText field) {
        List<String> meals = new ArrayList<>();
        for (int offset = 0; offset < 7 && meals.size() < 2; offset++) {
            JSONObject day;
            try { day = offset == 0 ? note : data.read(Period.DAY, date.minusDays(offset)); }
            catch (UnreadableEntry unavailable) { continue; }
            JSONArray food = array(day, "Food");
            for (int i = food.length() - 1; i >= 0 && meals.size() < 2; i--) {
                JSONObject entry = food.optJSONObject(i);
                if (entry == null || !"Meal".equals(entry.optString("kind", "Meal"))) continue;
                String value = entry.optString("value").trim();
                if (!value.isEmpty() && meals.stream().noneMatch(value::equalsIgnoreCase)) meals.add(value);
            }
        }
        if (meals.isEmpty()) return;
        label(panel, "Recent meals · tap to fill", 14, true).setPadding(0, dp(12), 0, dp(3));
        for (String meal : meals) {
            Button recent = button(panel, meal, () -> {
                field.setText(meal);
                field.requestFocus();
                field.setSelection(field.length());
            });
            recent.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            recent.setContentDescription("Use recent meal: " + meal);
            recent.setMaxLines(1);
            recent.setEllipsize(TextUtils.TruncateAt.END);
        }
    }

    private void appendRecord(String key, JSONArray records, JSONObject entry) {
        put(entry, "time", LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm")));
        records.put(entry);
        put(note, key, records);
    }

    private void record(String key, int index, String kind) {
        JSONArray records = array(note, key);
        JSONObject old = records.optJSONObject(index);
        boolean food = key.equals("Food");
        String unit = old == null ? unit(key) : old.optString("unit", unit(key));
        LinearLayout form = form();
        EditText field = input(form, food ? "What did you have?" : "Amount (" + unit + ")", true);
        if (food && old == null && "Meal".equals(kind)) recentMeals(form, field);
        if (!food) numeric(field, false);
        if (old != null) {
            field.setText(old.optString("value"));
            field.setSelectAllOnFocus(true);
        }
        Spinner foodKind = food && old != null ? picker(form, "Food type", new String[]{"Meal", "Snack"}) : null;
        if (foodKind != null && kind.equals("Snack")) foodKind.setSelection(1);
        editDialog(food ? kind : trackerName(key), form, field, dialog -> {
            String text = field.getText().toString().trim();
            if (text.isEmpty()) { field.setError("Enter a value"); return; }
            double value = number(text);
            double scale = scale(key);
            if (!food && (!Double.isFinite(value) || value < 0 || (key.equals("Water") && value == 0) ||
                (scale > 0 && (value < 1 || value > scale || value != Math.rint(value))))) {
                field.setError("Check the amount");
                return;
            }
            JSONObject record = old == null ? new JSONObject() : old;
            put(record, "value", text);
            if (food) put(record, "kind", foodKind == null ? kind : foodKind.getSelectedItem());
            else put(record, "unit", unit);
            if (old == null) appendRecord(key, records, record);
            else put(note, key, records);
            dialog.dismiss();
            update();
        }, old == null ? null : () -> {
            records.remove(index);
            update();
        });
    }

    private void numeric(EditText input, boolean integer) {
        input.setInputType(InputType.TYPE_CLASS_NUMBER | (integer ? 0 : InputType.TYPE_NUMBER_FLAG_DECIMAL));
    }

    private double scale(String key) { return key.equals("Mood") ? 5 : key.equals("Energy") ? 10 : 0; }
    private String targetKey(String key, String kind) { return "target/" + key + "/" + kind; }
    private double target(String key, String kind) { return number(data.settings.getString(targetKey(key, kind), "")); }
    private boolean atMost(String key) { return data.settings.getBoolean("atMost/" + key, false); }

    private String format(double value) {
        java.text.NumberFormat format = java.text.NumberFormat.getNumberInstance();
        format.setMaximumFractionDigits(3);
        return format.format(value);
    }

    private double displayValue(String key, double value) {
        return key.equals("Water") ? value / waterFactor(waterUnit()) : value;
    }

    private String reviewTracker;

    private void charts(Period review) {
        Period bucket = review == Period.YEAR ? Period.QUARTER : review == Period.QUARTER ? Period.MONTH
            : review == Period.MONTH ? Period.WEEK : Period.DAY;
        String title = bucket == Period.DAY ? "Compare days" : bucket == Period.WEEK ? "Compare weeks"
            : bucket == Period.MONTH ? "Compare months" : "Compare quarters";
        LinearLayout card = tourSection(1, title);
        List<String> keys = trackers(false);
        if (keys.isEmpty()) {
            button(card, "Choose trackers", this::trackerMenu);
            return;
        }
        List<LocalDate> dates = new ArrayList<>();
        List<List<JSONObject>> groups = new ArrayList<>();
        Set<String> logged = new HashSet<>();
        LocalDate end = review.shift(date, 1);
        for (LocalDate day = review.start(date); day.isBefore(end); day = day.plusDays(1)) {
            // Start the first partial week on the first of the month, not the previous Monday.
            if (dates.isEmpty() || bucket.start(day).equals(day)) {
                dates.add(day);
                groups.add(new ArrayList<>());
            }
            JSONObject readings = new JSONObject();
            if (data.notes.contains(Period.DAY.key(day)) || data.hasDraft(Period.DAY, day)) {
                try {
                    JSONObject entry = data.read(Period.DAY, day);
                    // Retain tracking fields only while switching between charts.
                    for (String key : keys) {
                        if (!Double.isFinite(value(entry, key, "Meal"))) continue;
                        logged.add(key);
                        put(readings, key, entry.opt(key));
                        if (key.equals("Socialising")) put(readings, "social", entry.opt("social"));
                    }
                } catch (UnreadableEntry error) {
                    label(card, error.getMessage() + " Charts are unavailable for this period.", 15, true);
                    return;
                }
            }
            groups.get(groups.size() - 1).add(readings);
        }
        if (logged.isEmpty()) {
            label(card, "No tracking logs for this period yet.", 15, false);
            return;
        }
        keys.removeIf(key -> !logged.contains(key));
        String[] names = new String[keys.size()];
        for (int i = 0; i < keys.size(); i++) names[i] = trackerName(keys.get(i));
        Spinner metric = picker(card, "Review tracker", names);
        int initial = keys.indexOf(reviewTracker);
        if (initial < 0) initial = Math.max(0, keys.indexOf("Mood"));
        metric.setSelection(initial);
        LinearLayout chart = column();
        card.addView(chart);
        showReviewChart(chart, keys.get(initial), review, dates, groups);
        metric.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onNothingSelected(AdapterView<?> parent) {}
            public void onItemSelected(AdapterView<?> parent, View view, int index, long id) {
                String key = keys.get(index);
                if (key.equals(chart.getTag()) || page == null || metric.getRootView() != page.getRootView()) return;
                reviewTracker = key;
                showReviewChart(chart, key, review, dates, groups);
            }
        });
    }

    private void showReviewChart(LinearLayout chart, String key, Period review,
                                 List<LocalDate> dates, List<List<JSONObject>> groups) {
        chart.removeAllViews();
        chart.setTag(key);
        boolean food = key.equals("Food"), social = key.equals("Socialising");
        if (review != Period.WEEK) {
            String method = food ? "Totals on days with food logs." : social ? "Yes responses out of days logged."
                : "Daily average on logged days only.";
            label(chart, method + "  — No log", 14, false).setTextColor(MUTED);
        } else {
            boolean targets = !social && (Double.isFinite(target(key, food ? "Meal" : ""))
                || (food && Double.isFinite(target(key, "Snack"))));
            label(chart, targets ? "✓ Target met   ○ Target missed   — No log" : "— No log", 14, false).setTextColor(MUTED);
        }
        if (food) {
            series(chart, key, "Meal", review, dates, groups);
            series(chart, key, "Snack", review, dates, groups);
        } else if (social) socialChart(chart, review, dates, groups);
        else series(chart, key, "", review, dates, groups);
    }

    private void series(LinearLayout chart, String key, String kind, Period review,
                        List<LocalDate> dates, List<List<JSONObject>> groups) {
        boolean food = key.equals("Food");
        if (food) label(chart, kind + "s", 15, true).setPadding(0, dp(7), 0, 0);
        String unit = food ? "" : " " + unit(key);
        double target = target(key, kind);
        boolean hasTarget = Double.isFinite(target), upper = atMost(key);
        if (hasTarget) label(chart, "Daily target " + (upper ? "≤ " : "≥ ") + format(displayValue(key, target)) + unit, 13, false);
        double max = Math.max(scale(key), hasTarget ? target : 0);
        List<ChartPoint> points = new ArrayList<>();
        for (List<JSONObject> group : groups) {
            ChartPoint point = new ChartPoint(group, key, kind, target, upper);
            points.add(point);
            if (Double.isFinite(point.amount)) max = Math.max(max, point.amount);
        }
        List<String> captions = captions(review, dates);
        int columnWidth = chartLabelWidth(captions);
        for (int index = 0; index < dates.size(); index++) {
            ChartPoint point = points.get(index);
            String detail = point.logged == 0 ? "—" : format(displayValue(key, point.amount)) + unit;
            if (review == Period.WEEK && point.logged > 0 && hasTarget) detail += point.met == 1 ? "  ✓" : "  ○";
            chartRow(chart, captions.get(index), columnWidth, detail, point.amount / Math.max(max, Double.MIN_NORMAL));
            if (review != Period.WEEK) chartCoverage(chart, point, hasTarget);
        }
    }

    private List<String> captions(Period review, List<LocalDate> dates) {
        List<String> captions = new ArrayList<>();
        for (LocalDate day : dates) {
            String title = review == Period.WEEK ? day.format(DateTimeFormatter.ofPattern("EEE d"))
                : review == Period.QUARTER ? day.format(DateTimeFormatter.ofPattern("MMM"))
                : review == Period.YEAR ? Period.QUARTER.title(day).split(" · ")[0]
                : Period.WEEK.title(day).split(" · ")[0];
            captions.add(title.replace(' ', '\u00a0'));
        }
        return captions;
    }

    private int chartLabelWidth(List<String> captions) {
        TextView probe = new TextView(this);
        probe.setTextSize(14);
        float longest = 0;
        for (String caption : captions) longest = Math.max(longest, probe.getPaint().measureText(caption));
        return (int) Math.ceil(longest) + dp(10);
    }

    private void chartRow(LinearLayout chart, String caption, int columnWidth, String detail, double fraction) {
        LinearLayout line = row(chart);
        TextView date = label(line, caption, 14, false);
        date.setSingleLine(true);
        date.setLayoutParams(new LinearLayout.LayoutParams(columnWidth, -2));
        ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        bar.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        bar.setProgressTintList(ColorStateList.valueOf(GREEN));
        if (Double.isNaN(fraction)) bar.setVisibility(View.INVISIBLE);
        else bar.setProgress((int) Math.round(1000 * fraction));
        line.addView(bar, new LinearLayout.LayoutParams(0, dp(12), 1));
        TextView text = label(line, detail, 14, false);
        text.setPadding(dp(7), dp(4), 0, dp(4));
        text.setMaxWidth(dp(142));
        text.setMaxLines(2);
        text.setEllipsize(TextUtils.TruncateAt.END);
        text.setContentDescription(detail.replace("✓", "target met").replace("○", "target missed").replace("—", "No log"));
    }

    private void chartCoverage(LinearLayout chart, ChartPoint point, boolean hasTarget) {
        String text = point.coverage();
        if (hasTarget && point.logged > 0) text += " · " + point.met + "/" + point.logged + " met target";
        TextView caption = label(chart, text, 13, false);
        caption.setTextColor(MUTED);
        caption.setPadding(0, 0, 0, dp(6));
    }

    private void socialChart(LinearLayout chart, Period review, List<LocalDate> dates, List<List<JSONObject>> groups) {
        List<String> captions = captions(review, dates);
        int width = chartLabelWidth(captions);
        for (int index = 0; index < dates.size(); index++) {
            ChartPoint point = new ChartPoint(groups.get(index), "Socialising", "", Double.NaN, false);
            String detail = point.logged == 0 ? "—" : review == Period.WEEK ? (point.total == 1 ? "Yes" : "No")
                : (int) point.total + "/" + point.logged + " yes";
            chartRow(chart, captions.get(index), width, detail, point.amount);
            if (review != Period.WEEK) chartCoverage(chart, point, false);
        }
        Map<String, Integer> recurring = socialContacts(groups);
        if (!recurring.isEmpty()) {
            label(chart, "Who came up more than once", 15, true).setPadding(0, dp(8), 0, 0);
            recurring.forEach((name, count) -> label(chart, name + " · " + count + " days", 14, false));
            label(chart, "Who else would I like to spend time with?", 14, false);
        }
    }

    private static final DateTimeFormatter EVENT_DATE = DateTimeFormatter.ofPattern("d MMM uuuu");

    private void milestones() {
        if (dirty && !save()) return;
        LinearLayout list = form();
        ScrollView scroll = new ScrollView(this);
        scroll.addView(list);
        AlertDialog timeline = new AlertDialog.Builder(this).setTitle("Milestones").setView(scroll)
            .setNegativeButton("Close", null).create();
        accent(button(list, "Add milestone", () -> milestoneEditor(timeline, date, null, null)));
        TextView state = label(list, "Looking on this phone…", 14, false);
        state.setTextColor(MUTED);
        state.setPadding(0, dp(8), 0, dp(8));
        showDialog(timeline);
        JournalData source = data;
        INSIGHT_WORK.execute(() -> {
            List<Pair<LocalDate, JSONObject>> events = new ArrayList<>();
            int skipped = 0;
            List<LocalDate> days = source.dates(Period.DAY);
            Collections.reverse(days);
            for (LocalDate day : days) {
                try {
                    for (JSONObject item : objects(array(source.read(Period.DAY, day), "milestones")))
                        events.add(Pair.create(day, item));
                } catch (UnreadableEntry ex) { skipped++; }
            }
            String statusLine = events.isEmpty() ? "Mark a change in your life, like starting a job or moving house."
                : "Newest first  ·  On this phone";
            String caption = skipped == 0 ? statusLine : statusLine + "\nDays that couldn’t be read: " + skipped;
            runOnUiThread(() -> {
                if (!dialogs.contains(timeline) || isDestroyed()) return;
                state.setText(caption);
                milestonePage(list, timeline, events, 0);
            });
        });
    }

    private void milestonePage(LinearLayout list, Dialog timeline, List<Pair<LocalDate, JSONObject>> events, int start) {
        int end = Math.min(events.size(), start + 25);
        for (int i = start; i < end; i++) {
            Pair<LocalDate, JSONObject> event = events.get(i);
            label(list, "★  " + event.first.format(EVENT_DATE), 14, true).setTextColor(GREEN);
            Button link = button(list, event.second.optString("title"),
                () -> milestoneDetail(timeline, event.first, event.second));
            link.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        }
        if (end < events.size()) {
            Button more = button(list, "Show earlier milestones", () -> {});
            more.setOnClickListener(v -> { list.removeView(more); milestonePage(list, timeline, events, end); });
        }
    }

    private void milestoneEditor(Dialog timeline, LocalDate initial, Dialog parent, JSONObject previous) {
        LinearLayout content = form();
        LocalDate[] selected = {initial};
        Button when = button(content, initial.format(EVENT_DATE), () -> {});
        when.setContentDescription("Milestone date");
        when.setOnClickListener(v -> {
            LocalDate start = selected[0];
            DatePickerDialog picker = new DatePickerDialog(this, (view, y, m, d) -> {
                selected[0] = LocalDate.of(y, m + 1, d);
                when.setText(selected[0].format(EVENT_DATE));
            }, start.getYear(), start.getMonthValue() - 1, start.getDayOfMonth());
            picker.setButton(DialogInterface.BUTTON_POSITIVE, "Set date", picker);
            showDialog(picker);
        });
        EditText title = input(content, "Milestone title", true);
        EditText detail = input(content, "Optional note", false);
        for (EditText field : new EditText[]{title, detail}) {
            field.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
            field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
            field.setSaveEnabled(false);
        }
        label(content, "Saved with this day. Not included in AI summaries.", 14, false).setTextColor(MUTED);
        if (previous != null) {
            when.setEnabled(false);
            title.setText(previous.optString("title"));
            detail.setText(previous.optString("note"));
        }
        String id = previous == null ? UUID.randomUUID().toString() : previous.optString("id");
        editDialog(previous == null ? "Add milestone" : "Edit milestone", content, title, editor -> {
            String text = title.getText().toString().trim();
            if (text.isEmpty()) { title.setError("Give this milestone a title"); return; }
            JSONObject event = new JSONObject();
            put(event, "id", id);
            put(event, "title", text);
            put(event, "note", detail.getText().toString().trim());
            if (!saveMilestone(selected[0], event, false)) return;
            editor.dismiss();
            if (parent != null) parent.dismiss();
            if (timeline != null) { timeline.dismiss(); milestones(); }
        });
    }

    private boolean saveMilestone(LocalDate day, JSONObject event, boolean remove) {
        if (locked || event.optString("id").isEmpty()) return false;
        JSONObject record;
        try { record = data.read(Period.DAY, day); }
        catch (UnreadableEntry ex) { message(ex.getMessage()); return false; }
        if (record.has("milestones") && record.optJSONArray("milestones") == null) {
            message("Milestones could not be read. The day was left unchanged."); return false;
        }
        JSONArray events = array(record, "milestones");
        for (int i = events.length() - 1; i >= 0; i--) {
            JSONObject old = events.optJSONObject(i);
            if (old != null && old.optString("id").equals(event.optString("id"))) events.remove(i);
        }
        if (!remove) events.put(event);
        if (events.length() == 0) record.remove("milestones");
        else put(record, "milestones", events);
        boolean ok = data.save(Period.DAY, day, record);
        if (period == Period.DAY && date.equals(day)) {
            note = record;
            dirty = !ok;
            refresh();
        }
        if (!ok) message("Couldn’t finish saving. Keep this open and try again.");
        return ok;
    }

    private void milestoneDetail(Dialog timeline, LocalDate day, JSONObject event) {
        LinearLayout content = form();
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);
        AlertDialog detail = new AlertDialog.Builder(this).setTitle(day.format(EVENT_DATE)).setView(scroll)
            .setNegativeButton("Back", null).create();
        label(content, event.optString("title"), 19, true).setTextColor(GREEN);
        if (!event.optString("note").isEmpty()) label(content, event.optString("note"), 15, false);
        milestoneComparison(content, day);
        button(content, "Open day", () -> {
            detail.dismiss();
            if (timeline != null) timeline.dismiss();
            open(Period.DAY, day);
        });
        button(content, "Edit milestone", () -> milestoneEditor(timeline, day, detail, event));
        button(content, "Remove milestone", () -> showDialog(new AlertDialog.Builder(this)
            .setMessage("Remove just this milestone? Your other writing and logs will stay on this day.")
            .setNegativeButton("Cancel", null).setPositiveButton("Remove", (confirmation, ignored) -> {
                if (!saveMilestone(day, event, true)) return;
                detail.dismiss();
                if (timeline != null) { timeline.dismiss(); milestones(); }
            }).create()));
        showDialog(detail);
    }

    private void milestoneComparison(LinearLayout content, LocalDate day) {
        label(content, "Before & after", 17, true).setPadding(0, dp(12), 0, 0);
        String[] keys = {"Sleep", "Mood", "Energy", "Exercise"};
        Spinner tracker = picker(content, "Milestone tracker", keys);
        LinearLayout windows = row(content);
        Button week = button(windows, "7 days", () -> {});
        Button month = button(windows, "30 days", () -> {});
        LinearLayout results = column();
        content.addView(results);
        int[] days = {7};
        Runnable update = () -> {
            results.removeAllViews();
            for (Button button : new Button[]{week, month}) {
                boolean selected = (days[0] == 7) == (button == week);
                button.setSelected(selected);
                button.setTextColor(selected ? 0xffffffff : GREEN);
                button.setBackground(surface(selected ? GREEN : WASH, GREEN, 1, 13));
            }
            String key = keys[Math.max(0, tracker.getSelectedItemPosition())];
            milestoneAverages(results, day, key, days[0]);
        };
        week.setOnClickListener(v -> { days[0] = 7; update.run(); });
        month.setOnClickListener(v -> { days[0] = 30; update.run(); });
        tracker.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onItemSelected(AdapterView<?> parent, View v, int position, long id) { update.run(); }
            public void onNothingSelected(AdapterView<?> parent) {}
        });
        update.run();
    }

    private void milestoneAverages(LinearLayout results, LocalDate day, String key, int days) {
        LocalDate today = LocalDate.now();
        NavigableMap<LocalDate, Double> values = new TreeMap<>();
        int unreadable = 0;
        for (int offset = -days; offset <= days; offset++) {
            LocalDate at = day.plusDays(offset);
            if (offset == 0 || at.isAfter(today)) continue;
            try {
                double amount = value(data.read(Period.DAY, at), key, "");
                if (Double.isFinite(amount)) values.put(at, amount);
            } catch (UnreadableEntry ex) { unreadable++; }
        }
        boolean complete = !day.plusDays(days).isAfter(today);
        boolean sparse = false;
        for (boolean after : new boolean[]{false, true}) {
            LocalDate start = after ? day.plusDays(1) : day.minusDays(days);
            LocalDate end = after ? day.plusDays(days) : day.minusDays(1);
            LinearLayout box = column();
            box.setBackground(surface(after ? 0xffdeede2 : 0xffedf1eb, 0xffd6e4db, 1, 14));
            box.setPadding(dp(12), dp(8), dp(12), dp(8));
            LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(-1, -2);
            layout.topMargin = dp(6);
            results.addView(box, layout);
            label(box, after ? "After" : "Before", 14, true).setTextColor(GREEN);
            if (start.isAfter(today)) {
                label(box, "Starts " + start.format(EVENT_DATE), 14, false);
                continue;
            }
            OfflineInsights.Span span = new OfflineInsights.Span(start, end.isAfter(today) ? today : end, values);
            dateLabel(box, span, EVENT_DATE);
            label(box, span.logged > 0 ? insightValue(key, span.average) : "No logs", 18, true);
            label(box, span.logged + " of " + span.days + (span.days == 1 ? " day logged" : " days logged"), 14, false)
                .setTextColor(MUTED);
            if (span.logged * 2 < days) sparse = true;
        }
        if (!complete || sparse) label(results, complete ? "Too few logged days to compare" : "Waiting for the full date range", 14, true);
        if (unreadable > 0) label(results, "Days that couldn’t be read: " + unreadable, 14, false);
        label(results, "Averages use logged days only, excluding the milestone day. A difference doesn’t tell us what caused it.", 13, false)
            .setTextColor(MUTED);
    }

    private void searchJournal() {
        if (!dirty || save()) new SearchPanel().show();
    }

    private final class SearchPanel {
        final Dialog dialog = new Dialog(JournalActivity.this, android.R.style.Theme_Material_Light_NoActionBar);
        final LinearLayout sheet = column(), content = column(), results = column();
        final ScrollView scroll = new ScrollView(JournalActivity.this);
        EditText query;
        TextView statusLine;
        java.util.concurrent.FutureTask<Void> pending;
        int generation;
        Spinner type;
        Button dateToggle, fromButton, toButton, clearDates, clearFilters;
        TextView rangeSummary;
        final DateTimeFormatter dateFormat = DateTimeFormatter.ofPattern("d MMM uuuu");
        LinearLayout dates;
        LocalDate from, to;
        boolean submitted;
        int chosen;

        void filters() {
            LinearLayout row = row(content);
            row.setPadding(0, dp(7), 0, 0);
            String[] names = new String[Period.values().length + 1];
            names[0] = "All entries";
            for (Period p : Period.values()) names[p.ordinal() + 1] = p.label;
            type = picker(row, "Entry type", names);
            boolean stacked = getResources().getConfiguration().fontScale >= 1.4f;
            if (stacked) row.setOrientation(LinearLayout.VERTICAL);
            type.setMinimumHeight(dp(48));
            type.setLayoutParams(stacked ? new LinearLayout.LayoutParams(-1, -2)
                : new LinearLayout.LayoutParams(0, -2, 1));
            type.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                public void onNothingSelected(AdapterView<?> parent) {}
                public void onItemSelected(AdapterView<?> parent, View v, int index, long id) {
                    if (chosen == index) return;
                    chosen = index;
                    showFilters();
                    if (submitted) submit();
                }
            });
            dateToggle = actionButton("Dates");
            row.addView(dateToggle, new LinearLayout.LayoutParams(stacked ? -1 : -2, -2));
            rangeSummary = label(content, "", 15, true);
            rangeSummary.setTextColor(GREEN);
            clearFilters = button(content, "Clear filters", this::clearFilters);
            dates = column();
            content.addView(dates);
            dates.setVisibility(View.GONE);
            dateToggle.setOnClickListener(v -> {
                boolean expand = dates.getVisibility() != View.VISIBLE;
                dates.setVisibility(expand ? View.VISIBLE : View.GONE);
                showFilters();
            });
            LinearLayout presets = row(dates);
            if (stacked) presets.setOrientation(LinearLayout.VERTICAL);
            button(presets, "Last 7 days", () -> recentDays(7));
            button(presets, "Last 30 days", () -> recentDays(30));
            LinearLayout range = row(dates);
            if (stacked) range.setOrientation(LinearLayout.VERTICAL);
            fromButton = button(range, "From", () -> chooseDate(true));
            toButton = button(range, "To", () -> chooseDate(false));
            fromButton.setContentDescription("From date");
            toButton.setContentDescription("To date");
            clearDates = button(dates, "Clear dates", () -> { from = null; to = null; refreshRange(); });
            showFilters();
            label(dates, "Includes reviews that overlap these dates.", 13, false).setTextColor(MUTED);
        }

        // The dates are inclusive. Keep the range visible even after the
        // date controls are closed, so a narrow search is easy to spot.
        void showFilters() {
            boolean open = dates.getVisibility() == View.VISIBLE;
            boolean limited = from != null || to != null;
            dateToggle.setText(open ? "Hide dates" : "Dates");
            clearDates.setVisibility(limited ? View.VISIBLE : View.GONE);
            clearFilters.setVisibility((limited || chosen != 0) && !open ? View.VISIBLE : View.GONE);
            rangeSummary.setVisibility(limited && !open ? View.VISIBLE : View.GONE);
            if (!limited) {
                rangeSummary.setText("");
            } else if (from == null) {
                rangeSummary.setText("Through " + to.format(dateFormat));
            } else if (to == null) {
                rangeSummary.setText("From " + from.format(dateFormat));
            } else if (from.equals(to)) {
                rangeSummary.setText("On " + from.format(dateFormat));
            } else {
                rangeSummary.setText(from.format(dateFormat) + " to " + to.format(dateFormat));
            }
        }

        void recentDays(int count) {
            to = LocalDate.now();
            from = to.minusDays(count - 1L);
            dates.setVisibility(View.GONE);
            refreshRange();
        }

        void clearFilters() {
            // Keep the words and rerun only a search the user already submitted.
            chosen = 0;
            type.setSelection(0);
            from = null;
            to = null;
            refreshRange();
        }

        void chooseDate(boolean start) {
            LocalDate initial = start ? from : to;
            if (initial == null) initial = start ? to : from;
            if (initial == null) initial = date;
            DatePickerDialog picker = new DatePickerDialog(JournalActivity.this, (view, year, month, day) -> {
                if (locked || !dialog.isShowing()) return;
                LocalDate selected = LocalDate.of(year, month + 1, day);
                if (start) from = selected; else to = selected;
                refreshRange();
            }, initial.getYear(), initial.getMonthValue() - 1, initial.getDayOfMonth());
            picker.setButton(DialogInterface.BUTTON_POSITIVE, "Set date", picker);
            showDialog(picker);
        }

        void refreshRange() {
            fromButton.setText(from == null ? "From" : "From\n" + from.format(dateFormat));
            toButton.setText(to == null ? "To" : "To\n" + to.format(dateFormat));
            fromButton.setContentDescription(from == null ? "From date" : "From date, " + from.format(dateFormat));
            toButton.setContentDescription(to == null ? "To date" : "To date, " + to.format(dateFormat));
            showFilters();
            if (submitted) submit();
        }



        void show() {
            navigationDialog = dialog;
            sheet.setBackgroundColor(0xfff6f9f4);
            sheet.setOnApplyWindowInsetsListener((v, insets) -> {
                if (Build.VERSION.SDK_INT >= 30) {
                    android.graphics.Insets p = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                    v.setPadding(p.left, p.top, p.right, p.bottom);
                } else v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
                return insets;
            });
            LinearLayout top = row(sheet);
            top.setPadding(dp(18), dp(6), dp(14), dp(6));
            TextView title = label(top, "Search journal", 23, true);
            title.setTypeface(Typeface.SERIF, Typeface.BOLD);
            title.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
            Button close = actionButton("Close");
            close.setOnClickListener(v -> dialog.dismiss());
            top.addView(close);
            scroll.addView(content);
            content.setPadding(dp(16), dp(6), dp(16), dp(22));
            sheet.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
            LinearLayout line = row(content);
            query = input(line, "Word or phrase", true);
            query.setContentDescription("Search journal");
            query.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            query.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
                | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
            query.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
            query.setSaveEnabled(false);
            query.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
            query.setMinimumHeight(dp(50));
            Button find = actionButton("Find");
            accent(find);
            find.setOnClickListener(v -> submit());
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
            params.leftMargin = dp(8);
            line.addView(find, params);
            filters();
            statusLine = label(content, "", 14, false);
            statusLine.setPadding(dp(2), dp(14), dp(2), dp(7));
            statusLine.setTextColor(MUTED);
            statusLine.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            content.addView(results);
            reset();
            query.addTextChangedListener(new TextWatcher() {
                public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                public void afterTextChanged(Editable s) { submitted = false; reset(); }
                public void onTextChanged(CharSequence s, int start, int before, int count) {}
            });
            query.setOnEditorActionListener((v, action, event) -> {
                if (action != EditorInfo.IME_ACTION_SEARCH && action != EditorInfo.IME_NULL) return false;
                submit(); return true;
            });
            dialog.setContentView(sheet);
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            showDialog(dialog);
            dialog.setOnDismissListener(ignored -> {
                dialogs.remove(dialog);
                if (navigationDialog == dialog) navigationDialog = null;
                reset();
            });
        }

        void reset() {
            generation++;
            if (pending != null) pending.cancel(true);
            pending = null;
            results.removeAllViews();
            statusLine.setText("Search your writing, goals, food and social logs on this phone.");
        }

        void submit() {
            reset();
            String phrase = query.getText().toString().trim();
            submitted = !phrase.isEmpty();
            LocalDate first = from, last = to;
            if (first != null && last != null && first.isAfter(last)) {
                statusLine.setText("From must be on or before To."); return;
            }
            int index = type.getSelectedItemPosition();
            Period filter = index <= 0 ? null : Period.values()[index - 1];
            if (phrase.isEmpty()) { statusLine.setText("Enter a word or phrase."); return; }
            getSystemService(android.view.inputmethod.InputMethodManager.class)
                .hideSoftInputFromWindow(query.getWindowToken(), 0);
            statusLine.setText("Searching on this phone…");
            int run = generation;
            JournalData source = data;
            pending = new java.util.concurrent.FutureTask<>(() -> {
                try {
                    JournalSearch search = new JournalSearch(phrase);
                    search.scan(source, filter, first, last);
                    if (!Thread.currentThread().isInterrupted()) runOnUiThread(() -> {
                        if (active(run)) display(search, 0, false);
                    });
                } catch (RuntimeException failure) {
                    runOnUiThread(() -> {
                        if (active(run)) statusLine.setText("Search couldn’t finish. Please try again.");
                    });
                }
                return null;
            });
            INSIGHT_WORK.execute(pending);
        }

        boolean active(int run) { return run == generation && !locked && dialog.isShowing() && !isDestroyed(); }

        static final int PAGE_SIZE = 20;

        void display(JournalSearch search, int start, boolean turningPage) {
            results.removeAllViews();
            int count = search.hits.size(), end = Math.min(start + PAGE_SIZE, count);
            statusLine.setText(count == 0 ? "No matching entries" : count == 1 ? "1 entry" : count + " entries");
            if (search.unreadable > 0) {
                String warning = search.unreadable == 1 ? "1 entry couldn’t be read." : search.unreadable + " entries couldn’t be read.";
                label(results, warning, 14, true).setTextColor(0xff873522);
            }
            TextView heading = null;
            if (count > PAGE_SIZE) {
                heading = label(results, "Results " + (start + 1) + "–" + end + " of " + count, 16, true);
                heading.setFocusableInTouchMode(true);
                if (Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
                pageButtons(search, start, end, false);
            }
            for (int i = start; i < end; i++) result(search, search.hits.get(i));
            if (heading != null) pageButtons(search, start, end, true);
            if (turningPage && heading != null) focusPage(heading);
            else scroll.scrollTo(0, 0);
        }

        // Reuse the same matches at both ends of the list. No second scan is needed.
        void pageButtons(JournalSearch search, int start, int end, boolean bottom) {
            LinearLayout pages = row(results);
            if (getResources().getConfiguration().fontScale >= 1.4f) pages.setOrientation(LinearLayout.VERTICAL);
            Button previous = button(pages, "Previous", () -> display(search, start - PAGE_SIZE, true));
            Button next = button(pages, "Next", () -> display(search, end, true));
            String position = bottom ? ", end of page" : ", start of page";
            previous.setContentDescription("Previous results" + position);
            next.setContentDescription("Next results" + position);
            previous.setEnabled(start > 0);
            next.setEnabled(end < search.hits.size());
        }

        // After layout, return keyboard and screen reader users to the new range.
        void focusPage(TextView heading) {
            int run = generation;
            heading.post(() -> {
                if (!active(run) || heading.getParent() != results) return;
                heading.requestFocus();
                scroll.scrollTo(0, results.getTop() + heading.getTop());
                android.view.accessibility.AccessibilityManager manager =
                    getSystemService(android.view.accessibility.AccessibilityManager.class);
                if (manager != null && manager.isTouchExplorationEnabled()) {
                    heading.performAccessibilityAction(
                        android.view.accessibility.AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
                }
            });
        }

        void result(JournalSearch search, JournalSearch.Hit hit) {
            LinearLayout card = column();
            card.setBackground(new android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x2419634f),
                focusSurface(0xffffffff, 0xffcadbcf, 15), null));
            card.setPadding(dp(14), dp(10), dp(14), dp(12));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
            params.bottomMargin = dp(8);
            results.addView(card, params);
            TextView heading = label(card, hit.heading(), 14, true);
            heading.setTextColor(calendarColour(hit.period));
            TextView passage = label(card, "", 15, false);
            passage.setPadding(0, dp(4), 0, 0);
            SpannableString text = new SpannableString(hit.excerpt);
            java.util.regex.Matcher matches = search.phrase.matcher(hit.excerpt);
            while (matches.find()) text.setSpan(new android.text.style.BackgroundColorSpan(0xffffe296),
                matches.start(), matches.end(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            passage.setText(text);
            card.setFocusable(true);
            card.setOnClickListener(v -> {
                dialog.dismiss();
                open(hit.period, hit.date, hit);
            });
            heading.setOnClickListener(v -> card.performClick());
            heading.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            card.setContentDescription(hit.heading() + ". " + hit.excerpt);
        }
    }

    private void positionMatch(JournalSearch.Hit hit) {
        ScrollView viewport = screen;
        View target = hit.field.isEmpty() ? null : fields.findViewWithTag("writing/" + hit.field);
        if (target == null) return;
        target.post(() -> {
            if (screen != viewport || !target.isAttachedToWindow() || locked || !target.isShown()) return;
            EditText editor = (EditText)target;
            if (editor.getLayout() == null) return;
            int line = editor.getLayout().getLineForOffset(Math.min(hit.offset, editor.length()));
            android.graphics.Rect rect = new android.graphics.Rect();
            viewport.offsetDescendantRectToMyCoords(editor, rect);
            int top = rect.top + editor.getLayout().getLineTop(line);
            viewport.scrollTo(0, Math.max(0, top - viewport.getPaddingTop() - dp(74)));
        });
    }

    private void menu() {
        Dialog drawer = new Dialog(this);
        navigationDialog = drawer;
        drawer.requestWindowFeature(Window.FEATURE_NO_TITLE);
        ScrollView scroll = new ScrollView(this);
        LinearLayout panel = column();
        panel.setBackgroundColor(PAPER);
        panel.setPadding(dp(16), dp(16), dp(16), dp(24));
        scroll.addView(panel);
        label(panel, "Journal", 22, true);
        drawerAction(panel, drawer, "Lock Journal", this::lockJournal);
        drawerAction(panel, drawer, "Calendar", this::calendar);
        drawerAction(panel, drawer, "Search", this::searchJournal);
        drawerAction(panel, drawer, "Milestones", this::milestones);
        drawerAction(panel, drawer, "Prepare for appointment", this::appointment);
        drawerAction(panel, drawer, "Report drafts", this::savedReports);
        if (PatientPdf.remainingMillis() > 0)
            drawerAction(panel, drawer, "PDF access", this::pdfAccess);
        if (!localJournalOnly()) {
            PracticeTrials.menu(getPackageName(), (title, activity) ->
                drawerAction(panel, drawer, title, () -> {
                    if (resumed && !locked && (!dirty || save()))
                        startActivity(new Intent(this, activity));
                }));
        }
        if (!localJournalOnly()) {
            drawerAction(panel, drawer, "Ask My Journal", () -> askJournal(null, null));
            drawerAction(panel, drawer, "AI summaries", this::aiSummaries);
        }
        for (Period target : Period.values()) {
            Button item = button(panel, target.label, () -> { drawer.dismiss(); open(target, date); });
            item.setSelected(target == period);
            if (target == period) item.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        }
        label(panel, "Settings", 20, true).setPadding(0, dp(16), 0, dp(4));
        drawerAction(panel, drawer, "App tour", () -> {
            if (period != Period.DAY) open(Period.DAY, date);
            if (period == Period.DAY) tour(0);
        });
        drawerAction(panel, drawer, "Accessibility", this::accessibilitySettings);
        drawerAction(panel, drawer, "Privacy and data", this::privacyGuide);
        drawerAction(panel, drawer, "Help and troubleshooting", this::journalHelp);
        drawerAction(panel, drawer, "Measurements", this::measurementSettings);
        drawerAction(panel, drawer, "Trackers and targets", this::trackerMenu);
        drawerAction(panel, drawer, "Add a custom habit", this::addHabit);
        drawerAction(panel, drawer, "Journal reminders", this::reminderSettings);
        drawerAction(panel, drawer, "App lock", this::lockSettings);
        drawerAction(panel, drawer, "Backup & recovery", () -> {
            if (dirty && !save()) return;
            startActivityForResult(new Intent(this, BackupActivity.class), 23);
        });
        drawer.setContentView(scroll);
        Window window = drawer.getWindow();
        window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(PAPER));
        window.setGravity(Gravity.START | Gravity.TOP);
        window.setLayout(Math.min(dp(320), page.getWidth() * 4 / 5), -1);
        drawer.setCanceledOnTouchOutside(true);
        showDialog(drawer);
    }

    private void drawerAction(LinearLayout panel, Dialog drawer, String label, Runnable action) {
        button(panel, label, () -> { drawer.dismiss(); action.run(); });
    }

    // The Personal and connected previews share the release package name.
    // Check the installed permission so Personal never offers online actions.
    private boolean localJournalOnly() {
        return offlinePilot() || ((getPackageName().equals("au.equinoxsolstice.enchiridion")
            || getPackageName().equals("au.equinoxsolstice.enchiridion.personal.journalqa")
            || getPackageName().equals("au.equinoxsolstice.enchiridion.migration.password")
            || getPackageName().equals("au.equinoxsolstice.enchiridion.migration.key")
            || getPackageName().equals("au.equinoxsolstice.enchiridion.migration.drive"))
            && checkSelfPermission(android.Manifest.permission.INTERNET)
                != android.content.pm.PackageManager.PERMISSION_GRANTED);
    }

    private boolean offlinePilot() {
        String pkg = getPackageName();
        return pkg.equals("au.equinoxsolstice.enchiridion.offlinepilot")
            || pkg.equals("au.equinoxsolstice.enchiridion.offlinepilot.journalqa");
    }

    private SharedPreferences aiSettings() { return getSharedPreferences("ai-summaries", MODE_PRIVATE); }

    private JSONArray savedAiSummaries() {
        try { return new JSONArray(aiSettings().getString("summaries", "[]")); }
        catch (JSONException error) { throw new IllegalArgumentException("Could not read saved summaries", error); }
    }

    private void accent(Button button) {
        button.setTextColor(0xffffffff);
        button.setBackground(new android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x44ffffff),
            surface(GREEN, GREEN, 1, 16), null));
    }

    private static final java.util.concurrent.Executor INSIGHT_WORK = java.util.concurrent.Executors.newSingleThreadExecutor();

    private void offlineInsights() {
        LocalDate last = period.shift(date, 1).minusDays(1);
        LocalDate end = last.isAfter(LocalDate.now()) ? LocalDate.now() : last;
        Dialog dialog = new Dialog(this, android.R.style.Theme_Material_Light_NoActionBar);
        LinearLayout sheet = column();
        prepareReadingSheet(sheet);
        LinearLayout top = row(sheet);
        top.setPadding(dp(18), dp(6), dp(14), dp(6));
        TextView title = label(top, "Insights", 25, true);
        title.setTypeface(Typeface.SERIF, Typeface.BOLD);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        Button close = actionButton("Close");
        close.setOnClickListener(v -> dialog.dismiss());
        top.addView(close);
        LinearLayout content = column();
        ScrollView scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        scroll.setPadding(dp(16), dp(4), dp(16), dp(12));
        scroll.addView(content);
        sheet.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout footer = row(sheet);
        footer.setPadding(dp(16), dp(6), dp(14), dp(6));
        footer.setBackgroundColor(0xffe6efe6);
        TextView local = label(footer, "On this phone\nNo data shared", 13, false);
        local.setTextColor(GREEN);
        local.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        Button ai = button(footer, "AI summaries", () -> { dialog.dismiss(); aiSummaries(null, true); });
        if (localJournalOnly()) ai.setVisibility(View.GONE);
        ai.setTextSize(14);
        ai.setPadding(dp(4), dp(5), dp(4), dp(5));
        dialog.setContentView(sheet);
        label(content, "Reading daily entries on this phone…", 15, false);
        showDialog(dialog);
        JournalData journal = data;
        INSIGHT_WORK.execute(() -> {
            try {
                List<String> keys = trackers(false);
                if (keys.remove("Mood")) keys.add(0, "Mood");
                OfflineInsights overview = new OfflineInsights(journal, end, keys);
                runOnUiThread(() -> {
                    if (!isDestroyed() && !isFinishing() && dialogs.contains(dialog))
                        showInsights(content, overview);
                });
            } catch (IllegalArgumentException | ClassCastException | java.time.DateTimeException error) {
                runOnUiThread(() -> {
                    content.removeAllViews();
                    label(content, (error instanceof UnreadableEntry ? error.getMessage() : "Couldn’t read your journal.")
                        + " Insights are unavailable to avoid showing an incomplete picture.", 15, true);
                });
            }
        });
    }

    private void showInsights(LinearLayout content, OfflineInsights overview) {
        content.removeAllViews();
        DateTimeFormatter fullDate = DateTimeFormatter.ofPattern("d MMM uuuu");
        if (overview.days.isEmpty()) {
            label(content, "No daily entries through " + overview.end.format(fullDate), 19, true);
            label(content, "Try logging a meal or your mood in Quick log. You can also start with a few lines of writing.", 16, false);
            return;
        }
        List<String> keys = new ArrayList<>(overview.series.keySet());
        String[] names = keys.stream().map(k -> k.equals("Food") ? "Meals & snacks" : trackerName(k)).toArray(String[]::new);
        int[] window = {0};
        LinearLayout periods = row(content);
        periods.setBackground(surface(0xffe0ede3, 0xffe0ede3, 0, 16));
        LinearLayout tools = row(content);
        tools.setVisibility(keys.isEmpty() ? View.GONE : View.VISIBLE);
        Spinner metric = picker(tools, "Insight tracker", names);
        metric.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        metric.setMinimumHeight(dp(54));
        Button previous = actionButton("Compare");
        previous.setTextSize(14);
        previous.setVisibility(View.GONE);
        tools.addView(previous);
        LinearLayout report = column();
        content.addView(report);
        Runnable render = () -> {
            report.removeAllViews();
            LocalDate start = window[0] == 0 ? overview.days.first() : overview.end.minusDays(window[0] - 1);
            previous.setVisibility(window[0] == 0 ? View.GONE : View.VISIBLE);
            int count = overview.days.tailSet(start, true).size();
            button(report, "Discoveries", () -> discoveries(overview, start));
            if (window[0] == 0) {
                int index = Math.max(0, metric.getSelectedItemPosition());
                String selectedKey = keys.isEmpty() ? "" : keys.get(index);
                String selectedName = keys.isEmpty() ? "Journal" : names[index];
                button(report, "Year by year", () -> yearHistory(overview, selectedKey, selectedName));
            }
            LinearLayout header = column();
            header.setBackground(surface(0xffdeede2, 0xffc6ded0, 1, 18));
            header.setPadding(dp(14), dp(12), dp(14), dp(12));
            report.addView(header);
            label(header, start.format(fullDate) + " – " + overview.end.format(fullDate), 14, true).setTextColor(GREEN);
            if (keys.isEmpty()) {
                label(header, count + (count == 1 ? " daily entry" : " daily entries"), 20, true);
                label(header, "Your writing counts here. Log a tracker in Quick log to see a chart.", 15, false);
                return;
            }
            String key = keys.get(Math.max(0, metric.getSelectedItemPosition()));
            NavigableMap<LocalDate, Double> series = overview.series.get(key);
            NavigableMap<LocalDate, Double> values = series.subMap(start, true, overview.end, true);
            OfflineInsights.Span range = new OfflineInsights.Span(start, overview.end, values);
            if (!values.isEmpty()) {
                String mean = insightValue(key, range.average);
                label(header, key.equals("Socialising") ? "Yes on " + mean + " of check-ins" : "Daily average  ·  " + mean, 19, true)
                    .setPadding(0, dp(5), 0, dp(4));
            }
            label(header, InsightBars.coverage(range), 15, false);
            label(header, count + (count == 1 ? " daily entry" : " daily entries"), 14, false).setTextColor(MUTED);
            if (values.isEmpty()) {
                label(report, "No logs for this tracker in this period. Choose All for earlier records.", 15, false)
                    .setPadding(0, dp(12), 0, dp(10));
            } else {
                insightGraph(report, key, range, values, fullDate);
            }
            if (window[0] != 0) {
                previous.setContentDescription("Compare previous " + window[0] + " days");
                previous.setOnClickListener(v -> comparePeriods(key, range, series, fullDate));
            }
            for (ComparisonType type : ComparisonType.values()) {
                if (data.settings.getBoolean("enabled/" + type.durationKey, true)
                    && data.settings.getBoolean("enabled/" + type.ratingKey, true)) {
                    String title = type == ComparisonType.EXERCISE ? "Compare exercise & mood" : "Compare sleep & energy";
                    button(report, title, () -> showComparison(overview, start, type));
                }
            }
        };
        for (int days : new int[]{7, 30, 0}) {
            Button tab = button(periods, days == 0 ? "All" : days + " days", () -> {});
            tab.setPadding(dp(2), dp(5), dp(2), dp(5));
            tab.setTextSize(14);
            tab.setContentDescription(days == 0 ? "Full history" : "Last " + days + " days only");
            tab.setSelected(days == 0);
            int[][] states = {{android.R.attr.state_selected}, {}};
            tab.setTextColor(new ColorStateList(states, new int[]{0xffffffff, GREEN}));
            GradientDrawable fill = surface(0, 0, 0, 13);
            fill.setColor(new ColorStateList(states, new int[]{GREEN, 0x00000000}));
            tab.setBackground(new android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x2519634f), fill, null));
            tab.setOnClickListener(v -> {
                if (window[0] == days) return;
                window[0] = days;
                for (int i = 0; i < periods.getChildCount(); i++) periods.getChildAt(i).setSelected(periods.getChildAt(i) == tab);
                render.run();
            });
        }
        metric.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) { render.run(); }
            public void onNothingSelected(AdapterView<?> parent) {}
        });
        render.run();
    }

    private void yearHistory(OfflineInsights overview, String key, String name) {
        LinearLayout body = form();
        AlertDialog sheet = discoverySheet("Year by year", body, "Back");
        label(body, "Comparing logged days…", 15, false);
        INSIGHT_WORK.execute(() -> {
            YearHistory history = new YearHistory(key,overview.days,overview.end,overview.series,
                overview.events,overview.writingDays);
            runOnUiThread(() -> {
                if (!dialogs.contains(sheet) || isFinishing() || isDestroyed()) return;
                body.removeAllViews();
                label(body,name,21,true).setTextColor(GREEN);
                label(body,"Logged days only. Zeroes count. Gaps are unknown. Choose a year for months, milestones and writing.",14,false);
                if (history.years.get(0).span.end.getYear() < overview.end.getYear())
                    label(body,"Last recorded day · "+overview.days.last().format(EVENT_DATE),14,true);
                if (history.years.size() > 1) {
                    for (Discovery.Kind kind : Discovery.Kind.values()) {
                        String result = history.recurrence(kind);
                        if (!result.isEmpty()) label(body,result,15,true).setPadding(0,dp(8),0,0);
                    }
                    label(body,"Counts refer to recorded years. Each year compares its own higher and lower groups. These patterns cannot show cause.",13,false).setTextColor(MUTED);
                }
                int previous = overview.end.getYear()+1;
                for (int i=0;i<history.years.size();i++) {
                    YearHistory.Year year = history.years.get(i);
                    int y = year.span.start.getYear();
                    if (previous > y+1) label(body,(y+1 == previous-1 ? ""+(y+1) : (y+1)+"–"+(previous-1))+" · No journal entries",14,false);
                    previous = y;
                    int index = i;
                    LinearLayout card = column();
                    card.setPadding(dp(14),dp(10),dp(14),dp(10));
                    card.setBackground(surface(0xffe3f0e8,0xffc6ded0,1,17));
                    LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(-1,-2);
                    layout.topMargin = dp(12);
                    body.addView(card,layout);
                    label(card,yearFigures(history,year,name),16,true).setTextColor(GREEN);
                    label(card,year.events.size()+" milestone days · "+year.writing.size()+" days with free writing",14,false);
                    for (Discovery d : year.comparisons.values()) {
                        if (!DiscoveryGuide.hasFinding(d)) continue;
                        label(card,d.headline()+" · "+d.pairs.size()+" pairs"+(d.exception ? " · Exceptions" : ""),14,false);
                    }
                    button(card,"Explore "+y,() -> exploreYear(history,index,name,overview));
                }
            });
        });
    }

    private String yearFigures(YearHistory history, YearHistory.Year year, String name) {
        String dates = InsightBars.dates(year.span,EVENT_DATE);
        if (history.key.isEmpty()) return dates+" · No tracker selected";
        return dates+"\n"+name+" · "+(year.span.logged == 0 ? "No readings" :
            "Average "+insightValue(history.key,year.span.average))+"\n"+year.coverage();
    }

    private void exploreYear(YearHistory history, int index, String name, OfflineInsights overview) {
        YearHistory.Year year = history.years.get(index);
        String key = history.key;
        LinearLayout body = form();
        label(body,yearFigures(history,year,name),17,true).setTextColor(GREEN);
        for (Discovery d : year.comparisons.values()) {
            if (d.pairs.isEmpty()) continue;
            button(body,d.kind.title+" · "+d.pairs.size()+(d.pairs.size()==1 ? " pair" : " pairs"),() -> discoveryEvidence(d));
            label(body,d.headline(),14,false);
            if (!d.coverageNote().isEmpty()) label(body, d.coverageNote(), 14, false);
            if (d.reversesOverTime()) label(body, DiscoveryGuide.summary(d), 14, true);
            if (d.exception) label(body,"Exception or tie\n"+pairText(d,d.lowExample)+"\n"+pairText(d,d.highExample),14,false);
        }
        if (year.span.logged > 0) {
            LinearLayout months = disclosure(body,"Monthly chart","Hide monthly chart");
            label(months,"Tap a month for dates and coverage. A dash means no logs.",14,false);
            NavigableMap<LocalDate,Double> values = history.values.subMap(year.span.start,true,year.span.end,true);
            double max = key.equals("Socialising") ? 1 : Math.max(scale(key),Collections.max(values.values()));
            months.addView(new InsightBars(this,year.months(values),max,n -> insightValue(key,n),
                bar -> inspectBar(key,bar,values,EVENT_DATE)));
        }
        if (!year.events.isEmpty()) {
            LinearLayout events = disclosure(body,"Milestone weeks","Hide milestone weeks");
            label(events,"A full week on either side is needed. Comparisons may cross a year boundary. Milestone text stays private.",14,false);
            for (LocalDate date : year.events) {
                if (date.minusDays(7).isBefore(overview.days.first()) || date.plusDays(7).isAfter(overview.end))
                    label(events,date.format(EVENT_DATE)+" · Incomplete window",14,false);
                else button(events,"★  "+date.format(EVENT_DATE),() -> discoveryEvent(overview,date));
            }
        }
        Set<LocalDate> selected = new TreeSet<>();
        if (!year.writing.isEmpty()) {
            LinearLayout writing = disclosure(body,"Choose free writing","Hide writing dates");
            label(writing, localJournalOnly()
                ? "Select dates to read your writing on this phone."
                : "Select dates to read here. Only checked dates can be added to a question.", 14, false);
            for (LocalDate date : year.writing) {
                CheckBox choice = checkbox(writing,date.format(EVENT_DATE),false);
                choice.setMinHeight(dp(48));
                choice.setOnCheckedChangeListener((v,on) -> { if(on) selected.add(date); else selected.remove(date); });
            }
            button(writing,"Read selected writing",() -> {
                if (selected.isEmpty()) { message("Choose at least one date."); return; }
                LinearLayout entries = form();
                try {
                    for (LocalDate date : selected) {
                        label(entries,date.format(EVENT_DATE),16,true);
                        label(entries,data.read(Period.DAY,date).optString("body",""),15,false);
                    }
                    discoverySheet("Selected writing",entries,"Back");
                } catch (RuntimeException error) { message("Couldn’t read selected dates."); }
            });
        }
        if (!localJournalOnly() && (year.span.logged > 0 || !year.writing.isEmpty()))
            button(body,"Ask about this year",() -> yearQuestion(history,index,name,new TreeSet<>(selected)));
        discoverySheet("Explore "+year.span.start.getYear(),body,"Back");
    }

    private void yearQuestion(YearHistory history, int index, String name, Set<LocalDate> selected) {
        YearHistory.Year year = history.years.get(index);
        YearHistory.Year prior = index+1 < history.years.size() ? history.years.get(index+1) : null;
        LinearLayout body = form();
        String figures = yearFigures(history,year,name);
        label(body,figures,16,true);
        label(body,"Only the figures above are included by default. No milestone text, goals or other trackers.",14,false);
        if (!selected.isEmpty()) label(body,"Available writing · "+selected.toString(),14,false);
        CheckBox earlier = prior == null || prior.span.logged == 0 ? null :
            checkbox(body,"Add "+prior.span.start.getYear()+" figures",false);
        CheckBox writing = selected.isEmpty() ? null : checkbox(body,"Include selected free writing ("+selected.size()+")",false);
        EditText question = input(body,"Your question",false);
        question.setSaveEnabled(false);
        question.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        question.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        Button preview = button(body,"Preview question",() -> {});
        AlertDialog editor = discoverySheet("Ask about this year",body,"Close");
        preview.setOnClickListener(v -> {
            String text = question.getText().toString().trim();
            if (text.isEmpty()) { question.setError("Enter a question first"); return; }
            boolean add = earlier != null && earlier.isChecked();
            Set<LocalDate> dates = writing != null && writing.isChecked() ? selected : Collections.emptySet();
            if (year.span.logged == 0 && dates.isEmpty()) { message("Select writing to ask about this year."); return; }
            String other = add ? yearFigures(history,prior,name) : "";
            JournalData source = data;
            preview.setEnabled(false);
            if (earlier != null) earlier.setEnabled(false);
            if (writing != null) writing.setEnabled(false);
            question.setEnabled(false);
            INSIGHT_WORK.execute(() -> {
                try {
                    AiSummarySource.Preview result = AiSummarySource.yearQuestion(source,year,figures,add ? prior : null,other,dates,text);
                    runOnUiThread(() -> questionPreview(editor,result));
                } catch (RuntimeException failure) {
                    runOnUiThread(() -> {
                        if (editor.isShowing() && resumed && !locked) message(failure.getClass()==IllegalArgumentException.class ?
                            failure.getMessage() : "Couldn’t read these dates. Nothing was sent.");
                    });
                } finally {
                    runOnUiThread(() -> {
                        if (earlier != null) earlier.setEnabled(true);
                        if (writing != null) writing.setEnabled(true);
                        question.setEnabled(true);
                        preview.setEnabled(true);
                    });
                }
            });
        });
    }

    private void insightGraph(LinearLayout report, String key, OfflineInsights.Span range,
                              NavigableMap<LocalDate, Double> values, DateTimeFormatter fullDate) {
        Map.Entry<LocalDate, Double> low = Collections.min(values.entrySet(), Map.Entry.comparingByValue());
        Map.Entry<LocalDate, Double> high = Collections.max(values.entrySet(), Map.Entry.comparingByValue());
        String observation;
        if (range.logged == 1) observation = "Only " + low.getKey().format(fullDate) + " has a log. Too early to compare days.";
        else if (low.getValue().equals(high.getValue())) observation = "Every logged day had the same value.";
        else observation = "Daily values ranged from " + insightValue(key, low.getValue()) + " on " + low.getKey().format(fullDate)
            + " to " + insightValue(key, high.getValue()) + " on " + high.getKey().format(fullDate) + ".";
        boolean grouped = range.days > 7;
        label(report, grouped ? "Averages by period" : "Daily values", 17, true).setPadding(0, dp(14), 0, 0);
        label(report, "Tap for details.  —  No log", 14, false).setTextColor(MUTED);
        double max = key.equals("Socialising") ? 1 : Math.max(scale(key), high.getValue());
        report.addView(new InsightBars(this, range.bars(values), max,
            n -> insightValue(key, n), bar -> inspectBar(key, bar, values, fullDate)));
        label(report, observation, 15, false).setPadding(0, dp(10), 0, dp(14));
    }

    private void inspectBar(String key, OfflineInsights.Span bar, NavigableMap<LocalDate, Double> values,
                            DateTimeFormatter stamp) {
        LinearLayout details = form();
        dateLabel(details, bar, stamp);
        label(details, InsightBars.coverage(bar), 16, false);
        long missed = bar.days - bar.logged;
        if (missed > 0) label(details, missed + (missed == 1 ? " day without a log" : " days without a log"), 14, false);
        if (bar.logged == 0) {
            label(details, "No readings in this period.", 16, true).setPadding(0, dp(12), 0, 0);
            label(details, "Missing days are unknown, not zero.", 15, false);
        } else {
            if (bar.days > 1) label(details, "Average of logged days  ·  " + insightValue(key, bar.average), 16, true)
                .setPadding(0, dp(12), 0, 0);
            String method = key.equals("Mood") || key.equals("Energy") ? "Multiple ratings on one day are averaged."
                : key.equals("Socialising") ? "A yes counts as 100%, a no as 0%."
                : key.equals("Food") ? "Meals and snacks are counted together." : "Multiple readings on one day are added together.";
            label(details, method + " Missing days are excluded.", 14, false).setPadding(0, dp(6), 0, dp(10));
            LinearLayout records = column();
            details.addView(records);
            Iterator<Map.Entry<LocalDate, Double>> days = values.subMap(bar.start, true, bar.end, true)
                .descendingMap().entrySet().iterator();
            Button more = button(details, "Show earlier dates", () -> {});
            Runnable pageRows = () -> {
                for (int n = 0; n < 7 && days.hasNext(); n++) {
                    Map.Entry<LocalDate, Double> item = days.next();
                    label(records, item.getKey().format(stamp) + "  ·  " + insightValue(key, item.getValue()), 15, false)
                        .setPadding(0, dp(5), 0, dp(5));
                }
                more.setVisibility(days.hasNext() ? View.VISIBLE : View.GONE);
            };
            more.setOnClickListener(v -> pageRows.run());
            pageRows.run();
        }
        insightDetail(key, details);
    }

    private void comparePeriods(String key, OfflineInsights.Span now, NavigableMap<LocalDate, Double> series,
                                DateTimeFormatter stamp) {
        OfflineInsights.Span before = new OfflineInsights.Span(now.start.minusDays(now.days),
            now.start.minusDays(1), series);
        LinearLayout content = form();
        boolean sparse = before.logged * 2 < before.days || now.logged * 2 < now.days;
        String heading = sparse ? "Too few logged days to compare" : "Average on logged days";
        label(content, heading, 18, true).setPadding(0, 0, 0, dp(10));
        double max = Math.max(scale(key), Math.max(before.logged > 0 ? before.average : 0,
            now.logged > 0 ? now.average : 0));
        if (key.equals("Socialising")) max = 1;
        for (OfflineInsights.Span period : new OfflineInsights.Span[]{now, before}) {
            LinearLayout group = column();
            group.setPadding(dp(12), dp(10), dp(12), dp(10));
            group.setBackground(surface(period == now ? 0xffdeede2 : 0xffedf1eb, 0xffd6e4db, 1, 14));
            LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(-1, -2);
            layout.bottomMargin = dp(8);
            content.addView(group, layout);
            label(group, period == now ? "Selected period" : "Previous period", 14, true).setTextColor(GREEN);
            dateLabel(group, period, stamp);
            label(group, InsightBars.coverage(period), 14, false).setTextColor(MUTED);
            if (period.logged == 0) label(group, "No logs", 16, true);
            else if (sparse) label(group, insightValue(key, period.average), 17, true);
            else chartRow(group, "", 0, insightValue(key, period.average), period.average / Math.max(max, 1e-9));
        }
        label(content, sparse ? "These are averages of recorded days only. To compare, log at least half the days in each period."
            : "Each logged day counts once. Missing days are left out, so differences may reflect when you logged.", 14, false);
        insightDetail(key, content);
    }

    private void dateLabel(LinearLayout parent, OfflineInsights.Span span, DateTimeFormatter stamp) {
        String full = InsightBars.dates(span, stamp);
        String dates = span.days > 1 && span.start.getYear() == span.end.getYear()
            ? span.start.format(SHORT_DATE) + " – " + span.end.format(stamp) : full;
        TextView date = label(parent, dates, 14, true);
        date.setTextColor(GREEN);
        date.setContentDescription(full);
    }

    private void insightDetail(String key, LinearLayout content) {
        ScrollView list = new ScrollView(this);
        list.addView(content);
        String title = key.equals("Food") ? "Meals & snacks" : trackerName(key);
        AlertDialog detail = new AlertDialog.Builder(this).setTitle(title).setView(list)
            .setNegativeButton("Back to chart", null).create();
        showDialog(detail);
        detail.getButton(AlertDialog.BUTTON_NEGATIVE).setAllCaps(false);
    }

    private AlertDialog discoverySheet(String title, LinearLayout content, String back) {
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);
        return showDialog(new AlertDialog.Builder(this).setTitle(title).setView(scroll)
            .setNegativeButton(back, null).create());
    }

    private void discoveries(OfflineInsights overview, LocalDate start) {
        LinearLayout list = form();
        TextView dates = label(list, start.format(EVENT_DATE) + " – " + overview.end.format(EVENT_DATE), 14, true);
        dates.setTextColor(GREEN);
        TextView state = label(list, "Checking recorded days on this phone…", 15, false);
        state.setPadding(0, dp(6), 0, dp(8));
        AlertDialog panel = discoverySheet("Discoveries", list, "Back");
        List<Discovery.Kind> kinds = new ArrayList<>();
        for (Discovery.Kind kind : Discovery.Kind.values()) {
            if (data.settings.getBoolean("enabled/" + kind.input, true)
                && data.settings.getBoolean("enabled/" + kind.outcome, true)) kinds.add(kind);
        }
        INSIGHT_WORK.execute(() -> {
            List<Discovery> checks = new ArrayList<>();
            for (Discovery.Kind kind : kinds) {
                checks.add(new Discovery(kind, start, overview.end,
                    overview.series.getOrDefault(kind.input, Collections.emptyNavigableMap()),
                    overview.series.getOrDefault(kind.outcome, Collections.emptyNavigableMap())));
            }
            runOnUiThread(() -> {
                if (!dialogs.contains(panel) || isDestroyed() || isFinishing()) return;
                boolean found = checks.stream().anyMatch(DiscoveryGuide::hasFinding);
                state.setText(found ? "Possible patterns · Tap to inspect" : "No clear pattern yet");
                for (Discovery check : checks) {
                    if (!DiscoveryGuide.hasFinding(check)) continue;
                    Button result = button(list, check.headline(), () -> discoveryEvidence(check));
                    result.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
                    label(list, pairCount(check) + "\n" + DiscoveryGuide.summary(check), 14, false).setTextColor(MUTED);
                }
                if (checks.isEmpty()) label(list, "Enable a pair of trackers in Trackers and targets to look for patterns.", 15, false);
                if (!found && !checks.isEmpty()) label(list, "Only matched logs count. Tap a comparison to inspect its dates.", 15, false);
                for (Discovery check : checks) {
                    if (DiscoveryGuide.hasFinding(check)) continue;
                    button(list, check.kind.title, () -> discoveryEvidence(check));
                    label(list, pairCount(check) + "\n" + DiscoveryGuide.summary(check), 14, false).setTextColor(MUTED);
                }
                NavigableSet<LocalDate> datesWithEvents = overview.events.tailSet(start, true);
                if (!datesWithEvents.isEmpty()) {
                    LinearLayout datesList = disclosure(list, "Around milestones", "Hide milestones");
                    label(datesList, "Compare the week on either side. Only complete windows in this selection are shown.", 14, false);
                    for (LocalDate event : datesWithEvents.descendingSet()) {
                        if (event.minusDays(7).isBefore(start) || event.plusDays(7).isAfter(overview.end)) continue;
                        button(datesList, "★  " + event.format(EVENT_DATE), () -> discoveryEvent(overview, event));
                    }
                    if (datesList.getChildCount() == 1) label(datesList, "No milestone has a full week on both sides here.", 14, true);
                }
                label(list, "These are comparisons of your logs, not evidence of cause. Nothing is sent automatically.", 13, false)
                    .setPadding(0, dp(12), 0, dp(10));
            });
        });
    }

    private void discoveryEvent(OfflineInsights overview, LocalDate day) {
        LinearLayout content = form();
        label(content, "Daily averages · milestone day excluded", 15, true).setTextColor(GREEN);
        label(content, day.minusDays(7).format(EVENT_DATE) + " – " + day.minusDays(1).format(EVENT_DATE)
            + " versus " + day.plusDays(1).format(EVENT_DATE) + " – " + day.plusDays(7).format(EVENT_DATE), 14, false);
        int count = 0;
        for (String key : overview.series.keySet()) {
            NavigableMap<LocalDate, Double> series = overview.series.get(key);
            if (series == null) continue;
            OfflineInsights.Span before = new OfflineInsights.Span(day.minusDays(7), day.minusDays(1), series);
            OfflineInsights.Span after = new OfflineInsights.Span(day.plusDays(1), day.plusDays(7), series);
            if (before.logged + after.logged == 0) continue;
            count++;
            label(content, key.equals("Food") ? "Meals & snacks" : trackerName(key), 16, true).setPadding(0, dp(12), 0, dp(4));
            for (OfflineInsights.Span span : new OfflineInsights.Span[]{before, after}) {
                label(content, (span == before ? "Before" : "After") + " · " + span.logged + "/7 days · "
                    + (span.logged == 0 ? "No logs" : insightValue(key, span.average)), 14, false);
            }
            if (before.logged < 4 || after.logged < 4) label(content, "Too few logged days to compare", 13, true);
        }
        if (count == 0) label(content, "No tracker logs in either week.", 15, false);
        label(content, "Missing days are excluded. Changes may have other explanations. This view stays on your phone.", 14, false);
        discoverySheet("★  " + day.format(EVENT_DATE), content, "Back");
    }

    private String pairCount(Discovery check) {
        return check.pairs.size() + " of " + check.possible + (check.possible == 1 ? " possible pair" : " possible pairs");
    }

    private String pairText(Discovery check, Discovery.Pair pair) {
        String first = check.kind == Discovery.Kind.CONTACT ? (pair.amount == 1 ? "Contact: yes" : "Contact: no")
            : insightValue(check.kind.input, pair.amount);
        return pair.day.format(EVENT_DATE) + " · " + first + (check.kind.lag == 1 ? "\n→ " + pair.day.plusDays(1).format(EVENT_DATE) : "")
            + " · " + insightValue(check.kind.outcome, pair.rating);
    }

    private void discoveryEvidence(Discovery check) {
        LinearLayout content = form();
        label(content, check.start.format(EVENT_DATE) + " – " + check.end.format(EVENT_DATE), 14, true).setTextColor(GREEN);
        label(content, check.headline(), 18, true);
        label(content, pairCount(check), 15, false).setTextColor(MUTED);
        if (!check.coverageNote().isEmpty()) label(content, check.coverageNote(), 14, false);
        if (check.reversesOverTime()) {
            label(content, DiscoveryGuide.summary(check), 15, true);
            label(content, DiscoveryGuide.halfEvidence(check, true), 15, false);
            label(content, DiscoveryGuide.halfEvidence(check, false), 15, false);
        }
        AlertDialog detail = discoverySheet(check.kind.title, content, "Back");
        if (check.enough) {
            LinearLayout chart = column();
            chart.setBackground(surface(0xffe3f0e8, 0xffc6ded0, 1, 15));
            chart.setPadding(dp(12), dp(8), dp(12), dp(8));
            content.addView(chart);
            label(chart, (check.reversesOverTime() ? "Overall median " : "Median ") + check.kind.outcome.toLowerCase(Locale.ROOT), 15, true);
            for (boolean upper : new boolean[]{false, true}) {
                List<Discovery.Pair> group = upper ? check.high : check.low;
                double value = upper ? check.highMedian : check.lowMedian;
                String title = check.groupName(upper);
                if (check.kind != Discovery.Kind.CONTACT) {
                    double min = group.get(0).amount, max = group.get(group.size()-1).amount;
                    title += " · " + format(min) + (min == max ? "" : "–" + format(max)) + (check.kind == Discovery.Kind.SLEEP ? " h" : " min");
                }
                label(chart, title + " · " + group.size() + " days", 14, true);
                chartRow(chart, "", 0, insightValue(check.kind.outcome, value), value / scale(check.kind.outcome));
            }
            if (check.exception) {
                label(content, "An exception", 16, true).setPadding(0, dp(8), 0, 0);
                label(content, pairText(check, check.lowExample), 14, false);
                label(content, pairText(check, check.highExample), 14, false).setPadding(0, dp(5), 0, dp(4));
            }
        } else {
            label(content, DiscoveryGuide.summary(check), 15, false);
        }
        label(content, "Each match counts once. Gaps are unknown. A pattern doesn’t explain its cause.", 14, false);
        if (!check.pairs.isEmpty()) {
            LinearLayout records = disclosure(content, "Show matching dates", "Hide matching dates");
            discoveryRows(records, check, check.pairs.size());
        }
        LinearLayout method = disclosure(content, "How this works", "Hide explanation");
        label(method, (check.kind == Discovery.Kind.CONTACT ? "Only explicit yes and no logs are compared. "
            : "Daily totals are split as evenly as possible without separating ties. Group medians must differ by at least "
                + format(check.kind.inputGap) + (check.kind == Discovery.Kind.SLEEP ? " hours. " : " minutes. "))
            + "The daily rating is the average of that day’s logs. Its group median (middle value) must differ by at least "
            + format(check.kind.ratingGap) + " points. These are rough guides, not a statistical test.", 14, false);
        if (!localJournalOnly() && check.direction != 0) button(content, "Preview AI interpretation", () -> discoveryPreview(detail, check));
        if (!localJournalOnly() && check.direction != 0) button(content, "Ask about this discovery", () -> askJournal(check, null));
    }

    private void discoveryRows(LinearLayout rows, Discovery check, int end) {
        int first = Math.max(0, end - 7);
        for (int i = end - 1; i >= first; i--)
            label(rows, pairText(check, check.pairs.get(i)), 14, false).setPadding(0, dp(6), 0, dp(6));
        if (first > 0) {
            Button more = button(rows, "Earlier matches", () -> {});
            more.setOnClickListener(v -> { rows.removeView(more); discoveryRows(rows, check, first); });
        }
    }

    private void askJournal(Discovery finding, JSONObject previous) {
        if (localJournalOnly()) return;
        if (locked || (dirty && !save())) return;
        LinearLayout content = form();
        boolean follow = previous != null;
        if (finding != null) label(content, finding.headline(), 16, true).setTextColor(GREEN);
        if (follow) label(content, previous.optString("question"), 15, true).setTextColor(GREEN);
        EditText question = input(content, "Your question", false);
        question.setMinLines(2);
        question.setMaxLines(5);
        question.setSaveEnabled(false);
        question.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        question.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        LinearLayout ideas = disclosure(content, "Suggested questions", "Hide suggestions");
        String[] suggestions = finding != null || follow
            ? new String[]{"What might I be overlooking?", "What would help me check this pattern?", "What should I ask at my appointment?"}
            : new String[]{"How has my sleep changed?", "When was my energy highest?", "What should I ask at my appointment?"};
        for (String idea : suggestions) button(ideas, idea, () -> {
            question.setText(idea); question.setSelection(idea.length());
        });
        CheckBox prior = follow ? checkbox(content, "Include previous question and reply", true) : null;
        LinearLayout scope = column();
        content.addView(scope);
        Spinner range = picker(scope, "Question period", new String[]{"Last 7 days", "Last 30 days", "All daily entries"});
        range.setSelection(1);
        // An all-history selection must survive a separate confirmation. Back and
        // Cancel both restore the last limited range before a preview can run.
        int[] limitedRange = {1};
        range.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onNothingSelected(AdapterView<?> parent) {}
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (position < 2) { limitedRange[0] = position; return; }
                if (!resumed || locked || !range.isShown()) { range.setSelection(limitedRange[0]); return; }
                AlertDialog confirm = new AlertDialog.Builder(JournalActivity.this)
                    .setTitle("Include all daily entries?")
                    .setMessage("This expands the selected categories to every recorded day through today. You can still review the exact text before sending.")
                    .setNegativeButton("Keep shorter period", (d,w) -> range.setSelection(limitedRange[0]))
                    .setPositiveButton("Use all days", null).create();
                confirm.setOnCancelListener(d -> range.setSelection(limitedRange[0]));
                showDialog(confirm);
            }
        });
        CheckBox trackers = checkbox(scope, "Include trackers", !follow);
        CheckBox writing = checkbox(scope, "Include daily writing", false);
        for (CheckBox choice : new CheckBox[]{trackers,writing,prior}) if (choice != null) choice.setMinHeight(dp(48));
        if (finding != null) scope.setVisibility(View.GONE);
        TextView privacy = label(content, "", 14, false);
        privacy.setTextColor(MUTED);
        Runnable explain = () -> {
            range.setEnabled(trackers.isChecked() || writing.isChecked());
            privacy.setText(finding != null ? "Just this comparison and your question. No dates or individual entries."
                : writing.isChecked() ? "Includes free writing, prompts and daily goals. Check for personal details before sending."
                : trackers.isChecked() ? "Enabled tracker totals through today, including custom tracker names. No journal writing."
                : "No new entries selected.");
        };
        explain.run();
        trackers.setOnCheckedChangeListener((v, selected) -> explain.run());
        writing.setOnCheckedChangeListener((v, selected) -> explain.run());
        Button preview = button(content, "Preview question", () -> {});
        accent(preview);
        AlertDialog editor = discoverySheet(follow ? "Ask a follow-up" : "Ask My Journal", content, "Close");
        if (!follow && finding == null) {
            button(content, "Try a fictional example", () -> questionPreview(editor,
                new AiSummarySource.Preview(JournalQuestion.example(), true)));
        }
        preview.setOnClickListener(v -> {
            String text = question.getText().toString().trim();
            if (text.isEmpty()) { question.setError("Enter a question first"); return; }
            boolean withLogs = trackers.isChecked(), withWriting = writing.isChecked();
            int days = new int[]{7,30,0}[range.getSelectedItemPosition()];
            String context = prior != null && prior.isChecked() ? previous.optString("question") + "\n" + previous.optString("text") : "";
            if (finding == null && !withLogs && !withWriting && context.isEmpty()) {
                message("Choose what to include first."); return;
            }
            android.view.inputmethod.InputMethodManager keyboard = getSystemService(android.view.inputmethod.InputMethodManager.class);
            keyboard.hideSoftInputFromWindow(question.getWindowToken(), 0);
            preview.setEnabled(false);
            JournalData source = data;
            INSIGHT_WORK.execute(() -> {
                try {
                    AiSummarySource.Preview selection = finding == null
                        ? AiSummarySource.question(source, LocalDate.now(), days, withLogs, withWriting, text, context)
                        : AiSummarySource.question(finding, text);
                    runOnUiThread(() -> {
                        preview.setEnabled(true);
                        if (editor.isShowing() && resumed && !locked) questionPreview(editor, selection);
                    });
                } catch (RuntimeException failure) {
                    String warning = failure.getClass() == IllegalArgumentException.class ? failure.getMessage()
                        : "Couldn’t read this selection. Nothing was sent.";
                    runOnUiThread(() -> {
                        preview.setEnabled(true);
                        if (editor.isShowing() && resumed && !locked) message(warning);
                    });
                }
            });
        });
    }

    private void questionPreview(AlertDialog editor, AiSummarySource.Preview preview) {
        if (!resumed || locked || !editor.isShowing()) return;
        LinearLayout content = form();
        boolean demo = preview.fictional;
        label(content, demo ? "Fictional example · no journal entries" : preview.question.text, 17, true).setTextColor(GREEN);
        if (demo) label(content, "Exercise and next-day energy in six fictional pairs. Your own question and records are not used.", 15, false);
        else {
            label(content, preview.question.scope, 14, true);
            if (!preview.question.context.isEmpty()) label(content, "Includes the previous question and answer.", 14, true);
        }
        label(content, "One request to OpenAI using your ChatGPT plan. Check the text before sending. Saved in AI summaries on this phone.", 14, false);
        LinearLayout text = disclosure(content, "Preview exact text", "Hide exact text");
        TextView exact = label(text, preview.prompt, 14, false);
        exact.setTag("ai-prompt-preview");
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(demo ? "Test ChatGPT" : "Check your question")
            .setView(scroll).setNegativeButton("Close", null).create();
        if (!aiSettings().getBoolean("enabled", false)) {
            label(content, "AI is off. Nothing has been sent.", 15, true);
            label(content, "Use Menu → AI summaries to opt in and connect ChatGPT.", 14, false);
        } else {
            try {
                if (chat == null) chat = new JournalChatGpt(this, aiSettings(), chatFactory);
                chat.foreground(resumed && !locked);
                if (chat.store.activeId().isEmpty()) label(content, "Connect ChatGPT under Menu → AI summaries first.", 15, true);
                else directControls(content, editor, dialog, preview, false, 0);
            } catch (Exception error) { label(content, "ChatGPT is unavailable. Nothing was sent.", 15, true); }
        }
        showDialog(dialog);
        dialog.setOnDismissListener(ignored -> { dialogs.remove(dialog); if (chat != null) chat.cancel(); });
    }

    private void discoveryPreview(AlertDialog detail, Discovery check) {
        if (locked || !resumed || !detail.isShowing()) return;
        AiSummarySource.Preview preview = new AiSummarySource.Preview(check);
        LinearLayout content = form();
        label(content, "Only this comparison", 17, true).setTextColor(GREEN);
        label(content, "Sending shares the text below with OpenAI. No journal writing, dates, individual logs or milestone details are included. A reply is saved in AI summaries.", 14, false);
        TextView exact = label(content, preview.prompt, 14, false);
        exact.setTag("ai-prompt-preview");
        exact.setPadding(0, dp(10), 0, dp(10));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("AI interpretation").setView(scroll)
            .setNegativeButton("Close", null).create();
        if (!aiSettings().getBoolean("enabled", false)) {
            label(content, "AI is off. Nothing has been sent.", 15, true);
            label(content, "To opt in, use Menu → AI summaries, then return to this comparison.", 14, false);
        } else {
            try {
                if (chat == null) chat = new JournalChatGpt(this, aiSettings(), chatFactory);
                chat.foreground(resumed && !locked);
                if (chat.store.activeId().isEmpty()) label(content, "Connect ChatGPT in Menu → AI summaries first.", 15, true);
                else directControls(content, detail, dialog, preview, false, 0);
            } catch (Exception error) { label(content, "ChatGPT is unavailable. Nothing has been sent.", 15, true); }
        }
        showDialog(dialog);
        dialog.setOnDismissListener(ignored -> { dialogs.remove(dialog); if (chat != null) chat.cancel(); });
    }

    private void showComparison(OfflineInsights overview, LocalDate start, ComparisonType type) {
        OfflineInsights.Comparison comparison = new OfflineInsights.Comparison(overview, start, type);
        boolean exercise = type == ComparisonType.EXERCISE;
        String duration = type.durationKey.toLowerCase(Locale.ROOT);
        String rating = type.ratingKey.toLowerCase(Locale.ROOT);
        String scaleText = format(scale(type.ratingKey));
        DateTimeFormatter stamp = DateTimeFormatter.ofPattern("d MMM uuuu");
        LinearLayout content = form();
        label(content, start.format(stamp) + " – " + overview.end.format(stamp), 14, true).setTextColor(GREEN);
        int n = comparison.pairs.size();
        label(content, n + (n == 1 ? " day with both logs" : " days with both logs"), 21, true);
        label(content, comparison.durationOnly + " " + duration + " only  ·  " + comparison.ratingOnly + " " + rating + " only", 14, false)
            .setPadding(0, 0, 0, dp(10));

        LinearLayout summary = column();
        summary.setBackground(surface(0xffe3f0e8, 0xffc6ded0, 1, 18));
        summary.setPadding(dp(14), dp(12), dp(14), dp(12));
        content.addView(summary);
        if (!comparison.enough) {
            label(summary, "Too little to compare yet", 18, true);
            label(summary, n < 6 ? "Log " + duration + " and " + rating + " on the same date. A comparison needs at least six such days."
                : type.durationKey + " durations are too similar or unevenly distributed to form two groups of at least three days each.", 15, false);
        } else {
            String finding = !comparison.separated ? type.durationKey + " durations are too close to compare"
                : comparison.direction == 0 ? "No clear difference in " + rating
                : (comparison.direction > 0 ? "Higher" : "Lower") + " median " + rating
                    + (exercise ? " on days with more exercise" : " on longer sleep days");
            label(summary, finding, 17, true);
            comparisonGroup(summary, type, exercise ? "Less exercise" : "Shorter", comparison.shorter, comparison.shortRating);
            comparisonGroup(summary, type, exercise ? "More exercise" : "Longer", comparison.longer, comparison.longRating);
            label(summary, "Median " + rating + " out of " + scaleText + ". This doesn’t establish a cause.", 14, false);
            if (comparison.hasException()) {
                label(content, comparison.direction == 0 ? "Two days to compare" : "An exception", 17, true)
                    .setPadding(0, dp(14), 0, dp(4));
                label(content, readingText(comparison.shortExample, stamp, type), 14, false);
                label(content, readingText(comparison.longExample, stamp, type), 14, false);
            }
        }
        if (n > 0) {
            LinearLayout matching = disclosure(content, "Show matching dates", "Hide matching dates");
            LinearLayout records = column();
            matching.addView(records);
            Button more = button(matching, "Show earlier dates", () -> {});
            Runnable page = () -> {
                int first = n - 1 - records.getChildCount();
                for (int i = first; i >= 0 && i > first - 7; i--)
                    label(records, readingText(comparison.pairs.get(i), stamp, type), 14, false).setPadding(0, dp(4), 0, dp(4));
                if (records.getChildCount() == n) more.setVisibility(View.GONE);
            };
            more.setOnClickListener(v -> page.run());
            page.run();
        }
        LinearLayout method = disclosure(content, "How this works", "Hide explanation");
        label(method, exercise
            ? "Only matching dates count. Exercise minutes are added up and mood ratings are averaged out of 5. A recorded zero counts. A missing log is unknown."
            : "Only matching dates count. Sleep is total hours logged that day. Energy is the day’s average out of 10.", 14, false)
            .setPadding(0, dp(6), 0, dp(12));
        label(method, "Days are split as evenly as possible by " + (exercise ? "exercise minutes" : "hours slept") + ". Equal durations stay together. The median is the middle value, or the average of the two middle values. "
            + "This view calls out a difference only with at least three days per group and medians at least "
            + format(type.durationGap * (exercise ? 1 : 60)) + " minutes and " + format(type.ratingGap) + " " + rating + " point apart. "
            + "These are rough guides. A few days can change the result.", 14, false);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);
        showDialog(new AlertDialog.Builder(this).setTitle(exercise ? "Exercise & mood" : "Sleep & energy").setView(scroll).setNegativeButton("Close", null).create());
    }

    private LinearLayout disclosure(LinearLayout parent, String show, String hide) {
        LinearLayout details = column();
        details.setVisibility(View.GONE);
        Button toggle = button(parent, show, () -> {});
        toggle.setOnClickListener(v -> {
            boolean open = details.getVisibility() != View.VISIBLE;
            details.setVisibility(open ? View.VISIBLE : View.GONE);
            toggle.setText(open ? hide : show);
        });
        parent.addView(details);
        return details;
    }

    private void comparisonGroup(LinearLayout parent, ComparisonType type, String title, List<OfflineInsights.Reading> group, double rating) {
        double low = group.get(0).duration, high = group.get(group.size()-1).duration;
        label(parent, title + "  ·  " + format(low) + (low == high ? "" : "–" + format(high)) + (type == ComparisonType.EXERCISE ? " min" : " h") + "  ·  "
            + group.size() + " days", 14, true).setPadding(0, dp(10), 0, 0);
        chartRow(parent, "", 0, insightValue(type.ratingKey, rating), rating / scale(type.ratingKey));
    }

    private String readingText(OfflineInsights.Reading reading, DateTimeFormatter stamp, ComparisonType type) {
        return reading.day.format(stamp) + "  ·  " + insightValue(type.durationKey, reading.duration)
            + "  ·  " + insightValue(type.ratingKey, reading.rating);
    }

    private String insightValue(String key, double value) {
        if (key.equals("Socialising")) return format(value * 100) + "%";
        String amount = format(displayValue(key, value));
        return key.equals("Food") ? amount : amount + " " + unit(key);
    }

    private void aiSummaries() {
        if (dirty && !save()) return;
        aiSummaries(null);
    }

    private void aiSummaries(JSONObject newest) {
        aiSummaries(newest, false);
    }

    private void aiSummaries(JSONObject newest, boolean quick) {
        if (localJournalOnly()) return;
        LinearLayout content = form();
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);
        AlertDialog overview = new AlertDialog.Builder(this).setTitle("AI summaries")
            .setView(scroll).setNegativeButton("Close", null).create();
        if (!aiSettings().getBoolean("enabled", false)) {
            label(content, "Look for patterns in your habits and reflections. Choose which entries to include and review the exact text before sending it to ChatGPT.", 16, false);
            button(content, "Enable AI summaries", () -> enableAiSummaries(overview));
        } else {
            try {
                if (chat == null) chat = new JournalChatGpt(this, aiSettings(), chatFactory);
                chat.foreground(resumed && !locked);
                if (!chat.store.activeId().isEmpty()) summaryShortcuts(content, overview);
                accountControls(content, overview);
            } catch (Exception error) {
                label(content, "Couldn’t open the saved connection on this phone. Your journal is still available.", 15, false);
            }
            accent(button(content, "Review entire journal", () -> reviewAiPrompt(overview, true, true, true, true)));
            label(content, "All recorded days, habits, writing, goals and reviews through today. Check the preview before sending.", 14, false);
            label(content, "Custom selection", 17, true).setPadding(0, dp(14), 0, dp(2));
            label(content, "Last 30 days unless you select full history.", 14, false);
            CheckBox habits = checkbox(content, "Include habit logs", true);
            CheckBox writing = checkbox(content, "Include daily writing", false);
            CheckBox fullHistory = checkbox(content, "Use full history", false);
            fullHistory.setOnClickListener(view -> {
                if (!fullHistory.isChecked()) return;
                fullHistory.setChecked(false);
                showDialog(new AlertDialog.Builder(this).setTitle("Use full history?")
                    .setMessage("This includes all saved days through today for the categories you select. With writing selected, it also includes goals and period reviews.")
                    .setNegativeButton("Cancel", null).setPositiveButton("Allow full history", (dialog, which) -> fullHistory.setChecked(true))
                    .create());
            });
            button(content, "Generate insights", () -> reviewAiPrompt(overview, fullHistory.isChecked(), habits.isChecked(), writing.isChecked(), false));
            label(content, "Saved summaries", 18, true).setPadding(0, dp(12), 0, dp(4));
            button(content, "Add ChatGPT reply", () -> addAiReply(overview));
            try {
                JSONArray summaries = savedAiSummaries();
                if (summaries.length() == 0) label(content, "No summaries saved yet.", 15, false);
                for (int index = summaries.length() - 1; index >= 0; index--) {
                    JSONObject summary = summaries.optJSONObject(index);
                    if (summary == null) continue;
                    int position = index;
                    label(content, summaryDetails(summary), 14, false);
                    button(content, "View summary", () -> viewAiSummary(overview, summary, position));
                }
            } catch (IllegalArgumentException error) {
                label(content, "Could not read saved summaries. Withdrawing consent will clear the saved data.", 15, false);
            }
            button(content, "Withdraw AI consent", () -> withdrawAiConsent(overview));
        }
        showDialog(overview);
        if (quick && aiSettings().getBoolean("enabled", false) && chat != null && !chat.store.activeId().isEmpty()) {
            reviewAiPrompt(overview, true, true, true, true, true);
        }
        if (newest != null && aiSettings().getBoolean("enabled", false)) {
            viewAiSummary(overview, newest, savedAiSummaries().length() - 1);
        }
    }

    private void summaryShortcuts(LinearLayout content, AlertDialog overview) {
        label(content, "Recent habits", 19, true);
        label(content, "Includes tracker values and custom habit names. Your writing and goals stay private. Preview first, then choose whether to send.", 15, false);
        for (int days : new int[]{7, 30}) {
            Button preview = button(content, "Preview last " + days + " days", () -> {
                if (!aiSettings().getBoolean("enabled", false) || locked || !resumed || (dirty && !save())) return;
                try {
                    AiSummarySource.Preview recent = AiSummarySource.recentHabits(data, LocalDate.now(), days);
                    showSummaryPreview(overview, recent, true, false, false, false, days);
                } catch (IllegalArgumentException empty) {
                    message("No enabled habit logs in the last " + days + " days. Try another range or select writing below.");
                }
            });
            if (days == 7) accent(preview);
        }
        try {
            JSONArray saved = savedAiSummaries();
            int last = saved.length() - 1;
            JSONObject latest = saved.optJSONObject(last);
            if (latest != null) button(content, "View latest summary", () -> viewAiSummary(overview, latest, last));
        } catch (IllegalArgumentException ignored) { /* Saved summaries explains unreadable data. */ }
    }

    private String summaryDetails(JSONObject summary) {
        String date = summary.optString("date");
        if (summary.has("question")) return "Ask My Journal · " + date + " · " + summary.optString("model")
            + "\n" + summary.optString("scope") + (summary.optBoolean("followUp") ? " · with previous exchange" : "");
        if (summary.optBoolean("fictional")) return "Fictional example · " + date + " · " + summary.optString("model");
        if (summary.has("discovery")) date = "Discovery · " + summary.optString("discovery")
            + " · " + summary.optInt("matches") + " pairs\n" + date;
        if (summary.has("habitDays")) return "Habits · " + summary.optInt("habitDays") + " days · " + date
            + "\n" + summary.optString("start") + " to " + summary.optString("end") + " · " + summary.optString("model");
        if (!summary.has("model")) return date;
        return date + " · " + summary.optString("model") + "\n" + summary.optString("start") + " to " + summary.optString("end");
    }

    private void accountControls(LinearLayout content, AlertDialog overview) throws Exception {
        String selected = chat.store.activeId();
        JSONArray values = chat.store.registrations();
        label(content, selected.isEmpty() ? "ChatGPT is disconnected" : "Connected · " + chat.displayName(chat.store.registration(selected)), 16, true);
        if (!selected.isEmpty()) {
            button(content, "Try a fictional example", () -> questionPreview(overview,
                new AiSummarySource.Preview(JournalQuestion.example(), true)));
            label(content, "Connected. Review six sample pairs and choose Send to ChatGPT to test the connection. Your entries stay on this phone.", 14, false);
        }
        if (values.length() == 0) {
            button(content, "Connect ChatGPT", () -> connectChat(overview, null));
        } else {
            button(content, "Manage ChatGPT accounts", () -> {
                LinearLayout menu = form();
                ScrollView scroll = new ScrollView(this);
                scroll.addView(menu);
                AlertDialog picker = new AlertDialog.Builder(this).setTitle("ChatGPT accounts")
                    .setView(scroll).setNegativeButton("Close", null).create();
                for (int i = 0; i < values.length(); i++) {
                    JSONObject entry = values.optJSONObject(i);
                    if (entry == null) continue;
                    String id = entry.optString("id");
                    boolean connected = chat.store.connected(id);
                    label(menu, chat.displayName(entry) + (selected.equals(id) ? " · Active" : connected ? "" : " · Signed out"), 16, true);
                    if (connected) {
                        if (!selected.equals(id)) button(menu, "Use this account", () -> {
                            try {
                                chat.cancel();
                                chat.store.activate(id);
                                picker.dismiss();
                                reopenAiSummaries(overview);
                            } catch (Exception failure) { message("Couldn’t switch accounts. Try signing in again."); }
                        });
                        button(menu, "Sign out", () -> {
                            try {
                                chat.disconnect(id, this::message);
                                picker.dismiss();
                                reopenAiSummaries(overview);
                            } catch (Exception failure) { message("Couldn’t confirm sign-out. Please try again."); }
                        });
                    }
                    button(menu, connected ? "Sign in again" : "Sign in", () -> {
                        picker.dismiss();
                        connectChat(overview, entry);
                    });
                }
                button(menu, "Add another account", () -> { picker.dismiss(); connectChat(overview, null); });
                showDialog(picker);
            });
        }
    }

    private void connectChat(AlertDialog overview, JSONObject registration) {
        promptChatConnection(registration, () -> {
            overview.dismiss();
            aiSummaries(null, false);
        });
    }

    private void promptChatConnection(JSONObject registration, Runnable connected) {
        if (!aiSettings().getBoolean("enabled", false)) return;
        AlertDialog prompt = new AlertDialog.Builder(this).setTitle("Connect ChatGPT")
            .setMessage("Sign in through your browser and allow plan usage. Enchiridion keeps the connection encrypted on this phone. Signing in sends no journal entries. You’ll choose a model and review the text before sending. Check Settings → Usage in ChatGPT for your limits and any credit purchases.")
            .setNegativeButton("Cancel", null).setPositiveButton("Continue with ChatGPT", null).create();
        showDialog(prompt);
        prompt.setOnCancelListener(ignored -> chat.cancel());
        prompt.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(v -> { chat.cancel(); prompt.dismiss(); });
        prompt.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            v.setEnabled(false);
            prompt.setMessage("Complete sign-in within 5 minutes. Tap Return to Enchiridion in your browser or use Recent apps. If you closed the browser, cancel and start again. No journal data is sent during sign-in.");
            prompt.setTitle("Waiting for browser sign-in");
            chat.connect(registration, () -> {
                prompt.setTitle("Finishing sign-in");
                prompt.setMessage("Checking your ChatGPT connection. Nothing has been sent from your journal.");
            }, ignored -> {
                prompt.dismiss();
                connected.run();
            }, error -> {
                prompt.setTitle("Couldn’t connect ChatGPT");
                prompt.setMessage(error);
                v.setEnabled(true);
            });
        });
    }

    java.util.function.LongSupplier elapsed = SystemClock::elapsedRealtime;

    // Keep Cancel request and Close in the fixed dialog footer. Scrolling the preview,
    // enlarging text or receiving a progress message cannot move Cancel out of reach.
    private void requestPending(AlertDialog dialog, boolean busy) {
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setVisibility(busy ? View.VISIBLE : View.GONE);
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setVisibility(busy ? View.GONE : View.VISIBLE);
    }

    private void directControls(LinearLayout content, AlertDialog overview, AlertDialog dialog, AiSummarySource.Preview preview, boolean quick, int habitDays) {
        String id = chat.store.activeId();
        JSONObject registration;
        try { registration = chat.store.registration(id); }
        catch (ChatGptPlanProtocol.Failure error) {
            label(content, JournalChatGpt.explain(error.code), 15, false);
            return;
        }
        label(content, chat.displayName(registration), 17, true).setPadding(0, dp(16), 0, dp(4));
        TextView notice = label(content, "Choose a model from your ChatGPT account. Loading models sends no journal data.", 15, false);
        notice.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        long deadline = elapsed.getAsLong() + 15 * 60_000L;
        label(content, "Send approves all preview parts for one review. Preview expires in 15 minutes. Cancel stops future requests only.", 14, false);
        TextView retryNote = label(content, "Sending again restarts the review from the first part and may use more of your plan.", 14, false);
        retryNote.setVisibility(View.GONE);
        Button load = button(content, "Load ChatGPT models", () -> {});
        Button reconnect = button(content, "Sign in again", () -> {});
        reconnect.setVisibility(View.GONE);
        Spinner picker = new Spinner(this);
        picker.setContentDescription("ChatGPT model");
        picker.setMinimumHeight(dp(52));
        content.addView(picker, new LinearLayout.LayoutParams(-1, -2));
        Button send = button(content, quick ? "Send entire journal" : "Send to ChatGPT", () -> {});
        dialog.setButton(AlertDialog.BUTTON_NEUTRAL, "Cancel request", (ignored, which) -> {
            chat.cancel();
            if (send.getVisibility() == View.VISIBLE)
                message("Cancelled. Anything already sent cannot be recalled.");
        });
        Button usage = button(content, "Manage usage", this::manageChatGptUsage);
        label(content, "Check your balance with the same account. Opening usage settings sends no journal data.", 14, false);
        TextView support = label(content, "", 14, false);
        support.setVisibility(View.GONE);
        android.graphics.drawable.Drawable defaultSend = send.getBackground();
        Consumer<String> showFailure = code -> {
            requestPending(dialog, false);
            usage.setEnabled(true);
            boolean expired = "sign_in_required".equals(code) || "plan_permission_required".equals(code);
            boolean sending = send.getVisibility() == View.VISIBLE;
            notice.setText(JournalChatGpt.explain(code)
                + (expired ? " Your preview will stay here. You’ll choose when to send." : ""));
            boolean attempted = picker.getTag() != null && !"plan_restricted".equals(code);
            if (attempted && preview.requests.count == 1)
                retryNote.setText("No reply was saved. The request may have used your plan. Only send again if you want to retry.");
            retryNote.setVisibility(attempted ? View.VISIBLE : View.GONE);
            reconnect.setVisibility(expired ? View.VISIBLE : View.GONE);
            String reference = chat.supportReference();
            support.setText("OpenAI request ID for support · " + reference);
            support.setVisibility(reference.isEmpty() ? View.GONE : View.VISIBLE);
            boolean retry = !"preview_expired".equals(code) && !expired && !"plan_restricted".equals(code) && !"unsupported_request".equals(code);
            if (expired) {
                load.setVisibility(View.GONE);
                picker.setVisibility(View.GONE);
                send.setVisibility(View.GONE);
                send.setOnClickListener(null);
            }
            if (!sending && retry) load.setText("Retry loading models");
            if (!retry && !expired) {
                load.setVisibility(View.GONE);
                send.setVisibility(View.GONE);
                picker.setVisibility(View.GONE);
            }
            load.setEnabled(retry);
            send.setEnabled(retry);
            picker.setEnabled(retry);
            if ("usage_unavailable".equals(code)) {
                accent(usage);
                send.setBackground(defaultSend);
                send.setTextColor(GREEN);
            }
        };
        accent(send);
        picker.setVisibility(View.GONE); send.setVisibility(View.GONE);
        Runnable loadModels = () -> {
            if (!dialog.isShowing() || !id.equals(chat.store.activeId()) || !aiSettings().getBoolean("enabled", false)) return;
            reconnect.setVisibility(View.GONE);
            load.setVisibility(View.VISIBLE);
            load.setText("Load ChatGPT models");
            if (!resumed || locked) {
                load.setEnabled(true);
                notice.setText("Load models to continue. This won’t send any journal data.");
                return;
            }
            load.setEnabled(false);
            usage.setEnabled(false);
            requestPending(dialog, true);
            support.setVisibility(View.GONE);
            notice.setText("Loading models… No journal data sent.");
            chat.models(id, choices -> {
                if (!dialog.isShowing()) return;
                load.setVisibility(View.GONE);
                usage.setEnabled(true);
                requestPending(dialog, false);
                picker.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, choices.names));
                String selected = (String) picker.getTag();
                int last = choices.slugs.indexOf(selected == null ? aiSettings().getString("model/" + id, "") : selected);
                picker.setSelection(Math.max(0, last));
                picker.setEnabled(true); send.setEnabled(true);
                picker.setVisibility(View.VISIBLE); send.setVisibility(View.VISIBLE);
                notice.setText((last < 0 && (selected != null || !aiSettings().getString("model/" + id, "").isEmpty()) ? "Your previous model is unavailable. Check the selected model. " : "")
                    + "Uses your ChatGPT plan. Balance unknown. Replies save on this phone.");
                send.setOnClickListener(action -> {
                    int index = picker.getSelectedItemPosition();
                    if (!send.isEnabled() || !resumed || locked || index < 0 || index >= choices.slugs.size() || !aiSettings().getBoolean("enabled", false)) return;
                    if (!dialog.isShowing() || !id.equals(chat.store.activeId()) || elapsed.getAsLong() >= deadline) {
                        showFailure.accept("preview_expired");
                        return;
                    }
                    picker.setTag(choices.slugs.get(index));
                    retryNote.setVisibility(View.GONE);
                    send.setEnabled(false); picker.setEnabled(false); requestPending(dialog, true);
                    usage.setEnabled(false);
                    support.setVisibility(View.GONE);
                    notice.setText("Waiting for ChatGPT…");
                    chat.generate(choices, index, preview, deadline, number -> {
                        if (preview.requests.count > 1) notice.setText("Reviewing journal · Request " + number + " of " + preview.requests.count);
                    }, reply -> {
                        if (!dialog.isShowing() || !aiSettings().getBoolean("enabled", false)) return;
                        if (!id.equals(chat.store.activeId()) || elapsed.getAsLong() >= deadline) {
                            showFailure.accept("preview_expired");
                            return;
                        }
                        requestPending(dialog, false);
                        try {
                            JSONObject entry = new JSONObject();
                            put(entry, "date", LocalDate.now().toString());
                            put(entry, "start", preview.start.toString()); put(entry, "end", preview.end.toString());
                            put(entry, "text", reply); put(entry, "model", choices.slugs.get(index));
                            if (preview.question != null) {
                                put(entry, "question", preview.question.text);
                                put(entry, "scope", preview.question.scope);
                                put(entry, "followUp", !preview.question.context.isEmpty());
                            } else if (preview.discovery != null) {
                                if (preview.fictional) put(entry, "fictional", true);
                                put(entry, "discovery", preview.discovery);
                                put(entry, "matches", preview.dayCount);
                            } else {
                                put(entry, "days", preview.dayCount); put(entry, "reviews", preview.reviewCount);
                            }
                            put(entry, "whole", quick);
                            if (habitDays > 0) put(entry, "habitDays", habitDays);
                            if (!writePreference(() -> aiSettings().edit().putString("model/" + id, choices.slugs.get(index))
                                    .putString("summaries", savedAiSummaries().put(entry).toString()).commit()))
                                throw new IllegalStateException();
                            dialog.dismiss();
                            overview.dismiss();
                            aiSummaries(entry);
                        } catch (RuntimeException error) {
                            notice.setText("Couldn’t confirm saving. Your reply is shown below. Keep this screen open to read it.\n\n" + reply);
                        }
                    }, showFailure);
                });
            }, showFailure);
        };
        load.setOnClickListener(v -> loadModels.run());
        // Renew access in this preview. Only the Send button can submit it.
        reconnect.setOnClickListener(v -> promptChatConnection(registration, loadModels));
        dialog.setOnShowListener(ignored -> {
            requestPending(dialog, false);
            if (quick || habitDays > 0) loadModels.run();
        });
    }

    private void enableAiSummaries(AlertDialog overview) {
        showDialog(new AlertDialog.Builder(this).setTitle("Enable AI summaries?")
            .setMessage("Enchiridion prepares a preview on your phone. Sending shares that text with OpenAI for processing. A completed reply is saved here. You can withdraw consent to delete local summaries and disconnect. This cannot recall information already sent to OpenAI. Manage provider data and usage in ChatGPT Settings.")
            .setNegativeButton("Cancel", null).setPositiveButton("Enable", (dialog, which) -> {
                if (!aiSettings().edit().putBoolean("enabled", true).commit()) {
                    message("Could not save consent. Please try again.");
                    return;
                }
                reopenAiSummaries(overview);
            }).create());
    }

    private void reviewAiPrompt(AlertDialog overview, boolean fullHistory, boolean habits, boolean writing, boolean quick) {
        reviewAiPrompt(overview, fullHistory, habits, writing, quick, false);
    }

    private void reviewAiPrompt(AlertDialog overview, boolean fullHistory, boolean habits, boolean writing, boolean quick, boolean shortcut) {
        if (!aiSettings().getBoolean("enabled", false)) return;
        if (!habits && !writing) { message("Choose habits, daily writing, or both."); return; }
        AiSummarySource.Preview preview;
        try { preview = AiSummarySource.create(data, LocalDate.now(), fullHistory, habits, writing); }
        catch (IllegalArgumentException error) { message(error.getMessage()); return; }
        showSummaryPreview(overview, preview, habits, writing, quick, shortcut, 0);
    }

    private void showSummaryPreview(AlertDialog overview, AiSummarySource.Preview preview,
            boolean habits, boolean writing, boolean quick, boolean shortcut, int habitDays) {
        LinearLayout content = form();
        LinearLayout coverage = column();
        coverage.setBackground(surface(0xffe3f0e8, 0xffc6ded0, 1, 18));
        coverage.setPadding(dp(16), dp(16), dp(16), dp(16));
        content.addView(coverage, new LinearLayout.LayoutParams(-1, -2));
        DateTimeFormatter stamp = DateTimeFormatter.ofPattern("d MMM uuuu");
        label(coverage, preview.start.format(stamp) + " – " + preview.end.format(stamp), 15, true).setTextColor(GREEN);
        label(coverage, preview.dayCount + (preview.dayCount == 1 ? " day" : " days") + "  ·  "
            + preview.reviewCount + (preview.reviewCount == 1 ? " review" : " reviews"), 23, true).setPadding(0, dp(6), 0, dp(6));
        label(coverage, quick ? "Includes habits, private writing, goals and weekly to yearly reviews through today."
            : habits && writing ? "Habits and journal writing" : habits ? "Habit logs only" : "Journal writing and goals", 14, false);
        if (preview.requests.count > 1) label(content, "Long journal · " + preview.requests.count
            + " ChatGPT requests. Each part is reviewed, then the results are combined. All requests use your plan.", 15, true);
        label(content, quick ? "Send shares these records with OpenAI. Check for sensitive details or choose a smaller selection."
            : "Check the preview before sharing with OpenAI.", 14, false).setPadding(0, dp(8), 0, dp(6));
        LinearLayout exact = column();
        if (quick || habitDays > 0) {
            exact.setVisibility(View.GONE);
            Button expand = button(content, "Preview exact text", () -> {});
            expand.setOnClickListener(v -> {
                boolean show = exact.getVisibility() != View.VISIBLE;
                exact.setVisibility(show ? View.VISIBLE : View.GONE);
                expand.setText(show ? "Hide exact text" : "Preview exact text");
            });
        }
        content.addView(exact, new LinearLayout.LayoutParams(-1, -2));
        TextView text = label(exact, preview.requests.parts.get(0), 14, false);
        text.setTag("ai-prompt-preview");
        if (preview.requests.parts.size() > 1) {
            LinearLayout pages = row(exact);
            int[] index = {0};
            Button previous = button(pages, "Previous part", () -> {});
            Button next = button(pages, "Next part", () -> {});
            Runnable update = () -> {
                text.setText(preview.requests.parts.get(index[0]));
                previous.setEnabled(index[0] > 0);
                next.setEnabled(index[0] < preview.requests.parts.size() - 1);
                exact.requestRectangleOnScreen(new android.graphics.Rect(0,0,1,1));
            };
            previous.setOnClickListener(v -> { --index[0]; update.run(); });
            next.setOnClickListener(v -> { ++index[0]; update.run(); });
            update.run();
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(quick ? "Entire journal" : habitDays > 0 ? "Habits · Last " + habitDays + " days" : "Review what you’ll share")
            .setView(scroll).setNegativeButton("Close", null).create();
        if (chat != null && !chat.store.activeId().isEmpty()) {
            directControls(content, overview, dialog, preview, quick, habitDays);
        } else label(content, "Connect ChatGPT in AI summaries to send directly.", 15, false);
        if (quick) {
            if (shortcut) {
                dialog.setOnCancelListener(ignored -> overview.dismiss());
                dialog.setButton(AlertDialog.BUTTON_NEGATIVE, "Close", (d, which) -> overview.dismiss());
            }
            try {
                JSONArray saved = savedAiSummaries();
                int latest = saved.length() - 1;
                JSONObject summary = saved.optJSONObject(latest);
                if (summary != null) button(content, "View latest summary", () -> {
                    dialog.dismiss();
                    viewAiSummary(overview, summary, latest);
                });
            } catch (IllegalArgumentException ignored) { /* Overview explains unreadable archives. */ }
            button(content, "Saved summaries & options", dialog::dismiss);
        }
        else if (preview.requests.count == 1) {
            label(content, "Share manually", 16, true);
            button(content, "Copy prompt", () -> copyAiPrompt(preview.prompt));
            button(content, "Open ChatGPT", this::openChatGpt);
        }
        showDialog(dialog);
        dialog.setOnDismissListener(ignored -> { dialogs.remove(dialog); if (chat != null) chat.cancel(); });
    }

    private void copyAiPrompt(String prompt) {
        if (!aiSettings().getBoolean("enabled", false)) return;
        getSystemService(android.content.ClipboardManager.class).setPrimaryClip(createAiPromptClip(prompt));
        message("Prompt copied. Paste it into ChatGPT when you’re ready.");
    }

    static ClipData createAiPromptClip(String prompt) {
        ClipData clip = ClipData.newPlainText(AI_PROMPT_CLIP, prompt);
        PersistableBundle extras = new PersistableBundle();
        extras.putBoolean("android.content.extra.IS_SENSITIVE", true);
        clip.getDescription().setExtras(extras);
        return clip;
    }

    private void manageChatGptUsage() {
        if (!resumed || locked || !aiSettings().getBoolean("enabled", false)) return;
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://chatgpt.com/settings/usage"))); }
        catch (ActivityNotFoundException error) { message("Open Settings → Usage in ChatGPT."); }
    }

    private void openChatGpt() {
        if (!aiSettings().getBoolean("enabled", false)) return;
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://chatgpt.com/"))); }
        catch (ActivityNotFoundException error) { message("Open chatgpt.com in a browser to continue."); }
    }

    private void addAiReply(AlertDialog overview) {
        LinearLayout content = form();
        label(content, "Paste the response you want to keep in Enchiridion.", 15, false);
        EditText reply = input(content, "ChatGPT reply", false);
        reply.setMinLines(5);
        reply.setMaxLines(9);
        reply.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        AlertDialog editor = new AlertDialog.Builder(this).setTitle("Add ChatGPT reply").setView(content)
            .setNegativeButton("Cancel", null).setPositiveButton("Save", null).create();
        showDialog(editor);
        editor.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            if (!aiSettings().getBoolean("enabled", false)) return;
            String response = reply.getText().toString().trim();
            if (response.isEmpty()) { reply.setError("Paste a ChatGPT reply first"); return; }
            if (response.length() > MAX_AI_REPLY_LENGTH) { reply.setError("Choose a shorter reply to save"); return; }
            try {
                JSONObject entry = new JSONObject();
                put(entry, "date", LocalDate.now().toString());
                put(entry, "text", response);
                if (!writePreference(() -> aiSettings().edit().putString("summaries", savedAiSummaries().put(entry).toString()).commit())) {
                    message("Could not save the summary. Please try again.");
                    return;
                }
            } catch (IllegalArgumentException error) {
                message("Could not read saved summaries.");
                return;
            }
            editor.dismiss();
            reopenAiSummaries(overview);
        });
    }

    private void viewAiSummary(AlertDialog overview, JSONObject summary, int position) {
        LinearLayout content = form();
        label(content, summaryDetails(summary), 14, true);
        if (summary.has("days")) label(content, (summary.optBoolean("whole") ? "Entire journal · " : "")
            + summary.optInt("days") + " days · " + summary.optInt("reviews") + " reviews", 15, true);
        if (summary.has("question")) {
            label(content, summary.optString("question"), 18, true).setTextColor(GREEN);
            for (Map.Entry<String,String> part : JournalQuestion.sections(summary.optString("text")).entrySet()) {
                String heading = part.getKey();
                if (heading.equals("Answer") || heading.equals("Key findings")) {
                    label(content, heading, 15, true).setPadding(0, dp(10), 0, dp(2));
                    label(content, ReplyText.render(part.getValue()), 16, false);
                } else {
                    LinearLayout section = disclosure(content, heading, "Hide " + heading.toLowerCase(Locale.ROOT));
                    label(section, ReplyText.render(part.getValue()), 15, false);
                }
            }
            if (!localJournalOnly()) accent(button(content, "Ask a follow-up", () -> askJournal(null, summary)));
        } else if (localJournalOnly() && !summary.optBoolean("fictional")) {
            label(content, ReplyText.render(summary.optString("text")), 16, false);
        } else if (summary.optBoolean("fictional")) {
            label(content, "Fictional data only. This is not a finding about you.", 15, true);
            label(content, ReplyText.render(summary.optString("text")), 16, false);
        } else {
            Button share = button(content, "Share summary", () -> reviewSummaryCopy(summary, position));
            share.setTextColor(ColorStateList.valueOf(0xffffffff));
            share.setBackground(new android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x44ffffff),
                surface(GREEN, GREEN, 1, 13), null));
            label(content, ReplyText.render(summary.optString("text")), 16, false);
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);
        showDialog(new AlertDialog.Builder(this).setTitle("Saved summary").setView(scroll)
            .setNegativeButton("Close", null).setNeutralButton("Delete summary", (ignored, action) ->
                showDialog(new AlertDialog.Builder(this).setTitle("Delete this summary?")
                    .setNegativeButton("Cancel", null).setPositiveButton("Delete", (dialog, which) -> {
                        if (!localJournalOnly() && !aiSettings().getBoolean("enabled", false)) return;
                        try {
                            if (writePreference(() -> {
                                JSONArray summaries = savedAiSummaries();
                                if (!summary.toString().equals(String.valueOf(summaries.optJSONObject(position)))) return false;
                                summaries.remove(position);
                                return aiSettings().edit().putString("summaries", summaries.toString()).commit();
                            })) reopenAiSummaries(overview);
                            else message("Could not delete the summary. Please try again.");
                        } catch (IllegalArgumentException error) { message("Could not read saved summaries."); }
                    }).create())).create());
    }

    private boolean canShare(JSONObject summary, int position) {
        if (!resumed || locked || !aiSettings().getBoolean("enabled", false)) return false;
        try {
            JSONObject stored = savedAiSummaries().optJSONObject(position);
            return stored != null && summary.toString().equals(stored.toString()) && !summary.optString("text").trim().isEmpty();
        } catch (IllegalArgumentException error) { return false; }
    }

    private static void reportPrivateField(EditText field, int length) {
        field.setSaveEnabled(false);
        field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        field.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        // Reject an overlong paste as a single edit. A partial question or
        // password could otherwise look complete after Android clips the text.
        field.setFilters(new InputFilter[]{(source, start, end, previous, from, to) -> {
            int available = length - (previous.length() - (to - from));
            if (end - start <= available) return null;
            field.post(() -> field.setError("Too long. The edit was left out. Limit " + length + " characters."));
            return previous.subSequence(from, to);
        }});
    }

    private void appointment() {
        if (dirty && !save()) return;
        LinearLayout content = form();
        label(content, "Choose what to include for this visit. Nothing is saved or sent unless you choose to.", 15, false);
        EditText who = input(content, "Practitioner type", true);
        EditText purpose = input(content, "Visit purpose", true);
        EditText concerns = input(content, "My priorities", false);
        EditText questions = input(content, "Questions to ask (optional)", false);
        for (EditText field : new EditText[]{who, purpose, concerns, questions}) reportPrivateField(field, 1500);
        label(content, "Quick ranges end today and reset the visit and comparison.", 14, false);
        LinearLayout presets = row(content);
        if (getResources().getConfiguration().fontScale >= 1.4f) presets.setOrientation(LinearLayout.VERTICAL);
        LocalDate today = LocalDate.now();
        LocalDate[] range = {today.minusDays(29), today};
        LocalDate[] previous = {null};
        CheckBox compare = new CheckBox(this);
        compare.setText("Compare preceding equal period");
        compare.setTextColor(INK);
        compare.setMinHeight(dp(48));
        Button firstDate = button(content, "From: " + range[0], () -> {});
        Button lastDate = button(content, "To: " + range[1], () -> {});
        Button when = button(content, "Add previous visit", () -> {});
        when.setContentDescription("Previous visit");
        Runnable refreshDates = () -> {
            firstDate.setText("From: " + range[0]);
            lastDate.setText("To: " + range[1]);
            when.setText(previous[0] == null ? "Add previous visit" : "Visit: " + previous[0].format(EVENT_DATE));
            when.setContentDescription(previous[0] == null ? "Previous visit" : "Previous visit: " + previous[0].format(EVENT_DATE));
        };
        firstDate.setOnClickListener(v -> reportDate(range[0], today, picked -> {
            range[0] = picked; previous[0] = null; refreshDates.run();
        }));
        lastDate.setOnClickListener(v -> reportDate(range[1], today, picked -> {
            range[1] = picked; previous[0] = null; refreshDates.run();
        }));
        when.setOnClickListener(v -> reportDate(previous[0] == null ? today.minusDays(30) : previous[0], today.minusDays(1), picked -> {
            previous[0] = picked; range[0] = picked.plusDays(1); range[1] = today;
            compare.setChecked(true); refreshDates.run();
        }));
        content.addView(compare);
        for (int days : new int[]{7, 30, 90}) {
            button(presets, days + " days", () -> {
                previous[0] = null;
                range[0] = ReportPreview.firstDay(today, days);
                range[1] = today;
                compare.setChecked(false);
                refreshDates.run();
            });
        }
        label(content, "Optional trackers · no journal text or notes", 15, true);
        label(content, "Select only measurements relevant to your practitioner. Food includes counts, and socialising includes the percentage of logged days with contact. Custom tracker names may be personal.", 14, false);
        Map<String, CheckBox> options = new LinkedHashMap<>();
        Map<String, String> names = new LinkedHashMap<>();
        for (String key : trackers(true)) {
            if ("Food".equals(key)) {
                names.put("Food/Meal", "Meals");
                names.put("Food/Snack", "Snacks");
            } else names.put(key, trackerName(key));
        }
        Button clear = button(content, "Clear selected trackers", () -> {
            for (CheckBox option : options.values()) option.setChecked(false);
        });
        clear.setVisibility(View.GONE);
        for (Map.Entry<String, String> item : names.entrySet()) {
            CheckBox box = new CheckBox(this);
            box.setOnCheckedChangeListener((changed, selected) -> {
                int count = 0;
                for (CheckBox option : options.values()) if (option.isChecked()) count++;
                clear.setVisibility(count == 0 ? View.GONE : View.VISIBLE);
                clear.setText("Clear selected trackers (" + count + ")");
            });
            box.setText(item.getValue());
            box.setTextColor(INK);
            box.setMinHeight(dp(48));
            box.setContentDescription("Include " + item.getValue());
            content.addView(box);
            options.put(item.getKey(), box);
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);
        AlertDialog form = showDialog(new AlertDialog.Builder(this).setTitle("Appointment")
            .setView(scroll).setNegativeButton("Cancel", null).setPositiveButton("Review report", null).create());
        form.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (!resumed || locked) return;
            for (EditText field : new EditText[]{who, purpose, concerns}) {
                if (field.getText().toString().trim().isEmpty()) {
                    field.requestFocus(); field.setError("Please fill in this field."); return;
                }
            }
            if (range[0].isAfter(range[1]) || range[1].isAfter(LocalDate.now())
                || range[1].toEpochDay() - range[0].toEpochDay() >= PractitionerReport.MAX_DAYS) {
                message("Choose a valid date range of 1 to 366 days, ending no later than today."); return;
            }
            StringBuilder report = new StringBuilder("My priorities: ").append(concerns.getText())
                .append("\nFor: ").append(who.getText()).append("\nPurpose: ").append(purpose.getText());
            if (questions.length() > 0) report.append("\nQuestions: ").append(questions.getText());
            if (previous[0] != null) report.append("\nPrevious visit: ").append(previous[0].format(EVENT_DATE));
            Map<String, String> selected = new LinkedHashMap<>();
            for (String key : options.keySet()) if (options.get(key).isChecked()) selected.put(key, names.get(key));
            PractitionerReport.Window current = null, baseline = null;
            if (!selected.isEmpty()) {
                List<String> keys = new ArrayList<>(selected.keySet());
                PractitionerReport.DayReader reader = day -> reportReadings(day, keys);
                current = new PractitionerReport.Window(range[0], range[1], keys, reader);
                if (compare.isChecked()) baseline = PractitionerReport.preceding(current, keys, reader);
                report.append(PractitionerReport.report(current, baseline, selected, this::reportValue));
            } else report.append("\nSelected period: ").append(range[0]).append(" to ").append(range[1])
                .append("\nNo trackers selected.");
            PractitionerReport.Window selectedWindow = current, earlierWindow = baseline;
            Runnable evidence = current == null ? null : () -> {
                String detail = PractitionerReport.evidence(selectedWindow, selected, this::reportValue);
                if (earlierWindow != null) detail += "\nEarlier period\n" + PractitionerReport.evidence(earlierWindow, selected, this::reportValue);
                LinearLayout records = form();
                label(records, "Days logged", 18, true);
                label(records, "This chart and the dated logs stay in this preview. Only the edited text goes into your PDF.", 15, false);
                for (String key : selected.keySet()) {
                    label(records, selected.get(key), 16, true).setPadding(0, dp(10), 0, 0);
                    reportCoverage(records, selectedWindow, key, "Selected");
                    if (earlierWindow != null) reportCoverage(records, earlierWindow, key, "Earlier");
                }
                label(records, detail, 15, false);
                ScrollView view = new ScrollView(this); view.addView(records);
                showDialog(new AlertDialog.Builder(this).setTitle("Dated evidence").setView(view)
                    .setPositiveButton("Close", null).create());
            };
            reportEditor(who.getText().toString().trim(), report.toString(), null, evidence, form::dismiss);
        });
    }

    private void reportCoverage(LinearLayout records, PractitionerReport.Window window,
                                String key, String periodLabel) {
        ReportPreview coverage = new ReportPreview(window, key);
        label(records, periodLabel + " · " + coverage.caption(), 14, false);
        ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(coverage.days);
        bar.setProgress(coverage.logged);
        bar.setProgressTintList(ColorStateList.valueOf(GREEN));
        // The caption already provides the exact values to screen readers.
        bar.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        records.addView(bar, new LinearLayout.LayoutParams(-1, dp(12)));
    }

    private void reportDate(LocalDate initial, LocalDate max, Consumer<LocalDate> chosen) {
        DatePickerDialog picker = new DatePickerDialog(this, (view, y, m, d) -> chosen.accept(LocalDate.of(y, m + 1, d)),
            initial.getYear(), initial.getMonthValue() - 1, initial.getDayOfMonth());
        picker.getDatePicker().setMaxDate(max.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli());
        picker.setButton(DialogInterface.BUTTON_POSITIVE, "Set date", picker);
        showDialog(picker);
    }

    private Map<String, Double> reportReadings(LocalDate day, List<String> keys) {
        JSONObject entry;
        try { entry = data.read(Period.DAY, day); }
        catch (UnreadableEntry e) { return null; }
        Map<String, Double> values = new LinkedHashMap<>();
        for (String key : keys) {
            String kind = key.equals("Food/Meal") ? "Meal" : key.equals("Food/Snack") ? "Snack" : "";
            values.put(key, value(entry, kind.isEmpty() ? key : "Food", kind));
        }
        return values;
    }

    private String reportValue(String key, double amount) {
        return key.equals("Food/Meal") || key.equals("Food/Snack") ? format(amount) : insightValue(key, amount);
    }

    private boolean saveReport(ReportDraft draft, String expected) {
        return writePreference(() -> {
            String before = data.notes.getString(draft.key, null);
            if (!Objects.equals(before, expected)) return false;
            if (data.notes.edit().putString(draft.key, draft.json()).commit()) return true;
            data.notes.edit().putString(draft.key, before).commit();
            return false;
        });
    }

    private void prepareReadingSheet(LinearLayout sheet) {
        sheet.setBackgroundColor(0xfff6f9f4);
        sheet.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets p = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                v.setPadding(p.left, p.top, p.right, p.bottom);
            } else v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets;
        });
    }

    // Keep the phone in the patient's hands. This is a view, not a device lock.
    private void pdfAccess() {
        if (locked || !resumed) return;
        LinearLayout content = form();
        TextView time = label(content, "", 18, true);
        label(content, "This timer applies only to the last protected PDF shared from this phone. It cannot confirm delivery. Stopping access blocks new reads. A transfer already started can finish and a received copy can be kept.", 15, false);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);
        AlertDialog access = showDialog(new AlertDialog.Builder(this).setTitle("PDF access")
            .setView(scroll).setNegativeButton("Close", null)
            .setPositiveButton("Stop access", null).create());
        Button stop = access.getButton(AlertDialog.BUTTON_POSITIVE);
        Runnable countdown = new Runnable() {
            public void run() {
                if (!access.isShowing()) return;
                long seconds = (PatientPdf.remainingMillis() + 999) / 1000;
                stop.setEnabled(seconds > 0);
                if (seconds == 0) {
                    // Announce expiry once instead of reading every tick aloud.
                    time.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
                    time.setText("No PDF is available for new reads.");
                    return;
                }
                time.setText(String.format(java.util.Locale.ROOT, "Time left to open the PDF: %d:%02d", seconds / 60, seconds % 60));
                time.postDelayed(this, 1000);
            }
        };
        // Locking can hide the dialog for longer than a tick. Always read
        // the original deadline on return, without starting a second timer.
        time.getViewTreeObserver().addOnWindowFocusChangeListener(focused -> {
            time.removeCallbacks(countdown);
            if (focused) countdown.run();
        });
        stop.setOnClickListener(view -> {
            time.removeCallbacks(countdown);
            PatientPdf.discard(this);
            countdown.run();
        });
        countdown.run();
    }

    private void offerScreenReview(LinearLayout content, EditText copy, java.util.function.BooleanSupplier allowed) {
        button(content, "Show on this phone", () -> {
            if (locked || !resumed) return;
            if (!allowed.getAsBoolean()) { message("Reopen the original to show it."); return; }
            String edited = copy.getText().toString();
            if (!SummaryShare.valid(edited)) { copy.setError("Enter 1 to 25,000 characters."); return; }

            // A full opaque window hides the editor and journal behind the report.
            Dialog reader = new Dialog(this, android.R.style.Theme_Material_Light_NoActionBar);
            LinearLayout sheet = column();
            prepareReadingSheet(sheet);
            LinearLayout header = form();
            sheet.addView(header);
            button(header, "End review", reader::dismiss);
            label(header, "On this phone only", 16, true);
            ScrollView scroll = new ScrollView(this);
            LinearLayout body = form();
            TextView report = label(body, edited, 18, false);
            report.setSaveEnabled(false);
            report.setLineSpacing(dp(4), 1);
            report.setPadding(0, dp(12), 0, dp(24));
            scroll.addView(body);
            sheet.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
            reader.setContentView(sheet);
            showDialog(reader);
        });
        label(content, "Keep hold of your phone. End review returns to your edits. Nothing is sent.", 14, false);
        button(content, "PDF access", this::pdfAccess);
    }

    // Cancel, Android Back and a tap outside the editor all use cancel().
    // Saving and privacy cleanup use dismiss() directly and never reopen private text.
    private AlertDialog showCopyEditor(ScrollView scroll, EditText copy, EditText draftName) {
        String openingText = copy.getText().toString();
        String openingName = draftName == null ? "" : draftName.getText().toString();
        AlertDialog editor = new AlertDialog(this) {
            private AlertDialog question;

            @Override public void cancel() {
                if (!isShowing() || (question != null && question.isShowing())) return;
                boolean changed = !openingText.contentEquals(copy.getText())
                    || (draftName != null && !openingName.contentEquals(draftName.getText()));
                if (!changed || locked || !resumed) {
                    super.cancel();
                    return;
                }
                // No private title or report text in the confirmation.
                question = JournalActivity.this.showDialog(new AlertDialog.Builder(JournalActivity.this)
                    .setTitle("Discard changes?")
                    .setMessage("Your edits to this copy will be lost. The original will stay unchanged.")
                    .setNegativeButton("Keep editing", null)
                    .setPositiveButton("Discard", (dialog, which) -> dismiss())
                    .create());
            }
        };
        editor.setTitle("Review shared copy");
        editor.setView(scroll);
        editor.setButton(AlertDialog.BUTTON_NEGATIVE, "Cancel", (DialogInterface.OnClickListener) null);
        if (draftName != null) {
            editor.setButton(AlertDialog.BUTTON_NEUTRAL, "Save draft", (DialogInterface.OnClickListener) null);
        }
        editor.setButton(AlertDialog.BUTTON_POSITIVE, "Share PDF", (DialogInterface.OnClickListener) null);
        showDialog(editor);
        editor.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(view -> editor.cancel());
        return editor;
    }

    // Check before asking for a password or replacing the saved copy.
    // The later checks still matter if the draft changes while a dialog is open.
    private boolean canUseDraft(EditText copy, java.util.function.BooleanSupplier currentDraft) {
        if (currentDraft.getAsBoolean()) return true;
        copy.setError("The saved draft changed or was removed. Your edits are still here. Check the draft list before continuing.");
        copy.requestFocus();
        return false;
    }

    private void reportEditor(String title, String initial, ReportDraft original, Runnable evidence, Runnable onChosen) {
        // Reject a stale list selection before offering an old copy for editing or export.
        // saveReport checks these same stored bytes again when the user taps Save.
        String expected = original == null ? null : data.notes.getString(original.key, null);
        if (original != null && !original.matchesStored(expected)) {
            message("This draft changed or is no longer available. Reopen the draft list to check it.");
            return;
        }
        LinearLayout content = form();
        label(content, "Share with your practitioner", 18, true);
        label(content, "Edit this copy first. Save a draft to keep it on this phone. To give your practitioner a copy, choose Share PDF and set a new password.", 15, false);
        if (evidence != null) button(content, "Preview dated evidence", evidence);
        EditText copy = input(content, "Summary to share", false);
        copy.setMinLines(5); copy.setMaxLines(10);
        reportPrivateField(copy, ReportDraft.MAX_TEXT);
        if (initial.length() > ReportDraft.MAX_TEXT) {
            message("Report is too long. Reduce the selected fields."); return;
        }
        copy.setText(initial); copy.setSelection(0);
        TextView length = label(content, ReportPreview.lengthLabel(copy.length()), 14, false);
        copy.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            public void afterTextChanged(Editable text) {
                length.setText(ReportPreview.lengthLabel(text.length()));
            }
        });
        // Another operation may replace the draft while this editor is open.
        // Keep the user's unsaved edits visible, but never export a stale snapshot.
        java.util.function.BooleanSupplier currentDraft = () -> original == null
            || Objects.equals(expected, data.notes.getAll().get(original.key));
        offerScreenReview(content, copy, currentDraft);
        button(content, "Save password-protected PDF", () -> {
            if (!resumed || locked || !canUseDraft(copy, currentDraft)) return;
            String reviewed = copy.getText().toString();
            if (!SummaryShare.valid(reviewed)) { copy.setError("Enter 1 to 25,000 characters."); return; }
            pdfPassword(reviewed, false, currentDraft);
        });
        EditText draftName = input(content, "Private draft name", true);
        reportPrivateField(draftName, 1500);
        draftName.setText(title);
        label(content, "This name helps you find the saved draft. Changing it does not change the report text.", 14, false);
        label(content, "Only the edited report goes into the PDF. A received copy cannot be recalled.", 14, false);
        ScrollView scroll = new ScrollView(this); scroll.addView(content);
        AlertDialog editor = showCopyEditor(scroll, copy, draftName);

        editor.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
            if (!resumed || locked || !canUseDraft(copy, currentDraft)) return;
            String text = copy.getText().toString();
            if (!SummaryShare.valid(text)) { copy.setError("Enter 1 to 25,000 characters."); return; }
            String name = draftName.getText().toString().trim();
            if (name.isEmpty() || name.length() > 1500) {
                draftName.setError("Enter a draft name of 1 to 1,500 characters.");
                draftName.requestFocus();
                return;
            }
            ReportDraft draft = original == null ? ReportDraft.create(name, text) : original.edit(name, text);
            if (!saveReport(draft, expected)) { message("Draft save not confirmed. Keep this copy open and retry."); return; }
            editor.dismiss(); onChosen.run(); message("Report draft saved on this phone.");
        });
        editor.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (!resumed || locked || !canUseDraft(copy, currentDraft)) return;
            String text = copy.getText().toString();
            if (!SummaryShare.valid(text)) { copy.setError("Enter 1 to 25,000 characters."); return; }
            pdfPassword(text, true, currentDraft);
        });
    }

    // PDF export has its own destination and never uses the plain-text share button.
    private static final int SAVE_PDF = 51;
    private java.util.function.BooleanSupplier pendingPdfSource;
    private byte[] pendingPdf;
    private Runnable resetPdfForm;
    private static final java.util.concurrent.ExecutorService PDF_WORK =
        java.util.concurrent.Executors.newSingleThreadExecutor();

    // Bring the problem into view, even when larger text pushes it off screen.
    // The error belongs to the field so editing it clears the old message.
    private void pdfInputError(EditText field, TextView status, String message) {
        status.setText("");
        field.requestFocus();
        field.setError(message);
        field.post(() -> {
            if (!field.isAttachedToWindow() || !field.hasFocus()) return;
            field.requestRectangleOnScreen(new android.graphics.Rect(0, 0, field.getWidth(), field.getHeight()), true);
        });
    }

    private EditText pdfSecret(LinearLayout content, String name) {
        EditText field = input(content, name, true);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD |
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        reportPrivateField(field, 100);
        return field;
    }

    private void pdfPassword(String reviewed, boolean share, java.util.function.BooleanSupplier allowed) {
        LinearLayout content = form();
        label(content, "Only your edited report text goes into the PDF. Anyone who opens it can keep a copy.", 15, false);
        if (share) {
            label(content, "Check who will receive it. Give them the password separately in person.", 15, true);
            LinearLayout details = disclosure(content, "Sharing and access details", "Hide sharing details");
            label(details, "Confirm the practitioner’s name, practice and receiving device together. Ask who can access saved copies. Use Quick Share or an agreed secure app. Never enter the password on the website.", 15, false);
            label(details, "The receiving app has five minutes to start reading. Stop new reads early in PDF access. Copies already received do not expire.", 15, false);
        }
        label(content, "Use 12–100 English letters, numbers, spaces or keyboard symbols. Keep the password separately. Enchiridion cannot recover it.", 15, false);
        EditText first = pdfSecret(content, "PDF password");
        EditText repeat = pdfSecret(content, "Repeat PDF password");
        CheckBox approve = share ? checkbox(content, "I choose to give my practitioner a copy that they can keep.", false) : null;
        TextView status = label(content, "", 14, false);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        AlertDialog dialog = showDialog(new AlertDialog.Builder(this).setTitle("Protect this PDF")
            .setView(scroll).setNegativeButton("Cancel", null).setPositiveButton(share ? "Choose recipient" : "Choose location", null).create());
        // Keep the report editor, but never carry a password or sharing
        // decision through an interruption. A lock may also follow a pause.
        Runnable reset = () -> {
            if (!dialog.isShowing()) return;
            boolean creating = !first.isEnabled();
            boolean approved = approve != null && approve.isChecked();
            if (!creating && !approved && first.length() == 0 && repeat.length() == 0) return;
            first.setText("");
            repeat.setText("");
            if (creating) {
                // A hidden dialog could otherwise reappear disabled after unlock.
                // Detach it before the lock takes its snapshot of open dialogs.
                dialogs.remove(dialog);
                dialog.dismiss();
                return;
            }
            if (approved) approve.setChecked(false);
            status.setText(share ? "Sharing reset. Enter a password and confirm sharing again."
                : "Password cleared. Enter it again to save the PDF.");
        };
        resetPdfForm = reset;
        dialog.setOnDismissListener(ignored -> {
            if (resetPdfForm == reset) resetPdfForm = null;
            dialogs.remove(dialog);
            first.setText("");
            repeat.setText("");
        });
        // Revoking approval during PDF creation cancels this attempt permanently.
        // Even checking it again must require a fresh password and submission.
        if (approve != null) approve.setOnCheckedChangeListener((button, checked) -> {
            if (!checked && !first.isEnabled()) {
                dialog.dismiss();
                message("Sharing cancelled. No recipient was selected.");
            }
        });
        Button submit = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        submit.setOnClickListener(view -> {
            if (locked || !resumed || pendingPdf != null) return;
            if (share && !approve.isChecked()) {
                status.setText("Confirm you want to give your practitioner a copy.");
                scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
                return;
            }
            if (!allowed.getAsBoolean()) { dialog.dismiss(); message("Reopen the original to share it."); return; }
            String password = first.getText().toString();
            String problem = ReportPdf.passwordProblem(password);
            if (problem != null) {
                pdfInputError(first, status, problem);
                return;
            }
            if (!TextUtils.equals(password, repeat.getText())) {
                pdfInputError(repeat, status, repeat.length() == 0
                    ? "Repeat the PDF password." : "Passwords do not match. Check the second entry.");
                return;
            }
            first.setText("");
            repeat.setText("");
            first.setEnabled(false);
            repeat.setEnabled(false);
            submit.setEnabled(false);
            status.setText("Creating and checking your PDF…");
            int token = generation;
            PDF_WORK.execute(() -> {
                try {
                    byte[] encrypted = ReportPdf.create(getApplicationContext(), reviewed, password);
                    runOnUiThread(() -> {
                        if (!dialog.isShowing()) return;
                        dialog.dismiss();
                        if (token != generation || !resumed || locked || isFinishing()) return;
                        if (!allowed.getAsBoolean()) { message("The source changed. Reopen it to continue."); return; }
                        if (!share) { choosePdfFile(encrypted, allowed); return; }
                        if (!approve.isChecked()) return;
                        try {
                            startActivity(PatientPdf.chooser(this, encrypted));
                        } catch (ActivityNotFoundException | SecurityException error) {
                            PatientPdf.discard(this);
                            message("Couldn’t open sharing. Save a protected PDF or try again.");
                        }
                    });
                } catch (Exception | LinkageError failure) {
                    runOnUiThread(() -> {
                        if (!dialog.isShowing()) return;
                        dialog.dismiss();
                        message("Could not protect this PDF. Try a shorter report. No file was saved.");
                    });
                }
            });
        });
    }

    private void choosePdfFile(byte[] encrypted, java.util.function.BooleanSupplier allowed) {
        pendingPdfSource = allowed;
        pendingPdf = encrypted;
        try {
            startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("application/pdf")
                .putExtra(Intent.EXTRA_TITLE, "Report.pdf"), SAVE_PDF);
        } catch (ActivityNotFoundException | SecurityException error) {
            pendingPdf = null;
            pendingPdfSource = null;
            message("Could not open the file picker.");
        }
    }

    // The picker can outlive the activity. Never recreate a lost export from journal data.
    private void finishPdfSave(int result, Intent intent) {
        byte[] encrypted = pendingPdf;
        java.util.function.BooleanSupplier source = pendingPdfSource;
        pendingPdf = null;
        pendingPdfSource = null;
        if (result != RESULT_OK) return;
        if (source == null || !source.getAsBoolean()) {
            message("The report is no longer available. Check for an empty file before retrying.");
            return;
        }
        Uri file = intent == null ? null : intent.getData();
        if (encrypted == null || file == null || !"content".equals(file.getScheme())) {
            message("Export interrupted. Check for an empty file and try again.");
            return;
        }
        PDF_WORK.execute(() -> {
            try {
                ReportPdf.save(getContentResolver(), file, encrypted);
                runOnUiThread(() -> message("Password-protected PDF saved and checked."));
            } catch (Exception failure) {
                runOnUiThread(() -> message("Could not verify the PDF. Check the file before sharing."));
            }
        });
    }

    private void savedReports() {
        savedReports("");
    }

    private void savedReports(String previousSearch) {
        if (dirty && !save()) return;
        LinearLayout content = form();
        label(content, "Drafts are saved copies. Later journal edits do not change them. Private names stay out of shared reports.", 15, false);
        ScrollView scroll = new ScrollView(this); scroll.addView(content);
        AlertDialog list = new AlertDialog.Builder(this).setTitle("Report drafts").setView(scroll).setNegativeButton("Close", null).create();
        List<ReportDraft> drafts = new ArrayList<>();
        for (Map.Entry<String, ?> item : data.notes.getAll().entrySet()) {
            if (!item.getKey().startsWith(ReportDraft.PREFIX)) continue;
            try { drafts.add(ReportDraft.read(item.getKey(), (String)item.getValue())); }
            catch (RuntimeException error) { label(content, "An unreadable draft was left untouched.", 14, false); }
        }
        drafts.sort(DraftListItem.NEWEST_FIRST);
        if (drafts.isEmpty()) {
            label(content, "No saved reports. Choose Prepare for appointment to create one.", 15, false);
        }
        LinearLayout rows = column();
        List<DraftListItem> items = new ArrayList<>();
        EditText filter = drafts.size() > 1 ? addDraftFilter(content, rows, items) : null;
        Set<String> repeated = DraftListItem.repeatedNames(drafts);
        content.addView(rows);
        ZoneId zone = ZoneId.systemDefault();
        for (ReportDraft draft : drafts) {
            DraftListItem item = new DraftListItem(draft, items.size() + 1, zone);
            items.add(item);
            LinearLayout entry = column();
            rows.addView(entry);
            label(entry, item.saved, 15, true).setPadding(0, dp(10), 0, dp(2));
            boolean sameName = item.hasDuplicate(repeated);
            String actionDescription = item.actionDescription(sameName);
            Button open = button(entry, "Open " + item.actionName(sameName), () ->
                reportEditor(draft.title, draft.text, draft, null, list::dismiss));
            open.setContentDescription("Open " + actionDescription);
            String removeLabel = sameName ? "Delete draft " + item.number : "Delete " + draft.title;
            String warning = sameName ? "\n\nAnother draft has this name. Check the number and saved time." : "";
            Button remove = button(entry, removeLabel, () -> showDialog(new AlertDialog.Builder(this)
                .setTitle("Delete report draft?")
                .setMessage((sameName ? item.saved + "\n" + draft.title : item.description) + warning + "\n\nThis removes the local copy only. Previously shared copies cannot be recalled.")
                .setNegativeButton("Cancel", null).setPositiveButton("Delete", (dialog, which) -> {
                    if (!resumed || locked) return;
                    boolean deleted = writePreference(() -> {
                        String before;
                        try {
                            before = data.notes.getString(draft.key, null);
                            if (before == null || !ReportDraft.read(draft.key, before).json().equals(draft.json())) return false;
                        } catch (RuntimeException changed) {
                            // A damaged or replaced draft must never be deleted from a stale list.
                            return false;
                        }
                        if (data.notes.edit().remove(draft.key).commit()) return true;
                        data.notes.edit().putString(draft.key, before).commit(); return false;
                    });
                    if (deleted) {
                        String search = filter == null ? "" : filter.getText().toString();
                        list.dismiss();
                        savedReports(search);
                    }
                    else message("Draft deletion not confirmed.");
                }).create()));
            remove.setContentDescription("Delete " + actionDescription);
        }
        // Apply the query only after every row and action is bound to the new list.
        if (filter != null && !previousSearch.isEmpty()) filter.setText(previousSearch);
        showDialog(list);
    }

    private EditText addDraftFilter(LinearLayout content, LinearLayout rows, List<DraftListItem> items) {
        // Opening the list should not pop up the keyboard or hide the first report.
        content.setFocusableInTouchMode(true);
        content.requestFocus();
        EditText query = input(content, "Find by private name", true);
        reportPrivateField(query, 1500);
        // Filtering is live. Search and Clear should both give the list its space back.
        query.setImeOptions(query.getImeOptions() | EditorInfo.IME_ACTION_SEARCH);
        Runnable finishSearch = () -> {
            getSystemService(android.view.inputmethod.InputMethodManager.class)
                .hideSoftInputFromWindow(query.getWindowToken(), 0);
            content.requestFocus();
        };
        query.setOnEditorActionListener((field, action, event) -> {
            if (action != EditorInfo.IME_ACTION_SEARCH) return false;
            finishSearch.run();
            return true;
        });
        Button clear = button(content, "Clear search", () -> {
            query.setText("");
            finishSearch.run();
        });
        clear.setVisibility(View.GONE);
        TextView result = label(content, "", 15, false);
        result.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        result.setVisibility(View.GONE);

        // Only change visibility. Each action stays bound to the original draft, even after a search.
        query.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            public void afterTextChanged(Editable value) {
                String name = value.toString().trim();
                int found = 0;
                for (int index = 0; index < items.size(); index++) {
                    boolean matches = items.get(index).matches(name);
                    rows.getChildAt(index).setVisibility(matches ? View.VISIBLE : View.GONE);
                    if (matches) found++;
                }
                clear.setVisibility(value.length() == 0 ? View.GONE : View.VISIBLE);
                result.setVisibility(name.isEmpty() ? View.GONE : View.VISIBLE);
                result.setText(found == 0 ? "No matching names. Try another name or clear the search."
                    : "Showing " + found + " of " + items.size() + " drafts");
            }
        });
        return query;
    }

    private void reviewSummaryCopy(JSONObject summary, int position) {
        if (!canShare(summary, position)) { message("Reopen the saved summary to share it."); return; }
        reviewCopy(SummaryShare.draft(summary.optString("text"), summary.optString("date"),
            summary.optString("start"), summary.optString("end")), () -> canShare(summary, position), () -> {});
    }

    private void reviewCopy(String draft, java.util.function.BooleanSupplier allowed, Runnable onChosen) {
        LinearLayout content = form();
        label(content, "Share with your practitioner", 18, true);
        label(content, "Check for errors and remove anything private. Edits affect this copy only. Choose a channel agreed with your healthcare professional and check the recipient before sending.", 15, false);
        EditText copy = input(content, "Summary to share", false);
        copy.setMinLines(5);
        copy.setMaxLines(10);
        copy.setSaveEnabled(false);
        copy.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        copy.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        copy.setText(draft);
        copy.setSelection(0);
        offerScreenReview(content, copy, allowed);
        label(content, "Only the edited text goes into the password-protected PDF. A received copy cannot be recalled.", 14, false);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);
        AlertDialog editor = showCopyEditor(scroll, copy, null);
        editor.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (!allowed.getAsBoolean()) { editor.dismiss(); message("Reopen the original to share it."); return; }
            String text = copy.getText().toString();
            if (!SummaryShare.valid(text)) { copy.setError("Enter 1 to 25,000 characters."); return; }
            pdfPassword(text, true, allowed);
        });
    }

    private void withdrawAiConsent(AlertDialog overview) {
        showDialog(new AlertDialog.Builder(this).setTitle("Withdraw AI consent?")
            .setMessage("This stops pending requests, signs out of all connected accounts and deletes saved summaries on this phone. Your journal and habit logs stay here. Account labels are kept for reconnection. Manage information already sent to OpenAI in ChatGPT Settings.")
            .setNegativeButton("Cancel", null).setPositiveButton("Delete summaries and turn off", (dialog, which) -> {
                if (chat != null) chat.cancel();
                if (!writePreference(() -> aiSettings().edit().clear().commit())) { message("Could not confirm deletion. Please try again."); return; }
                try {
                    if (chat == null) chat = new JournalChatGpt(this, aiSettings(), chatFactory);
                    chat.disconnect(null, this::message);
                } catch (Exception failure) { message("Couldn’t confirm sign-out. Disconnect Enchiridion in ChatGPT Settings."); }
                android.content.ClipboardManager clipboard = getSystemService(android.content.ClipboardManager.class);
                ClipDescription clip = clipboard.getPrimaryClipDescription();
                if (clip != null && AI_PROMPT_CLIP.equals(String.valueOf(clip.getLabel()))) {
                    if (Build.VERSION.SDK_INT >= 28) clipboard.clearPrimaryClip();
                    else clipboard.setPrimaryClip(ClipData.newPlainText("", ""));
                }
                reopenAiSummaries(overview);
            }).create());
    }

    private void reopenAiSummaries(AlertDialog overview) {
        overview.dismiss();
        if (localJournalOnly()) localReplies();
        else aiSummaries();
    }

    private void trackerMenu() {
        List<String> keys = trackers(true);
        showDialog(new AlertDialog.Builder(this).setTitle("Trackers and targets")
            .setItems(keys.stream().map(this::trackerName).toArray(String[]::new),
                (dialog, index) -> trackerSettings(keys.get(index))).create());
    }

    private void trackerSettings(String key) {
        LinearLayout form = form();
        CheckBox show = checkbox(form, "Show tracker", data.settings.getBoolean("enabled/" + key, true));
        if (key.equals("Socialising")) {
            showDialog(new AlertDialog.Builder(this).setTitle("Socialising").setView(form)
                .setNegativeButton("Cancel", null).setPositiveButton("Save", (dialog, which) -> {
                    if (writePreference(() -> data.settings.edit().putBoolean("enabled/" + key, show.isChecked()).commit())) refresh();
                    else message("Settings could not be saved.");
                }).create());
            return;
        }
        Spinner water = key.equals("Water") ? picker(form, "Preferred water unit", WATER_UNITS) : null;
        if (water != null) water.setSelection(Arrays.asList(WATER_UNITS).indexOf(waterUnit()));
        boolean food = key.equals("Food");
        String kind = food ? "Meal" : "";
        EditText amount = input(form, food ? "Meals per day (optional)" : "Daily target (optional)", true);
        numeric(amount, food || scale(key) > 0);
        double current = target(key, kind);
        if (Double.isFinite(current)) amount.setText(decimal(displayValue(key, current)));
        EditText snacks = food ? input(form, "Snacks per day (optional)", true) : null;
        if (snacks != null) {
            numeric(snacks, true);
            double existing = target(key, "Snack");
            if (Double.isFinite(existing)) snacks.setText(decimal(existing));
        }
        if (water != null) water.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            private String last = waterUnit();
            @Override public void onNothingSelected(AdapterView<?> parent) { }
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                String selected = WATER_UNITS[position];
                double typed = number(amount.getText().toString());
                if (!last.equals(selected) && Double.isFinite(typed)) {
                    amount.setText(decimal(litres(typed, last) / waterFactor(selected)));
                }
                last = selected;
                amount.setHint("Daily target in " + selected + " (optional)");
            }
        });
        CheckBox upper = checkbox(form, "Target is a maximum", atMost(key));
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(trackerName(key)).setView(form)
            .setNegativeButton("Cancel", null).setPositiveButton("Save", null).create();
        showDialog(dialog);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            if (!validTarget(amount, food || scale(key) > 0, scale(key)) ||
                (snacks != null && !validTarget(snacks, true, 0))) return;
            String text = amount.getText().toString().trim();
            SharedPreferences.Editor edit = data.settings.edit().putBoolean("enabled/" + key, show.isChecked())
                .putBoolean("atMost/" + key, upper.isChecked());
            if (water != null) {
                String selected = WATER_UNITS[water.getSelectedItemPosition()];
                edit.putString("waterUnit", selected);
                if (!text.isEmpty()) text = Double.toString(litres(number(text), selected));
            }
            edit.putString(targetKey(key, kind), text);
            if (snacks != null) edit.putString(targetKey(key, "Snack"), snacks.getText().toString().trim());
            if (!writePreference(edit::commit)) { message("Settings could not be saved."); return; }
            dialog.dismiss();
            refresh();
        });
    }

    private String decimal(double number) {
        return java.math.BigDecimal.valueOf(number).setScale(9, java.math.RoundingMode.HALF_UP)
            .stripTrailingZeros().toPlainString();
    }

    private boolean validTarget(EditText field, boolean integer, double max) {
        String raw = field.getText().toString().trim();
        double value = number(raw);
        if (raw.isEmpty() || (Double.isFinite(value) && value >= 0 && (max <= 0 || value <= max)
            && (!integer || value == Math.rint(value)))) return true;
        field.setError("Check the target");
        return false;
    }

    private CheckBox checkbox(LinearLayout form, String text, boolean checked) {
        CheckBox check = new CheckBox(this);
        check.setText(text);
        check.setChecked(checked);
        form.addView(check);
        return check;
    }

    private void addHabit() {
        LinearLayout form = form();
        EditText name = input(form, "Habit name", true);
        EditText measurement = input(form, "Unit, such as drinks or cigarettes", true);
        CheckBox addTask = period == Period.DAY && note != null ? checkbox(form, "Add a checkable goal to log this habit", false) : null;
        editDialog("Add custom habit", form, name, dialog -> {
            String text = name.getText().toString().trim();
            if (text.isEmpty()) { name.setError("Enter a habit name"); return; }
            for (String key : trackers(true)) {
                if (trackerName(key).equalsIgnoreCase(text)) { name.setError("A tracker already uses this name"); return; }
            }
            String id = "habit-" + UUID.randomUUID();
            String unit = measurement.getText().toString().trim();
            if (!writePreference(() -> {
                JSONObject habits = habits();
                put(habits, id, text);
                return data.settings.edit().putString("habits", habits.toString())
                    .putString("unit/" + id, unit.isEmpty() ? "count" : unit).commit();
            })) {
                message("Habit could not be saved.");
                return;
            }
            if (addTask != null && addTask.isChecked()) {
                JSONArray tasks = array(note, "tasks");
                tasks.put(item("Log " + text, ""));
                put(note, "tasks", tasks);
                update();
            } else refresh();
            dialog.dismiss();
        });
    }

    // Personal can restore replies without importing a sign-in or enabling online features.
    private void localReplies() {
        LinearLayout list = form();
        label(list, "These replies are on this phone. Deleting one leaves your journal unchanged. Older backups may still contain it.", 16, false);
        AlertDialog overview = discoverySheet("Saved replies", list, "Close");
        try {
            JSONArray replies = savedAiSummaries();
            if (replies.length() == 0) label(list, "No saved replies on this phone.", 16, false);
            for (int index = replies.length() - 1; index >= 0; index--) {
                JSONObject entry = replies.getJSONObject(index);
                int position = index;
                label(list, summaryDetails(entry), 14, false);
                button(list, "View reply", () -> viewAiSummary(overview, entry, position));
            }
        } catch (JSONException | IllegalArgumentException unreadable) {
            label(list, "Could not read saved replies. Keep your backup.", 16, false);
        }
    }

    private void privacyGuide() {
        LinearLayout body = form();
        label(body, "Your journal on this phone", 19, true);
        label(body, "Entries, habits, report drafts and saved replies stay in app storage until you remove them. Use App lock for extra privacy. Your keyboard and clipboard may retain text you type or copy.", 16, false);
        if (!localJournalOnly()) {
            label(body, "Optional ChatGPT", 19, true);
            label(body, "Connecting and loading models contacts OpenAI. Send shares the preview with OpenAI, which may include health information. Long reviews also send intermediate summaries. Check each part first. Withdrawing consent disconnects the account and removes local summaries. It cannot recall sent data.", 16, false);
            label(body, "Practice sharing", 19, true);
            label(body, PracticeTrials.guidance(), 16, false);
        } else if (!offlinePilot()) {
            button(body, "Review saved replies", this::localReplies);
        }
        label(body, "Backups and exports", 19, true);
        label(body, "Your chosen storage provider may sync files online. Your practitioner can keep a PDF you choose to share. Give them its password separately. Deleting your report cannot withdraw a copy. The app offers no practitioner forwarding control.", 16, false);
        label(body, "Remove your data", 19, true);
        label(body, "Clearing app storage in Android settings permanently removes this local journal. Check your backup first if you want to keep it. Delete exported files and provider copies separately.", 16, false);
        label(body, "For personal reflection", 19, true);
        label(body, "Enchiridion is not a medical device. It does not diagnose, treat, cure or prevent any condition. Patterns and AI replies can be wrong. Ask a qualified health professional for medical advice.", 16, false);
        discoverySheet("Privacy and data", body, "Close");
    }

    private void journalHelp() {
        LinearLayout body = form();
        try {
            String version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            label(body, "Enchiridion " + version + (offlinePilot() ? " · Offline pilot" : localJournalOnly() ? " · Personal" : ""), 15, false);
        } catch (android.content.pm.PackageManager.NameNotFoundException ignored) {}
        label(body, "Your first entry", 19, true);
        label(body, "On Daily, tap Meal and save a description. Tap Mood to choose a rating. Write a sentence under Free writing, then return to Today to check it. All three work offline.", 16, false);
        label(body, "Find a pattern", 19, true);
        label(body, "In Insights, choose All and a tracker, then Year by year. Explore a year to see monthly averages, exceptions, milestone weeks and writing you select.", 16, false);
        label(body, "Open Insights → Discoveries. Try logging exercise and next-day energy over several days. Choose All for a longer history. Missing days are skipped. A comparison needs at least three pairs in each group.", 16, false);
        if (!localJournalOnly()) {
            label(body, "Test ChatGPT", 19, true);
            label(body, "In Menu → AI summaries, enable and connect. Preview 7 or 30 days of habits, or choose Try a fictional example. Preview the exact text and load models. Check the account and plan before sending. Reopen replies under View summary.", 16, false);
        }
        label(body, "If something goes wrong", 19, true);
        label(body, localJournalOnly() && !offlinePilot()
            ? "If a save fails, keep the page open and tap the warning to retry."
            : offlinePilot() ? "Use fictional entries. If a save fails, keep the page open and tap the warning to retry." : "If the browser closes, cancel and reconnect. If a request stops, check your connection and plan before sending again. Keep a failed journal save open and tap its warning to retry.", 16, false);
        label(body, "When reporting a problem, include the phone model, app version and step that failed. Keep journal text, sign-in links, passwords and keys private.", 15, false);
        discoverySheet("Help and troubleshooting", body, "Close");
    }

    private void tour(int step) {
        dismissTour();
        if (step == 0) {
            getSystemService(android.view.inputmethod.InputMethodManager.class)
                .hideSoftInputFromWindow(screen.getWindowToken(), 0);
            fields.requestFocus();
        }
        String[] headings = {"Start your journal", "Log a meal and mood", "Write a sentence", "Look for patterns", "Choose your settings"};
        String[] instructions = {
            offlinePilot() ? "Use made-up entries for this trial. Start with one sentence offline or take the tour. No sign-in is needed." : "Write one sentence about your day or take the tour. Your journal works offline without signing in. Find the tour again in Menu.",
            "Tap Meal, enter what you ate and save. Then tap Mood and choose a rating. Tap a saved log to edit it.",
            "Use Free writing or answer a prompt. Return to Today to check your entry. If a save fails, keep the page open and retry.",
            "Open Insights → Discoveries to compare days. Try logging exercise and next-day energy. One day alone won’t show a pattern.",
            localJournalOnly() ? "Set up water units or a habit now. Find App lock, Backup & recovery and Help in Menu." : "Set up water units or a habit now. Find App lock, Backup & recovery and Help in Menu. ChatGPT is optional and starts off."
        };
        View anchor = tourAnchors[step] == null ? tourAnchors[0] : tourAnchors[step];
        if (anchor == null) return;
        boolean last = step == headings.length - 1;
        tourOverlay = new JournalTour(this, screen, anchor, headings[step], (step + 1) + " of " + headings.length + "  ·  " + instructions[step],
            step > 0 ? () -> tour(step - 1) : null, () -> closeTour(),
            last ? "Set up" : "Next", last ? () -> { closeTour(); tourSetup(); } : () -> tour(step + 1),
            last ? "Keep settings" : "Skip", step == 0 || step == 2 ? this::writeFromTour : null);
        screen.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        if (dailyBar != null) { dailyBar.setVisibility(View.GONE); page.requestApplyInsets(); }
        page.addView(tourOverlay, new FrameLayout.LayoutParams(-1, -1));
        if (Build.VERSION.SDK_INT >= 33) unregisterTourBack = ScreenBack.listen(this, this::closeTour);
    }

    private void writeFromTour() {
        if (!resumed || locked || period != Period.DAY || screen == null || tourOverlay == null) return;
        RadioButton free = fields.findViewWithTag("reflection/free");
        EditText body = fields.findViewWithTag("writing/body");
        if (free == null || body == null) return;

        // Use the existing editor. Opening it must never create an entry or replace a draft.
        data.settings.edit().putBoolean("tourSeen", true).apply();
        dismissTour();
        free.setChecked(true);
        body.post(() -> {
            if (!resumed || locked || !body.isAttachedToWindow() || !body.isShown()
                    || tourOverlay != null || !body.requestFocus()) return;
            body.setSelection(body.length());
            body.bringPointIntoView(body.length());
            getSystemService(android.view.inputmethod.InputMethodManager.class)
                .showSoftInput(body, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
        });
    }

    private void dismissTour() {
        if (tourOverlay == null) return;
        if (unregisterTourBack != null) {
            unregisterTourBack.run();
            unregisterTourBack = null;
        }
        if (tourOverlay.getParent() instanceof ViewGroup) {
            ((ViewGroup) tourOverlay.getParent()).removeView(tourOverlay);
        }
        if (screen != null) screen.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        if (dailyBar != null) { dailyBar.setVisibility(View.VISIBLE); page.requestApplyInsets(); }
        tourOverlay = null;
    }

    private void closeTour() {
        data.settings.edit().putBoolean("tourSeen", true).apply();
        dismissTour();
        screen.smoothScrollTo(0, 0);
    }

    @Override public void onBackPressed() {
        if (tourOverlay != null) closeTour();
        else super.onBackPressed();
    }

    private void tourSetup() {
        showDialog(new AlertDialog.Builder(this).setTitle("Set up your trackers")
            .setItems(new String[]{"Change water measurement", "Add a custom habit"}, (dialog, which) -> {
                if (which == 0) measurementSettings();
                else addHabit();
            }).setNegativeButton("Done", null).create());
    }

    private void measurementSettings() {
        showDialog(new AlertDialog.Builder(this).setTitle("Water measurement")
            .setSingleChoiceItems(WATER_UNITS, Arrays.asList(WATER_UNITS).indexOf(waterUnit()), (dialog, which) -> {
                if (!writePreference(() -> data.settings.edit().putString("waterUnit", WATER_UNITS[which]).commit())) {
                    message("Measurement could not be saved.");
                    return;
                }
                dialog.dismiss();
                refresh();
            }).setNegativeButton("Cancel", null).create());
    }

    private void reportReminderStatus() {
        message(JournalReminders.saveMessage(JournalReminders.delivery(this)));
    }

    private void reminderSettings() {
        LinearLayout form = form();
        TextView warning = label(form, "", 15, true);
        Button notificationSettings = button(form, "Open Android notification settings", () -> {
            try {
                startActivity(JournalReminders.notificationSettings(this));
            } catch (android.content.ActivityNotFoundException unavailable) {
                message("Open Settings, then Apps, Enchiridion and Notifications.");
            }
        });
        label(form, "Review reminders repeat at the same local time. Android may deliver them late.", 15, false);
        String[] schedule = {"Every day", "Every Sunday", "Last day of the month",
            "31 Mar, 30 Jun, 30 Sep and 31 Dec", "31 December"};
        CheckBox[] checks = new CheckBox[Period.values().length];
        for (Period item : Period.values()) {
            int index = item.ordinal();
            checks[index] = checkbox(form, item.label + " · " + schedule[index], JournalReminders.enabled(this, item));
        }
        LocalTime[] time = {JournalReminders.time(this)};
        TextView next = label(form, "", 14, false);
        Button changeTime = button(form, "Reminder time · " + reminderTime(time[0]), () -> {});
        label(form, "One-time reminders", 18, true);
        label(form, "Choose when to open Milestones or prepare for a visit. Alerts are private. Nothing is sent or shared.", 15, false);
        CheckBox[] once = new CheckBox[Once.values().length];
        LocalDateTime[] due = new LocalDateTime[once.length];
        Button[] choose = new Button[once.length];
        Runnable preview = () -> {
            JournalReminders.Delivery delivery = JournalReminders.delivery(this);
            boolean available = delivery == JournalReminders.Delivery.AVAILABLE;
            warning.setVisibility(available ? View.GONE : View.VISIBLE);
            notificationSettings.setVisibility(available ? View.GONE : View.VISIBLE);
            if (!available) warning.setText(delivery == JournalReminders.Delivery.APP_OFF
                ? "Android notifications are off for this app."
                : "Android has turned off the Journal reminders category.");
            java.time.ZonedDateTime now = java.time.ZonedDateTime.now();
            JournalReminders.Preview schedulePreview = new JournalReminders.Preview(now);
            for (Period period : Period.values()) {
                if (!checks[period.ordinal()].isChecked()) continue;
                java.time.ZonedDateTime candidate = JournalReminders.next(period, now, time[0]);
                schedulePreview.include(period.label, candidate);
            }
            changeTime.setEnabled(schedulePreview.hasUpcoming());
            for (int i = 0; i < once.length; i++) {
                choose[i].setVisibility(once[i].isChecked() ? View.VISIBLE : View.GONE);
                if (!once[i].isChecked()) continue;
                ZonedDateTime candidate = due[i].atZone(now.getZone());
                choose[i].setText(Once.values()[i].label + "\n" +
                    candidate.format(DateTimeFormatter.ofPattern("EEE, d MMM yyyy")) +
                    " · " + reminderTime(candidate.toLocalTime()));
                schedulePreview.include(Once.values()[i].label, candidate);
            }
            next.setText(schedulePreview.text(delivery, reminderClock()));
        };
        for (Once item : Once.values()) {
            int i = item.ordinal();
            LocalDateTime saved = item.read(data.settings);
            due[i] = saved == null ? LocalDate.now().plusDays(1).atTime(time[0]) : saved;
            once[i] = checkbox(form, item.label, saved != null);
            once[i].setOnCheckedChangeListener((view, checked) -> preview.run());
            choose[i] = button(form, "", () -> {
                LocalDateTime previous = due[i];
                DatePickerDialog dates = new DatePickerDialog(this, (picker, year, month, day) ->
                    showDialog(new TimePickerDialog(this, (clock, hour, minute) -> {
                        due[i] = LocalDateTime.of(year, month + 1, day, hour, minute)
                            .atZone(ZoneId.systemDefault()).toLocalDateTime();
                        preview.run();
                    }, previous.getHour(), previous.getMinute(), android.text.format.DateFormat.is24HourFormat(this))),
                    previous.getYear(), previous.getMonthValue() - 1, previous.getDayOfMonth());
                dates.getDatePicker().setMinDate(LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli());
                showDialog(dates);
            });
        }
        changeTime.setOnClickListener(view -> showDialog(new TimePickerDialog(this, (picker, hour, minute) -> {
            time[0] = LocalTime.of(hour, minute);
            changeTime.setText("Reminder time · " + reminderTime(time[0]));
            preview.run();
        }, time[0].getHour(), time[0].getMinute(), android.text.format.DateFormat.is24HourFormat(this))));
        for (CheckBox check : checks) check.setOnCheckedChangeListener((view, checked) -> preview.run());
        preview.run();

        // Recheck Android settings on return without losing changes made in this form.
        form.getViewTreeObserver().addOnWindowFocusChangeListener(focused -> {
            if (focused) preview.run();
        });
        ScrollView container = new ScrollView(this);
        container.addView(form);
        AlertDialog settings = showDialog(new AlertDialog.Builder(this).setTitle("Journal reminders").setView(container)
            .setNegativeButton("Cancel", null).setPositiveButton("Save reminders", null).create());
        settings.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
                SharedPreferences.Editor edit = data.settings.edit().putString("reminderTime", time[0].toString());
                boolean any = false;
                for (Period item : Period.values()) {
                    boolean checked = checks[item.ordinal()].isChecked();
                    any |= checked;
                    edit.putBoolean("reminder/" + item.name(), checked);
                }
                for (Once item : Once.values()) {
                    int i = item.ordinal();
                    if (!once[i].isChecked()) edit.remove(item.key());
                    else {
                        if (!due[i].atZone(ZoneId.systemDefault()).isAfter(ZonedDateTime.now())) {
                            message(item.label + " needs a future date and time.");
                            return;
                        }
                        any = true;
                        edit.putString(item.key(), due[i].toString());
                    }
                }
                if (!edit.commit()) { message("Reminders could not be saved."); return; }
                settings.dismiss();
                JournalReminders.settingsChanged(this);
                if (any && Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, REMINDER_PERMISSION);
                } else if (any) reportReminderStatus();
                else message("Reminders are off.");
            });
    }

    private String reminderTime(LocalTime time) {
        return time.format(reminderClock());
    }

    private DateTimeFormatter reminderClock() {
        return DateTimeFormatter.ofPattern(
            android.text.format.DateFormat.is24HourFormat(this) ? "HH:mm" : "h:mm a");
    }
}
