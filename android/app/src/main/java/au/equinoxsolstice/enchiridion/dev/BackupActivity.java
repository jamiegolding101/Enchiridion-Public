package au.equinoxsolstice.enchiridion.dev;

import android.app.*;
import android.content.*;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.text.InputType;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.io.*;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;

/** Screen-lock protected manual backups, restore and optional scheduled copies. */
public final class BackupActivity extends Activity {
    private static final int AUTH_AUTO = 35, CREATE_FIRST = 36, CREATE_SECOND = 37;
    private static final int AUTH_RETRY = 38;
    private Uri firstFile;
    private String series;
    private static final int AUTH_CREATE=31, AUTH_READ=32, PICK=33, SAVE=34;
    private static final int INK=0xff20352f, GREEN=0xff19634f, PAPER=0xffe2eadf;
    // One queue prevents a scheduled copy from reading a half-restored journal.
    static final ExecutorService WORK = Executors.newSingleThreadExecutor();
    private LinearLayout form;
    private SharedPreferences journal, settings, summaries;
    private int pending;
    private Uri source;
    // Only the shortcut pins a particular file. The ordinary picker can check any backup.
    private byte[] justSavedFingerprint;
    private byte[] sealed;
    private char[] pendingPassword;
    private final BackupVerification verification=new BackupVerification();
    private boolean busy;
    private Runnable unregisterBack;
    private volatile boolean closed;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        // Back must not interrupt a restore or an encrypted file write.
        if (Build.VERSION.SDK_INT >= 33) unregisterBack = ScreenBack.listen(this, this::leaveWhenIdle);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        JournalActivity.excludeFromCapture(getWindow());
        JournalData data=new JournalData(this);
        journal=data.notes; settings=data.settings;
        summaries=getSharedPreferences("ai-summaries",MODE_PRIVATE);
        home(state==null ? "" : "For privacy, please start again.");
    }
    @Override protected void onStop() {
        super.onStop();
        if(pending==0 && !isChangingConfigurations()) { closed=true; finish(); }
    }
    @Override protected void onDestroy() {
        closed=true; sealed=null; source=null;
        clearPendingPassword(); verification.clear();
        if (unregisterBack != null) unregisterBack.run();
        super.onDestroy();
    }
    private void leaveWhenIdle() { if (!busy) finish(); }
    @Override public void onBackPressed() { leaveWhenIdle(); }

    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private void page(String title) {
        ScrollView scroll=new ScrollView(this); scroll.setBackgroundColor(PAPER);
        scroll.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        scroll.setOnApplyWindowInsetsListener((v,i)->{
            if(Build.VERSION.SDK_INT>=30){
                android.graphics.Insets p=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
                v.setPadding(p.left,p.top,p.right,p.bottom);
            } else v.setPadding(i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop(),i.getSystemWindowInsetRight(),i.getSystemWindowInsetBottom());
            return i;
        });
        form=new LinearLayout(this); form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(22),dp(22),dp(22),dp(32)); form.setFocusableInTouchMode(true);
        scroll.addView(form); setContentView(scroll);
        text("ENCHIRIDION   /   PRIVACY",13).setTypeface(Typeface.DEFAULT_BOLD);
        TextView heading=text(title,29); heading.setTypeface(Typeface.SERIF,Typeface.BOLD);
        if(Build.VERSION.SDK_INT>=28) heading.setAccessibilityHeading(true);
    }
    private TextView text(String value,int size) {
        TextView t=new TextView(this);t.setText(value);t.setTextSize(size);t.setTextColor(INK);
        t.setLineSpacing(0,1.13f);t.setPadding(0,dp(6),0,dp(9));form.addView(t);return t;
    }
    private void action(String title,boolean primary,Runnable fn) {
        Button b=new Button(this);b.setText(title);b.setAllCaps(false);b.setTextSize(16);
        b.setTextColor(primary ? 0xffffffff : GREEN);b.setMinHeight(dp(50));
        GradientDrawable bg=new GradientDrawable();bg.setColor(primary?GREEN:0xfffffcf6);bg.setCornerRadius(dp(14));
        b.setBackground(bg);b.setPadding(dp(12),dp(10),dp(12),dp(10));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(10);form.addView(b,lp);
        b.setOnClickListener(v->{if(!busy && pending==0 && !closed) fn.run();});
    }
    private EditText secret(String hint) {
        text(hint,15); EditText input=new EditText(this);input.setContentDescription(hint);
        input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);input.setSaveEnabled(false);
        input.setTextColor(INK);input.setMinimumHeight(dp(48));form.addView(input);return input;
    }
    private char[] take(EditText edit) {
        char[] chars=new char[edit.length()];edit.getText().getChars(0,chars.length,chars,0);edit.setText("");return chars;
    }
    private TextView warning(){TextView w=text("",15);w.setTextColor(0xff82392e);w.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);return w;}
    private File writeMarker() {
        return new File(getNoBackupFilesDir(), "unverified-backup");
    }
    private void clearPendingPassword() {
        if (pendingPassword!=null) Arrays.fill(pendingPassword,(char)0);
        pendingPassword=null;
    }
    private void home(String note) {
        home(note,null,null);
    }
    private void home(String note,Uri savedFile,byte[] fingerprint) {
        justSavedFingerprint=null;
        clearPendingPassword(); verification.clear();
        sealed=null;source=null;pending=0;busy=false;
        firstFile = null;
        series = null;
        page("Backup & recovery");
        if (!note.isEmpty()) text(note,17).setTypeface(Typeface.DEFAULT_BOLD);
        if (savedFile!=null) {
            action("Check file just saved",true,()->{
                source=savedFile;
                justSavedFingerprint=fingerprint;
                authenticate(AUTH_READ);
            });
        }
        if (writeMarker().exists()) {
            text("A backup write is unconfirmed. The file may be incomplete. Keep your previous copy. Check available space and create a new backup to clear this warning.",16);
        }
        text("Keep an encrypted copy of your entries, drafts, goals, reviews, tracker settings and saved summaries. Sign-ins, permissions and reminders stay on this phone.",17);
        action("Check this journal", false, () -> work("Checking saved records…", () -> {
            JournalBackup snapshot = JournalBackup.capture(journal, settings, summaries);
            String notice = snapshot.hasJournalRecords() ? "Saved on this phone" :
                "No journal entries or drafts here. Check which app you opened before replacing a backup.";
            String inventory=snapshot.inventory();
            return () -> home(installationLabel() + "\n" + notice + "\n" + inventory
                + "\nThis checks local records only. Check your backup file separately.");
        }, "Could not check every record. Keep your previous backup and try again."));
        action("Create encrypted backup",true,()->authenticate(AUTH_CREATE));
        action("Check or restore a backup",false,()->external(new Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),PICK));
        text("Checking a file never changes your journal. Restore is intended for a new or empty journal and won’t replace conflicting records.",15);
        text("8 MiB file limit. Keep a separate copy off this phone.",15);
        if (AutomaticBackup.available(this)) showAutomaticStatus();
        action("Moving to another phone or app", false, this::transferGuide);
        action("Run recovery test",false,()->work("Testing with fictional records…",()->{
            RecoveryCheck.run(getApplicationContext());
            return ()->home("Recovery test passed on this phone. Both unlock methods restored the sample data. A damaged file and a conflicting edit were rejected. Your own backup was not tested.");
        },"Recovery test incomplete. Check available storage and try again. Your journal was not used."));
        text("Uses temporary sample data on this phone. Keep the app open until the result appears.",15);
        action("Return to journal",false,this::finish);
    }
    private String installationLabel() {
        // Test apps may have the same launcher label but separate journals.
        return getPackageManager().getApplicationLabel(getApplicationInfo())+"\n"+getPackageName();
    }

    private void transferGuide() {
        page("Keep your original journal");
        text("1. Open the app that contains your writing. Different installations can have separate journals. Choose Check this journal and check the counts.",16);
        text("2. Create an encrypted backup in a new file. Keep the password and recovery key separately. Check the file here with both unlock methods.",16);
        text("3. In the destination app, check the same file before restoring. Stop if you see unexpected records or conflicts. Never clear the original to resolve them.",16);
        text("4. After restoring, reopen the destination app. Verify the file again and check that all categories match. Open a few entries, reports and saved replies before retiring the original.",16);
        action("Back to backups",true,()->home(""));
    }

    private void external(Intent intent,int code) {
        pending=code;
        try { startActivityForResult(intent,code); }
        catch(RuntimeException unavailable) {home("Could not open the system prompt. Please try again.");}
    }
    private void authenticate(int code) {
        KeyguardManager manager=getSystemService(KeyguardManager.class);
        Intent auth=manager.createConfirmDeviceCredentialIntent("Enchiridion","Confirm your screen lock to continue");
        if(auth==null || !manager.isDeviceSecure()) {home("Set up a phone screen lock first.");return;}
        external(auth,code);
    }
    @Override protected void onActivityResult(int code,int result,Intent data) {
        super.onActivityResult(code,result,data);
        if(code!=pending || closed || isFinishing())return;
        pending=0;
        if (result != RESULT_OK && (code == CREATE_FIRST || code == CREATE_SECOND)) {
            home("Setup cancelled. Automatic backups are off. Empty files may remain.");
            return;
        }
        if(result!=RESULT_OK) {home((code==PICK || code==SAVE)?"File selection cancelled. Nothing changed.":"Authentication cancelled. Nothing changed.");return;}
        if(code==AUTH_CREATE) {password();return;}
        if (code == AUTH_RETRY) {
            String id = series;
            work("Checking the new copy…", () -> runScheduledCopy(id),
                "Could not verify this copy. Check storage and access.");
            return;
        }
        if (code == AUTH_AUTO) {
            series = UUID.randomUUID().toString();
            chooseAutomaticFile(CREATE_FIRST);
            return;
        }
        if(code==AUTH_READ && source!=null) {unlock();return;}
        Uri uri=data==null?null:data.getData();
        if(uri==null || !"content".equals(uri.getScheme())) {home("Choose a document using Android’s file picker.");return;}
        if(code==PICK) {source=uri;authenticate(AUTH_READ);}
        else if(code==SAVE && sealed!=null) saveFile(uri,sealed);
        else if (code == CREATE_FIRST || code == CREATE_SECOND) {
            acceptAutomaticFile(code, uri, data.getFlags());
        }
    }
    // Automatic backups are optional. Reading this screen never starts an upload.
    private void showAutomaticStatus() {
        text("Automatic backups", 21).setTypeface(Typeface.DEFAULT_BOLD);
        try {
            org.json.JSONObject state = AutomaticBackup.load(this);
            if (state == null) {
                text("Off. You can choose two files in your own cloud storage.", 16);
                action("Set up automatic backups", false, this::explainAutomaticBackups);
                return;
            }
            long verified = state.optLong("verified");
            String label = state.optInt("last", -1) == 0 ? "A" : "B";
            if (verified > 0) {
                text("Last file checked · " + label + " · " +
                    java.text.DateFormat.getDateTimeInstance().format(new Date(verified)), 16);
            }
            text("File pair · " + state.getString("id").substring(0, 8), 15);
            text("Your storage app handles syncing. Check the newest file on another device before relying on it.", 15);
            if (BackupRotation.stale(verified, System.currentTimeMillis())) {
                warning().setText("No recent verified copy. Make a manual backup if needed.");
            }
            if (!AutomaticBackup.scheduled(this)) {
                warning().setText("Scheduling is unavailable. Turn off automatic backups and set them up again.");
            }
            String status = state.optString("status");
            if ("empty".equals(status)) {
                warning().setText("Automatic copy skipped because the journal has no entries or drafts. Both previous files were left alone. Check your journal before starting a new backup.");
            } else if ("offline".equals(status)) {
                warning().setText("No internet connection. Reconnect and try again.");
            } else if (!"checked".equals(status)) {
                warning().setText("Latest write unconfirmed. Check access, free space and both files. If a file changed, set up a new pair.");
            }
            String id = state.getString("id");
            action("Back up now", false, () -> {
                series = id;
                authenticate(AUTH_RETRY);
            });
            action("Refresh backup status", false, () -> home(""));
            action("Turn off automatic backups", false, () -> stopAutomatic(state));
        } catch (Exception unavailable) {
            warning().setText("Could not read automatic backup settings. Keep your previous files.");
            action("Reset automatic backups", false, () -> stopAutomatic(null));
        }
    }

    private void stopAutomatic(org.json.JSONObject state) {
        page("Turn off automatic backups?");
        text("This stops future copies and removes the saved unlock details from this phone. A write already underway may finish. Existing files stay in your storage.", 16);
        action("Turn off", true, () -> work("Stopping backups…", () -> {
            AutomaticBackup.disable(this, state);
            return () -> home("Automatic backups are off.");
        }, "Could not confirm that backups stopped. Check your settings."));
        action("Cancel", false, () -> home(""));
    }

    // Step 1. Explain the ongoing permission before requesting any file access.
    private void explainAutomaticBackups() {
        page("Automatic backups");
        text("Enchiridion will save your journal, report drafts, reviews, tracker settings and saved summaries about once a day when online. Mobile data may be used.", 16);
        text("Choose two new files, A and B, in the same private cloud folder. Android will ask twice. Only the older file is replaced after both have been used.", 16);
        text("Your provider must allow repeated access and readback. Local storage stays on this phone. Cancelling setup may leave empty files.", 16);
        text("One password and recovery key open this pair. Android Keystore protects the unlock details on this phone so backups can run in the background. Keep a separate manual copy.", 16);
        action("Choose two files", true, () -> authenticate(AUTH_AUTO));
        action("Cancel", false, () -> home(""));
    }

    private void chooseAutomaticFile(int request) {
        String suffix = request == CREATE_FIRST ? "A" : "B";
        String filename = "Enchiridion-" + series.substring(0, 8) + "-" + suffix + ".enc";
        external(new Intent(Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/octet-stream")
            .putExtra(Intent.EXTRA_TITLE, filename), request);
    }

    private void acceptAutomaticFile(int request, Uri file, int flags) {
        int required = Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION;
        if ((flags & required) != required) {
            home("This provider does not offer ongoing read and write access. Try another location or use a manual backup.");
        } else if (request == CREATE_FIRST) {
            firstFile = file;
            chooseAutomaticFile(CREATE_SECOND);
        } else if (file.equals(firstFile) || !Objects.equals(file.getAuthority(), firstFile.getAuthority())) {
            home("Choose two different files with the same provider.");
        } else {
            showSeriesKey(file);
        }
    }

    // Step 2. Hide the key before testing whether the owner actually saved it.
    private void showSeriesKey(Uri secondFile) {
        String key = BackupCrypto.newKey();
        page("Save your recovery key");
        text("Write this key down separately from files A and B. Label it with " + series.substring(0, 8) + ". You’ll need to re-enter the entire key next.", 16);
        text(key, 20).setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        text("Keep it somewhere accessible without this phone. Losing both the password and key prevents recovery.", 16);
        action("I saved the key", true, () -> confirmSeries(secondFile, key));
        action("Cancel", false, () -> home(""));
    }

    private void confirmSeries(Uri secondFile, String key) {
        page("Verify automatic backups");
        EditText entered = secret("Full recovery key including hyphens");
        EditText password = secret("New backup password");
        EditText repeated = secret("Repeat password");
        text("Use 12 to 1,024 characters. Turn on daily backups only if you want future entries included automatically.", 16);
        TextView error = warning();
        action("Turn on and back up now", true, () -> {
            if (!BackupRotation.matchesKey(key, entered.getText().toString())) {
                error.setText("Check the entire recovery key.");
                return;
            }
            if (password.length() > 1024 || password.getText().toString().trim().length() < 12 ||
                    !android.text.TextUtils.equals(password.getText(), repeated.getText())) {
                error.setText("Check the password length and make sure the passwords match.");
                return;
            }
            entered.setText("");
            repeated.setText("");
            char[] pass = take(password);
            String id = series;
            Uri first = firstFile;
            work("Setting up daily backups…", () -> {
                try {
                    AutomaticBackup.enable(this, first, secondFile, pass, key, id);
                } finally {
                    Arrays.fill(pass, (char)0);
                }
                return runScheduledCopy(id);
            }, "Setup or first backup incomplete. Check the status below before relying on it.");
        });
        action("Cancel", false, () -> home(""));
    }

    // Step 3. Keep a failed first attempt visible even when scheduling succeeded.
    private Runnable runScheduledCopy(String id) throws Exception {
        AutomaticBackup.runBackup(this, id, () -> true);
        return () -> home("Check automatic backup status below.");
    }


    private void password() {
        page("Choose a passphrase");
        text("Use at least 12 characters. Several unrelated words work well. Keep this password somewhere safe.",16);
        EditText p=secret("Backup password"),again=secret("Repeat password");TextView error=warning();
        action("Show recovery key",true,()->{
            if(p.getText().toString().trim().length()<12){error.setText("Use at least 12 characters.");return;}
            if(!android.text.TextUtils.equals(p.getText(),again.getText())){error.setText("Passwords do not match.");return;}
            again.setText("");recovery(take(p));
        });
        action("Cancel",false,()->home(""));
    }
    private void recovery(char[] pass) {
        pendingPassword=pass;
        String key=BackupCrypto.newKey();
        String filename="Enchiridion-"+LocalDate.now()+"-"+UUID.randomUUID().toString().substring(0,8)+".enc";
        page("Save your recovery key");
        text("This key unlocks this backup without the password. Write it down and keep it separately from the file. Each new backup gets a new key.",16);
        text("Label your key with the suggested filename "+filename+". If you rename the file, update the label. Keep the key somewhere you can reach without this phone.",15);
        TextView code=text(key,20);code.setTypeface(Typeface.MONOSPACE,Typeface.BOLD);code.setTextIsSelectable(false);
        text("If you lose both the key and password, nobody at Equinox and Solstice can recover your journal.",16);
        EditText confirm=secret("Last four characters");
        CheckBox done=new CheckBox(this);done.setText("I saved the key");done.setTextColor(INK);form.addView(done);
        TextView error=warning();
        action("Review backup",true,()->{
            if(!key.substring(key.length()-4).equalsIgnoreCase(confirm.getText().toString())){
                error.setText("Check the last four characters of your key.");return;
            }
            if(!done.isChecked()){error.setText("Save your key before continuing.");return;}
            confirm.setText("");
            // The worker now owns this array and wipes it, even if the activity closes.
            pendingPassword=null;
            work("Encrypting your journal…",()->{
                byte[] plain=null;
                try {
                    // Build the preview from exactly the snapshot we encrypt.
                    JournalBackup snapshot=JournalBackup.capture(journal,settings,summaries);
                    String inventory=snapshot.inventory();
                    boolean hasEntries=snapshot.hasSavedEntries();
                    plain=snapshot.bytes();
                    byte[] result=BackupCrypto.sealChecked(plain,pass,key);
                    return ()->reviewBeforeSaving(filename,result,inventory,hasEntries);
                } finally {Arrays.fill(pass,(char)0);if(plain!=null) Arrays.fill(plain,(byte)0);}
            },"No backup created. Try again after the journal finishes saving. Check for unreadable records or a journal over the size limit.");
        });
        action("Cancel",false,()->home(""));
    }
    private void reviewBeforeSaving(String filename,byte[] encrypted,String inventory,boolean hasEntries) {
        page("Check what you’re saving");
        text(installationLabel(),15);
        text(inventory,17);
        if (!hasEntries) {
            text("If you expected writing, cancel and check your other Enchiridion apps. Keep your previous backups.",16)
                .setTypeface(Typeface.DEFAULT_BOLD);
        }
        text("Choose a new file. Changes made after this check need another backup.",16);
        action("Cancel",!hasEntries,()->home("No file saved. Your journal is unchanged."));
        action(hasEntries ? "Select save location" : "Save without entries or reviews",hasEntries,()->{
            if (pending!=0) return;
            sealed=encrypted;
            external(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE,filename),SAVE);
        });
    }

    private void saveFile(Uri uri,byte[] bytes){
        work("Saving and checking the file…",()->{
            BackupWrite.save(writeMarker(),bytes,new BackupWrite.Destination(){
                public OutputStream open() throws IOException {
                    return getContentResolver().openOutputStream(uri,"wt");
                }
                public byte[] readBack() throws IOException {
                    return JournalBackup.read(getContentResolver().openInputStream(uri));
                }
            });
            byte[] fingerprint=BackupVerification.fingerprint(bytes);
            return ()->home("Backup saved and read back. Both unlock methods were checked before saving. Before changing phones, verify the file with your stored credentials. Keep the original phone until you compare the restored journal.",uri,fingerprint);
        },"Could not verify the saved file. Keep your previous backups and try another location.");
    }
    private void unlock(){ unlock(false,""); }
    private void unlock(boolean preferKey,String note){
        page("Check your backup");
        if (!note.isEmpty()) text(note,16).setTextColor(0xff82392e);
        text("Use either secret from when you created the file. Nothing is restored until you confirm.",16);
        EditText p=secret("Password or recovery key");
        CheckBox key=new CheckBox(this);key.setText("Use my recovery key");key.setTextColor(INK);key.setChecked(preferKey);form.addView(key);
        action("Verify file",true,()->{
            if(p.length()==0){p.setError("Enter your password or recovery key.");return;}
            char[] pass=take(p);boolean useKey=key.isChecked();Uri uri=source;
            byte[] expected=justSavedFingerprint;
            work("Checking the backup…",()->{
                byte[] plain=null;
                try {
                    // Only a complete read can be checked. Return home to forget the old
                    // selection and verification, then require a new picker and device check.
                    byte[] bytes;
                    try {
                        bytes = JournalBackup.read(getContentResolver().openInputStream(uri));
                    } catch (SecurityException denied) {
                        return () -> home("Access to this backup was denied. Choose “Check or restore a backup” and select the file again. Nothing was restored.");
                    } catch (IOException | RuntimeException unavailable) {
                        return () -> home("Could not read the whole backup. Check that the file is available, then choose “Check or restore a backup” and select it again. Nothing was restored.");
                    }
                    // A provider can replace a document at the same address between checks.
                    byte[] fingerprint=BackupVerification.fingerprint(bytes);
                    if (expected!=null && !java.security.MessageDigest.isEqual(expected,fingerprint))
                        return ()->home("This file changed after saving. Check the location and keep your previous backups. Nothing was restored.");
                    plain=BackupCrypto.open(bytes,pass,useKey);
                    JournalBackup copy=JournalBackup.decode(plain);
                    JournalBackup.Review review=copy.review(journal,settings,summaries);
                    return ()->{verification.record(fingerprint,useKey);preview(copy,review);};
                } finally {Arrays.fill(pass,(char)0);if(plain!=null)Arrays.fill(plain,(byte)0);}
            },()->unlock(useKey,"Could not unlock or verify this file. Check the password or recovery key and try again. Nothing was restored."));
        });
        action("Cancel",false,()->home(""));
    }
    private void preview(JournalBackup copy, JournalBackup.Review review){
        JournalBackup.Comparison comparison=review.result();
        page("Backup verified");text("Destination app\n"+installationLabel(),15);
        text("File created "+copy.createdDate(),15);
        text(copy.inventory(),17);
        if (comparison != JournalBackup.Comparison.BUSY) text(review.recordCounts(),16);
        if (verification.passwordVerified() && verification.recoveryVerified()) {
            text("Both password and recovery key verified for this file.",16);
        } else if (verification.passwordVerified()) {
            text("Password verified. You can also check your stored recovery key.",16);
            action("Verify with recovery key",false,()->unlock(true,""));
        } else if (verification.recoveryVerified()) {
            text("Recovery key verified. You can also check your stored password.",16);
            action("Verify with password",false,()->unlock(false,""));
        }
        if (comparison==JournalBackup.Comparison.MATCH) {
            text("All backed-up entries, dates, drafts, tracker settings and saved summaries match this phone. Nothing was written.",16);
            text("After restoring, restart the app and check this file again before retiring your old phone.",16);
        } else if (comparison==JournalBackup.Comparison.BUSY) {
            text("The journal is busy. Verify the file again when saving finishes.",16);
            action("Try again",false,()->unlock(verification.recoveryVerified(),""));
        } else if (comparison==JournalBackup.Comparison.MISSING) {
            text(review.details(),16);
            text("Only missing data will be added. Existing records won’t be replaced.",16);
            action("Restore on this phone",true,()->{
                AlertDialog confirm=new AlertDialog.Builder(this).setTitle("Restore this backup?").setMessage(copy.description()+"\n\n"+review.details())
                    .setNegativeButton("Cancel",null).setPositiveButton("Restore",(d,w)->restore(copy)).create();
                confirm.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
                confirm.show();
            });
        } else {
            text(review.details(),16);
            text("Restore stopped to protect the data on this phone. Use a fresh journal instead. Nothing changed.",16);
        }
        action("Done",false,this::finish);
    }
    private void restore(JournalBackup copy){
        if (busy || closed || isFinishing()) return;
        busy=true;
        RestoreSession.start(this,WORK,copy,journal,settings,summaries);
        // The journal owns the progress screen, lock boundary and final acknowledgement.
        finish();
    }
    private void work(String message,Callable<Runnable> task,String failure) {
        work(message,task,()->home(failure));
    }
    private void work(String message,Callable<Runnable> task,Runnable failure) {
        busy=true;page(message);
        // A slow password check can outlast the display timeout. Keep only the
        // progress view awake. Replacing it or backgrounding the app releases it.
        form.setKeepScreenOn(true);
        text("Keep Enchiridion open. This can take a few minutes on some phones.",16);
        WORK.execute(()->{
            try {Runnable done=task.call();runOnUiThread(()->{if(!closed&&!isFinishing()){busy=false;done.run();}});}
            catch(Exception e){runOnUiThread(()->{if(!closed&&!isFinishing()){busy=false;failure.run();}});}
        });
    }
}
