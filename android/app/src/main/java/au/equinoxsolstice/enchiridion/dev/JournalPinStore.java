package au.equinoxsolstice.enchiridion.dev;

import android.content.SharedPreferences;
import java.security.GeneralSecurityException;

/** Private preferences persist verifier and attempt accounting, never the PIN. */
final class JournalPinStore {
    private final SharedPreferences prefs;
    JournalPinStore(SharedPreferences prefs) { this.prefs = prefs; }
    boolean enabled() { return prefs.contains("pinVerifier"); }
    // Display the same deadline that verify() enforces, even after restarting the app.
    // This is a read only. Only verify() can count an attempt or unlock the journal.
    long remainingSeconds(long now) {
        long deadline = Math.max(prefs.getLong("pinRetryAt", 0), prefs.getLong("pinLastAttempt", 0));
        if (deadline <= now) return 0;
        return 1 + (deadline - now - 1) / 1000;
    }

    synchronized boolean set(char[] pin) throws GeneralSecurityException {
        String verifier = JournalPin.create(pin);
        return prefs.edit().putString("pinVerifier", verifier).putInt("pinFailures", 0)
            .putLong("pinRetryAt", 0).putLong("pinLastAttempt", 0).putBoolean("locked", true).commit();
    }
    synchronized boolean verify(char[] pin, long now) {
        try {
            long retry = prefs.getLong("pinRetryAt", 0), last = prefs.getLong("pinLastAttempt", 0);
            if (!enabled() || now < last || now < retry) return false;
            int failures = Math.max(0, Math.min(20, prefs.getInt("pinFailures", 0))) + 1;
            long delay = failures < 5 ? 0 : Math.min(900_000L, 30_000L << Math.min(5, failures - 5));
            // Account durably BEFORE checking: killing the process cannot buy attempts.
            if (!prefs.edit().putInt("pinFailures", failures).putLong("pinLastAttempt", now)
                    .putLong("pinRetryAt", now + delay).commit()) return false;
            if (!JournalPin.verify(pin, prefs.getString("pinVerifier", ""))) return false;
            return prefs.edit().putInt("pinFailures", 0).putLong("pinRetryAt", 0).commit();
        } catch (GeneralSecurityException | RuntimeException unavailable) { return false; }
    }
}
