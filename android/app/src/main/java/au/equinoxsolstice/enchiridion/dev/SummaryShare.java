package au.equinoxsolstice.enchiridion.dev;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;

/** Accept only the chosen reply and its dates. No access to journal or account storage. */
final class SummaryShare {
    private SummaryShare() {}
    static String draft(String reply, String saved, String start, String end) {
        StringBuilder text = new StringBuilder("Enchiridion · AI-assisted summary");
        try {
            LocalDate first = LocalDate.parse(start), last = LocalDate.parse(end);
            if (!first.isAfter(last)) text.append("\nPeriod covered ").append(first).append(" to ").append(last);
        } catch (DateTimeParseException ignored) { /* Manual replies have no source range. */ }
        try {
            LocalDate day = LocalDate.parse(saved);
            text.append("\nSaved ").append(day);
        } catch (DateTimeParseException ignored) { /* Omit an unavailable date. */ }
        return text.append("\n\n").append(reply).toString();
    }

    static boolean valid(String text) {
        if (text == null || text.length() > 25_000) return false;
        return text.codePoints().anyMatch(c -> !Character.isWhitespace(c) && !Character.isSpaceChar(c));
    }
}
