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

/** Native, device-authenticated manual backup. No account or network dependency. */
public final class BackupActivity extends Activity {
    private static final int AUTH_CREATE=31, AUTH_READ=32, PICK=33, SAVE=34;
    private static final int INK=0xff20352f, GREEN=0xff19634f, PAPER=0xffe2eadf;
    private static final ExecutorService WORK=Executors.newSingleThreadExecutor();
    private LinearLayout form;
    private SharedPreferences journal, settings, summaries;
    private int pending;
    private Uri source;
    private byte[] sealed;
    private char[] pendingPassword;
    private final BackupVerification verification=new BackupVerification();
    private boolean busy;
    private volatile boolean closed;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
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
        super.onDestroy();
    }
    @Override public void onBackPressed() { if (!busy) finish(); }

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
        clearPendingPassword(); verification.clear();
        sealed=null;source=null;pending=0;busy=false;
        page("Backup & recovery");
        if (!note.isEmpty()) text(note,17).setTypeface(Typeface.DEFAULT_BOLD);
        if (writeMarker().exists()) {
            text("A backup write is unconfirmed. The file may be incomplete. Keep your previous copy. Check available space and create a new backup to clear this warning.",16);
        }
        text("Keep an encrypted copy of your entries, drafts, goals, reviews, tracker settings and saved summaries. Sign-ins, permissions and reminders stay on this phone.",17);
        action("Create encrypted backup",true,()->authenticate(AUTH_CREATE));
        action("Check or restore a backup",false,()->external(new Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),PICK));
        text("Checking a file never changes your journal. Restore is intended for a new or empty journal and won’t replace conflicting records.",15);
        text("Manual backups only · 8 MiB file limit. Keep a separate copy off this phone.",15);
        action("Run recovery test",false,()->work("Testing with fictional records…",()->{
            RecoveryCheck.run(getApplicationContext());
            return ()->home("Recovery test passed on this phone. Both unlock methods restored the sample data. A damaged file and a conflicting edit were rejected. Your own backup was not tested.");
        },"Recovery test incomplete. Check available storage and try again. Your journal was not used."));
        text("Uses temporary sample data on this phone. Keep the app open until the result appears.",15);
        action("Return to journal",false,this::finish);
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
        if(result!=RESULT_OK) {home((code==PICK || code==SAVE)?"File selection cancelled. Nothing changed.":"Authentication cancelled. Nothing changed.");return;}
        if(code==AUTH_CREATE) {password();return;}
        if(code==AUTH_READ && source!=null) {unlock();return;}
        Uri uri=data==null?null:data.getData();
        if(uri==null || !"content".equals(uri.getScheme())) {home("Choose a document using Android’s file picker.");return;}
        if(code==PICK) {source=uri;authenticate(AUTH_READ);}
        else if(code==SAVE && sealed!=null) saveFile(uri,sealed);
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
        action("Select save location",true,()->{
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
                    plain=JournalBackup.capture(journal,settings,summaries).bytes();
                    byte[] result=BackupCrypto.sealChecked(plain,pass,key);
                    return ()->{sealed=result;external(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE,filename),SAVE);};
                } finally {Arrays.fill(pass,(char)0);if(plain!=null) Arrays.fill(plain,(byte)0);}
            },"No backup created. Try again after the journal finishes saving. Check for unreadable records or a journal over the size limit.");
        });
        action("Cancel",false,()->home(""));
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
            return ()->home("Backup saved and read back. Both unlock methods were checked before saving. Before changing phones, verify the file with your stored credentials. Keep the original phone until you compare the restored journal.");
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
            work("Checking the backup…",()->{
                byte[] plain=null;
                try {
                    byte[] bytes=JournalBackup.read(getContentResolver().openInputStream(uri));
                    plain=BackupCrypto.open(bytes,pass,useKey);
                    JournalBackup copy=JournalBackup.decode(plain);
                    byte[] fingerprint=BackupVerification.fingerprint(bytes);
                    JournalBackup.Review review=copy.review(journal,settings,summaries);
                    return ()->{verification.record(fingerprint,useKey);preview(copy,review);};
                } finally {Arrays.fill(pass,(char)0);if(plain!=null)Arrays.fill(plain,(byte)0);}
            },()->unlock(useKey,"Could not unlock or verify this file. Check the password or recovery key and try again. Nothing was restored."));
        });
        action("Cancel",false,()->home(""));
    }
    private void preview(JournalBackup copy, JournalBackup.Review review){
        JournalBackup.Comparison comparison=review.result();
        page("Backup verified");text(copy.description(),17);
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
