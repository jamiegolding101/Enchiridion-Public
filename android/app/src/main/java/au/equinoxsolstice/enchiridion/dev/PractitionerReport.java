package au.equinoxsolstice.enchiridion.dev;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

/** Descriptive report calculations. Missing and unreadable entries are not zeroes. */
final class PractitionerReport {
    static final int MAX_DAYS = 366;
    interface DayReader { Map<String, Double> read(LocalDate day); }
    interface Formatter { String format(String key, double value); }

    static final class Window {
        final LocalDate first, last;
        final int days;
        final List<LocalDate> unreadable = new ArrayList<>();
        final Map<String, SortedMap<LocalDate, Double>> values = new LinkedHashMap<>();
        Window(LocalDate first, LocalDate last, List<String> keys, DayReader reader) {
            long length = ChronoUnit.DAYS.between(first, last) + 1;
            if (length < 1 || length > MAX_DAYS) throw new IllegalArgumentException("Choose 1 to 366 days.");
            this.first = first; this.last = last; this.days = (int) length;
            for (String key : keys) values.put(key, new TreeMap<>());
            for (int i = 0; i < days; i++) {
                LocalDate date = first.plusDays(i);
                Map<String, Double> row = reader.read(date);
                if (row == null) { unreadable.add(date); continue; }
                for (String key : keys) {
                    Double value = row.get(key);
                    if (value != null && Double.isFinite(value)) values.get(key).put(date, value);
                }
            }
        }
        double mean(String key) {
            return values.get(key).values().stream().mapToDouble(Double::doubleValue).average().orElse(Double.NaN);
        }
        String span() { return first + " to " + last; }
    }

    static Window preceding(Window current, List<String> keys, DayReader reader) {
        return new Window(current.first.minusDays(current.days), current.first.minusDays(1), keys, reader);
    }

    static String report(Window current, Window baseline, Map<String, String> labels, Formatter format) {
        StringBuilder out = new StringBuilder("\n\nSelected period: ").append(current.span())
            .append("\nDaily averages · logged days only");
        if (baseline != null) {
            if (baseline.days != current.days || !baseline.last.plusDays(1).equals(current.first))
                throw new IllegalArgumentException("Baseline must be the preceding equal period.");
            out.append("\nComparison period: ").append(baseline.span());
        }
        for (String key : labels.keySet()) {
            out.append("\n\n").append(labels.get(key)).append("\nSelected: ");
            describe(out, current, key, format);
            if (baseline != null) {
                out.append("\nEarlier: ");
                describe(out, baseline, key, format);
                // Do not present a change when either period lacks evidence.
                double now = current.mean(key), before = baseline.mean(key);
                if (Double.isFinite(now) && Double.isFinite(before)) {
                    double difference = now - before;
                    out.append("\nObserved difference: ")
                        .append(difference >= 0 ? "+" : "−")
                        .append("Socialising".equals(key)
                            ? String.format(Locale.ROOT, "%.1f percentage points", Math.abs(difference) * 100)
                            : format.format(key, Math.abs(difference)));
                } else out.append("\nNo comparison: one or both periods have no logs.");
            }
        }
        out.append("\n\nUnreadable days skipped: ").append(current.unreadable.size());
        if (baseline != null) out.append(" selected; ").append(baseline.unreadable.size()).append(" earlier.");
        out.append("\nMissing logs are not zero. Different coverage can affect the averages. ")
            .append("These are self-recorded observations, not clinical conclusions.");
        return out.toString();
    }

    private static void describe(StringBuilder out, Window window, String key, Formatter format) {
        double mean = window.mean(key);
        out.append(Double.isFinite(mean) ? format.format(key, mean) : "No logs")
            .append(" · ").append(window.values.get(key).size()).append("/").append(window.days).append(" days");
    }

    static String evidence(Window window, Map<String, String> labels, Formatter format) {
        StringBuilder out = new StringBuilder(window.span()).append("\n");
        for (String key : labels.keySet()) {
            out.append("\n").append(labels.get(key)).append("\n");
            SortedMap<LocalDate, Double> data = window.values.get(key);
            if (data.isEmpty()) out.append("No logs\n");
            for (Map.Entry<LocalDate, Double> day : data.entrySet())
                out.append(day.getKey()).append(": ").append(format.format(key, day.getValue())).append("\n");
        }
        if (!window.unreadable.isEmpty()) out.append("\nUnreadable days: ").append(window.unreadable);
        return out.toString();
    }
}
