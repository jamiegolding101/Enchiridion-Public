package au.equinoxsolstice.enchiridion.dev;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import org.json.JSONObject;

/** Dates help people identify a copy. Only the stored URI and readback identify the document. */
final class BackupNames {
    private BackupNames() {}
    static final String FOLDER = "Enchiridion/Backups/";
    private static final DateTimeFormatter MANUAL =
        DateTimeFormatter.ofPattern("uuuu-MM-dd-HHmmss", Locale.ROOT);

    // Include the time so a second manual copy on the same day has its own name.
    static String manual(LocalDateTime started) {
        return MANUAL.format(started) + ".enc";
    }

    static boolean validManual(String name) {
        return name != null && name.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}-[0-9]{6}\\.enc");
    }

    static String automatic(int slot, LocalDate created) {
        if (slot != 0 && slot != 1) throw new IllegalArgumentException();
        return (slot == 0 ? "A-" : "B-") + created + ".enc";
    }

    // The provider may rename a suggestion. Never use a label as a file path.
    static String suggestion(JSONObject state, int slot) throws Exception {
        String label = slot == 0 ? "A" : "B";
        String name = state.optString("name" + slot);
        if (name.matches(label + "-[0-9]{4}-[0-9]{2}-[0-9]{2}\\.enc")) return name;
        return "Enchiridion-" + state.getString("id").substring(0, 8) + "-" + label + ".enc";
    }

    // Older installations kept just the most recent verification time.
    static long checkedAt(JSONObject state, int slot) {
        if (!state.has("hash" + slot)) return 0;
        if (state.optInt("last", -1) == slot) return state.optLong("verified");
        return state.optLong("verified" + slot);
    }
}
