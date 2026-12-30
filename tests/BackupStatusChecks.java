package au.equinoxsolstice.enchiridion.dev;

/** Examples of what the backup screen can safely tell someone about a delay. */
public final class BackupStatusChecks {
    private static void check(boolean passed, String description) {
        if (!passed) throw new AssertionError(description);
    }

    public static void main(String[] args) {
        for (boolean scheduled : new boolean[]{true, false}) {
            check(BackupStatus.warning("checked", scheduled).isEmpty(), "no attempt warning after readback");
            String denied = BackupStatus.warning("access", scheduled);
            check(denied.startsWith("Storage access denied at the last attempt."), "describe the last attempt");
            check(denied.contains("No new backup was verified") && denied.contains("manual backup"),
                "offer a separate fallback after access loss");
            check(BackupStatus.warning("empty", scheduled).contains("no entries or drafts"), "explain skipped copy");
            for (String status : new String[]{"offline", "unconfirmed", "unknown", ""}) {
                String message = BackupStatus.warning(status, scheduled);
                check(message.contains("Android chooses") == scheduled, "only describe an existing schedule");
                check(message.contains("Refresh backup status") && message.contains("Back up now"), "offer both actions");
                check(message.contains("Keep both previous files"), "preserve recovery options");
                check(message.startsWith("The phone was offline") == status.equals("offline"), "avoid guessing current connectivity");
            }
        }
        System.out.println("Passed scheduled and unscheduled backup guidance checks.");
    }
}
