package au.equinoxsolstice.enchiridion.dev;

import java.time.LocalDate;
import java.util.*;
import org.json.JSONObject;
import static au.equinoxsolstice.enchiridion.dev.JournalData.*;

/** One value per logged day. Never retain writing, names or food descriptions. */
final class OfflineInsights {
    final LocalDate end;
    final NavigableSet<LocalDate> days = new TreeSet<>();
    final NavigableSet<LocalDate> writingDays = new TreeSet<>();
    final NavigableSet<LocalDate> events = new TreeSet<>();
    final Map<String, NavigableMap<LocalDate, Double>> series = new LinkedHashMap<>();

    OfflineInsights(JournalData data, LocalDate end, List<String> keys) {
        this.end = end;
        for (String key : keys) series.put(key, new TreeMap<>());
        for (LocalDate day : data.dates(Period.DAY)) {
            if (day.isAfter(end)) break;
            JSONObject entry = data.read(Period.DAY, day);
            if (!hasContent(entry)) continue;
            days.add(day);
            if (!entry.optString("body", "").trim().isEmpty()) writingDays.add(day);
            if (array(entry, "milestones").length() > 0) events.add(day);
            for (String key : keys) {
                double n = key.equals("Food") ? value(entry, key, "Meal") + value(entry, key, "Snack")
                    : value(entry, key, "");
                if (Discovery.usable(key, n)) series.get(key).put(day, n);
            }
        }
        series.values().removeIf(Map::isEmpty);
    }

    enum ComparisonType {
        SLEEP("Sleep", "Energy", 0.5, 1),
        EXERCISE("Exercise", "Mood", 15, 0.5);

        final String durationKey, ratingKey;
        final double durationGap, ratingGap;

        ComparisonType(String durationKey, String ratingKey, double durationGap, double ratingGap) {
            this.durationKey = durationKey;
            this.ratingKey = ratingKey;
            this.durationGap = durationGap;
            this.ratingGap = ratingGap;
        }
    }

    static final class Reading {
        final LocalDate day;
        final double duration, rating;
        Reading(LocalDate day, double duration, double rating) {
            this.day = day;
            this.duration = duration;
            this.rating = rating;
        }
    }

    static final class Comparison {
        final List<Reading> pairs = new ArrayList<>();
        final List<Reading> shorter, longer;
        final int durationOnly, ratingOnly;
        final double shortRating, longRating;
        final boolean enough, separated;
        final int direction;
        final Reading shortExample, longExample;

        Comparison(OfflineInsights overview, LocalDate start, ComparisonType type) {
            NavigableMap<LocalDate, Double> duration = overview.series.getOrDefault(type.durationKey, Collections.emptyNavigableMap()).tailMap(start, true);
            NavigableMap<LocalDate, Double> rating = overview.series.getOrDefault(type.ratingKey, Collections.emptyNavigableMap()).tailMap(start, true);
            duration.forEach((day, amount) -> {
                if (rating.containsKey(day)) pairs.add(new Reading(day, amount, rating.get(day)));
            });
            durationOnly = duration.size() - pairs.size();
            ratingOnly = rating.size() - pairs.size();
            List<Reading> sorted = new ArrayList<>(pairs);
            sorted.sort(Comparator.comparingDouble(r -> r.duration));
            // Find the most even split without putting equal durations on opposite sides.
            int split = 0, n = sorted.size();
            for (int i = 1; i < n; i++) {
                if (sorted.get(i).duration > sorted.get(i-1).duration &&
                    Math.abs(n - 2*i) < Math.abs(n - 2*split)) split = i;
            }
            shorter = sorted.subList(0, split);
            longer = sorted.subList(split, n);
            enough = shorter.size() >= 3 && longer.size() >= 3;
            separated = enough && median(longer, r -> r.duration) - median(shorter, r -> r.duration) >= type.durationGap;
            shortRating = median(shorter, r -> r.rating);
            longRating = median(longer, r -> r.rating);
            double delta = longRating - shortRating;
            direction = !separated || Math.abs(delta) < type.ratingGap ? 0 : delta > 0 ? 1 : -1;
            // Look for the strongest counterexample to the direction of the medians.
            Comparator<Reading> order = Comparator.comparingDouble(r -> delta < 0 ? -r.rating : r.rating);
            shortExample = enough ? Collections.max(shorter, order) : null;
            longExample = enough ? Collections.min(longer, order) : null;
        }

        boolean hasException() {
            return enough && (longRating >= shortRating ? shortExample.rating >= longExample.rating
                : shortExample.rating <= longExample.rating);
        }

        private static double median(List<Reading> group, java.util.function.ToDoubleFunction<Reading> measure) {
            if (group.isEmpty()) return Double.NaN;
            double[] numbers = group.stream().mapToDouble(measure).sorted().toArray();
            return (numbers[(numbers.length-1)/2] + numbers[numbers.length/2]) / 2;
        }
    }

    static final class Span {
        final LocalDate start, end;
        final int logged;
        final long days;
        final double average;

        Span(LocalDate start, LocalDate end, NavigableMap<LocalDate, Double> values) {
            this.start = start;
            this.end = end;
            days = end.toEpochDay() - start.toEpochDay() + 1;
            Collection<Double> logs = values.subMap(start, true, end, true).values();
            logged = logs.size();
            average = logs.stream().mapToDouble(Double::doubleValue).average().orElse(Double.NaN);
        }

        List<Span> bars(NavigableMap<LocalDate, Double> values) {
            List<Span> bars = new ArrayList<>();
            long count = Math.min(7, days);
            for (int i = 0; i < count; i++) {
                bars.add(new Span(start.plusDays(days * i / count),
                    start.plusDays(days * (i + 1) / count - 1), values));
            }
            return bars;
        }
    }
}
