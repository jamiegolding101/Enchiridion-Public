package au.equinoxsolstice.enchiridion.dev;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class EntryNeighboursChecks {
    public static void main(String[] args) {
        LocalDate day = LocalDate.of(2024, 2, 29);
        LocalDate old = day.minusYears(3);
        LocalDate recent = day.plusYears(1);
        List<LocalDate> dates = Arrays.asList(old, day.minusDays(1), day, recent);
        EntryNeighbours saved = new EntryNeighbours(dates, day, date -> !date.equals(day.minusDays(1)));
        if (!old.equals(saved.earlier) || !recent.equals(saved.later)) throw new AssertionError("skip empty and current");
        EntryNeighbours gap = new EntryNeighbours(dates, day.plusDays(1), date -> true);
        if (!day.equals(gap.earlier) || !recent.equals(gap.later)) throw new AssertionError("gap after leap day");
        EntryNeighbours first = new EntryNeighbours(dates, old.minusDays(1), date -> true);
        if (first.earlier != null || !old.equals(first.later)) throw new AssertionError("before first");
        EntryNeighbours last = new EntryNeighbours(dates, recent, date -> true);
        if (!day.equals(last.earlier) || last.later != null) throw new AssertionError("last");
        EntryNeighbours empty = new EntryNeighbours(Collections.emptyList(), day, date -> true);
        if (empty.earlier != null || empty.later != null) throw new AssertionError("empty journal");
        System.out.println("Five calendar shortcut scenarios passed");
    }
}
