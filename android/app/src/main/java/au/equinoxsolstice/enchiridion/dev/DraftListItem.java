package au.equinoxsolstice.enchiridion.dev;

import java.text.Normalizer;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.Locale;

/** Private list details only. Never use the label or search text in an export. */
final class DraftListItem {
    private static final DateTimeFormatter LOCAL_TIME =
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT);

    // Compare instants, since fractional seconds can have different lengths.
    static final Comparator<ReportDraft> NEWEST_FIRST =
        Comparator.comparing((ReportDraft draft) -> Instant.parse(draft.updated))
            .reversed().thenComparing(draft -> draft.key);

    final int number;
    final String saved;
    final String description;
    private final String title;
    private final String time;
    private final String searchableName;

    DraftListItem(ReportDraft draft, int number, ZoneId zone) {
        // Keep the same number during filtering, even for two names saved in the same minute.
        this.number = number;
        title = draft.title;
        time = LOCAL_TIME.format(Instant.parse(draft.updated).atZone(zone));
        saved = "Draft " + number + " · " + time;
        description = draft.title + "\n" + saved;
        searchableName = normalise(draft.title);
    }

    // Put the number before a repeated name so a long title cannot hide the difference.
    String actionName(boolean repeated) {
        return repeated ? "draft " + number + " · " + title : title;
    }

    String actionDescription(boolean repeated) {
        return repeated ? actionName(true) + "\nSaved " + time : description;
    }

    private static String normalise(String name) {
        return Normalizer.normalize(name.trim(), Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
    }

    // Match names exactly as the private search does, including accents and case.
    static Set<String> repeatedNames(List<ReportDraft> drafts) {
        Set<String> seen = new HashSet<>();
        Set<String> repeated = new HashSet<>();
        for (ReportDraft draft : drafts) {
            String name = normalise(draft.title);
            if (!seen.add(name)) repeated.add(name);
        }
        return repeated;
    }

    boolean hasDuplicate(Set<String> repeated) {
        return repeated.contains(searchableName);
    }

    boolean matches(String query) {
        return searchableName.contains(normalise(query));
    }
}
