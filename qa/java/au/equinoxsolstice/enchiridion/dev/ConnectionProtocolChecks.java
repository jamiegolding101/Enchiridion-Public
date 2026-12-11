package au.equinoxsolstice.enchiridion.dev;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;

/** Runs only synthetic protocol checks; does not read or reset any app storage. */
public final class ConnectionProtocolChecks extends Instrumentation {
    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }
    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            if (!getTargetContext().getPackageName().equals("au.equinoxsolstice.enchiridion.qacheck")) throw new AssertionError("unexpected test package");
            result.putString("checks", "Passed " + ChatGptProtocolChecks.run() + " native protocol checks");
            finish(Activity.RESULT_OK, result);
        } catch (Throwable error) {
            result.putString("failure", android.util.Log.getStackTraceString(error)); finish(Activity.RESULT_CANCELED, result);
        }
    }
}
