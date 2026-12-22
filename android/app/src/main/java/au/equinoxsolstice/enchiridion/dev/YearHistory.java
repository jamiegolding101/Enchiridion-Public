package au.equinoxsolstice.enchiridion.dev;

import java.time.LocalDate;
import java.util.*;
import au.equinoxsolstice.enchiridion.dev.OfflineInsights.Span;

/** Calendar-year summaries. Each comparison is fitted within its own year. */
final class YearHistory {
    final List<Year> years = new ArrayList<>();
    final NavigableMap<LocalDate,Double> values;
    final String key;

    static final class Year {
        final Span span;
        final int zeros;
        final List<LocalDate> events, writing;
        final Map<Discovery.Kind, Discovery> comparisons = new EnumMap<>(Discovery.Kind.class);

        Year(LocalDate start, LocalDate end, NavigableMap<LocalDate,Double> values,
             NavigableSet<LocalDate> milestones, NavigableSet<LocalDate> writingDates) {
            span = new Span(start, end, values);
            zeros = (int) values.subMap(start,true,end,true).values().stream().filter(v -> v == 0d).count();
            events = new ArrayList<>(milestones.subSet(start,true,end,true));
            writing = new ArrayList<>(writingDates.subSet(start,true,end,true));
        }

        String coverage() {
            return span.logged + "/" + span.days + " days logged · " + (span.days - span.logged)
                + " missing · " + zeros + (zeros == 1 ? " zero" : " zeroes");
        }

        List<Span> months(NavigableMap<LocalDate,Double> values) {
            List<Span> result = new ArrayList<>();
            for (LocalDate day = span.start; !day.isAfter(span.end); ) {
                LocalDate last = day.withDayOfMonth(day.lengthOfMonth());
                result.add(new Span(day, last.isAfter(span.end) ? span.end : last, values));
                if (!last.isBefore(span.end)) break;
                day = last.plusDays(1);
            }
            return result;
        }
    }

    YearHistory(String key, NavigableSet<LocalDate> days, LocalDate end,
                Map<String,NavigableMap<LocalDate,Double>> series,
                NavigableSet<LocalDate> events, NavigableSet<LocalDate> writing) {
        this.key = key;
        values = series.getOrDefault(key, Collections.emptyNavigableMap());
        if (days.isEmpty()) return;
        // Iterate recorded years only. Surface gaps without allocating one row per empty year.
        Set<Integer> seen = new HashSet<>();
        for (LocalDate date : days.headSet(end,true).descendingSet()) {
            int year = date.getYear();
            if (!seen.add(year)) continue;
            LocalDate start = year == days.first().getYear() ? days.first() : LocalDate.of(year,1,1);
            LocalDate last = year == end.getYear() ? end : LocalDate.of(year,12,31);
            Year row = new Year(start,last,values,events,writing);
            for (Discovery.Kind kind : Discovery.Kind.values()) {
                if (!series.containsKey(kind.input) || !series.containsKey(kind.outcome)) continue;
                Discovery comparison = new Discovery(kind,start,last,series.get(kind.input),series.get(kind.outcome));
                row.comparisons.put(kind, comparison);
            }
            years.add(row);
        }
    }

    String recurrence(Discovery.Kind kind) {
        int higher=0, lower=0, unclear=0, sparse=0;
        for (Year year : years) {
            Discovery d = year.comparisons.get(kind);
            if (d == null) continue;
            if (d.direction > 0) higher++;
            else if (d.direction < 0) lower++;
            else if (d.separated) unclear++;
            else sparse++;
        }
        if (higher + lower + unclear + sparse == 0) return "";
        return kind.title + " · " + higher + " higher · " + lower + " lower · " + unclear
            + " no clear difference · " + sparse + " insufficient";
    }
}
