package au.equinoxsolstice.enchiridion.dev;

import android.app.Activity;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

/** Android 16 no longer calls Activity.onBackPressed for apps targeting API 36.
 * Keep the new types here so Android 8–12 can load the activity classes. */
final class ScreenBack {
    private ScreenBack() {}

    static Runnable listen(Activity activity, Runnable action) {
        OnBackInvokedDispatcher dispatcher = activity.getOnBackInvokedDispatcher();
        OnBackInvokedCallback callback = action::run;
        dispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback);
        return () -> dispatcher.unregisterOnBackInvokedCallback(callback);
    }
}
