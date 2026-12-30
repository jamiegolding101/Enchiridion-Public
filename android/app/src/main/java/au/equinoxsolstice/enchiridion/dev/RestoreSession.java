package au.equinoxsolstice.enchiridion.dev;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import java.util.concurrent.Executor;

/** One restore per app process. Keep only a non-sensitive outcome across process death. */
final class RestoreSession {
    enum State { RUNNING, COMPLETE, INCOMPLETE, CONFLICT }
    private static final String KEY="result";
    // Accessed on the main thread only. A recreated journal checks the marker again.
    private static State current;
    static Runnable onFinished;

    private static SharedPreferences status(Context c) {
        return c.getSharedPreferences("journal-restore",Context.MODE_PRIVATE);
    }
    static State state(Context c) {
        if (current!=null) return current;
        String result=status(c).getString(KEY,null);
        if (result==null) return null;
        if (State.COMPLETE.name().equals(result)) return State.COMPLETE;
        if (State.CONFLICT.name().equals(result)) return State.CONFLICT;
        return State.INCOMPLETE;
    }
    static void start(Context c, Executor worker, JournalBackup copy, JournalBackup.Review approved,
                      SharedPreferences journal,
                      SharedPreferences settings, SharedPreferences summaries) {
        if (state(c)!=null) return;
        SharedPreferences marker=status(c);
        Handler main=new Handler(Looper.getMainLooper());
        current=State.RUNNING;
        worker.execute(()->{
            State outcome=restore(marker,copy,approved,journal,settings,summaries);
            main.post(()->{
                current=outcome;
                if (onFinished!=null) onFinished.run();
            });
        });
    }
    static State restore(SharedPreferences marker, JournalBackup copy, JournalBackup.Review approved,
                                 SharedPreferences journal,
                                 SharedPreferences settings, SharedPreferences summaries) {
        try {
            // Persist this before the first write. Never resume automatically on launch.
            if (!marker.edit().putString(KEY,State.INCOMPLETE.name()).commit()) return State.INCOMPLETE;
            State outcome;
            try {
                if (approved == null) throw new JournalBackup.Conflict();
                copy.restore(journal,settings,summaries,approved);
                outcome=State.COMPLETE;
            } catch (JournalBackup.Conflict conflict) { outcome=State.CONFLICT; }
            return marker.edit().putString(KEY,outcome.name()).commit() ? outcome : State.INCOMPLETE;
        } catch (Exception failed) { return State.INCOMPLETE; }
    }
    static boolean acknowledge(Context c) {
        if (current==State.RUNNING) return false;
        current=null;
        return status(c).edit().remove(KEY).commit();
    }
}
