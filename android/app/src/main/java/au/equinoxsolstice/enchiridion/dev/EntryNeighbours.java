package au.equinoxsolstice.enchiridion.dev;

import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.function.Predicate;

/** JournalData.dates returns distinct dates in ascending order, including drafts. */
final class EntryNeighbours {
    final LocalDate earlier;
    final LocalDate later;

    EntryNeighbours(List<LocalDate> dates, LocalDate selected, Predicate<LocalDate> hasEntry) {
        int match = Collections.binarySearch(dates, selected);
        // A missing day has an insertion point between the two possible neighbours.
        int position = match >= 0 ? match : -match - 1;
        earlier = nearest(dates, position - 1, -1, hasEntry);
        later = nearest(dates, match >= 0 ? position + 1 : position, 1, hasEntry);
    }

    private static LocalDate nearest(List<LocalDate> dates, int start, int step,
                                     Predicate<LocalDate> hasEntry) {
        for (int index = start; index >= 0 && index < dates.size(); index += step) {
            LocalDate day = dates.get(index);
            if (hasEntry.test(day)) return day;
        }
        return null;
    }
}
