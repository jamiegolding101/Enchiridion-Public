package au.equinoxsolstice.enchiridion.dev;

/** Supported inactivity periods. App switching still locks immediately. */
final class JournalLockPolicy {
    private JournalLockPolicy() { }

    static long intervalMillis(long requested) {
        if (requested == 30_000L || requested == 60_000L || requested == 120_000L
                || requested == 300_000L || requested == 900_000L) return requested;
        return 300_000L;
    }
}
