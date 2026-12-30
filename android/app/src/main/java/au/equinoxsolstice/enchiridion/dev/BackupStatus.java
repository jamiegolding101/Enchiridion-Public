package au.equinoxsolstice.enchiridion.dev;

/** Explain the last attempt separately from the last file we could read back. */
final class BackupStatus {
    private BackupStatus() {}

    static String warning(String status, boolean scheduled) {
        if ("checked".equals(status)) return "";
        if ("empty".equals(status)) {
            return "Automatic copy skipped because the journal has no entries or drafts. Both previous files were left alone. Check your journal before starting a new backup.";
        }
        if ("access".equals(status)) {
            return "Storage access denied at the last attempt. No new backup was verified. Keep both files. Check your storage app, then tap Back up now to try again. If that fails, make a separate manual backup.";
        }

        // A registered job can be delayed. It does not prove a retry is pending.
        String reason = "offline".equals(status)
            ? "The phone was offline at the last attempt. Check your connection."
            : "Latest backup unconfirmed. Recent changes may be missing from your backup.";
        String timing = scheduled ? " Android chooses when the next automatic backup runs." : "";
        return reason + timing + " Tap Refresh backup status to check again. If you need a copy now, tap Back up now and keep Enchiridion open until the file is checked. Keep both previous files.";
    }
}
