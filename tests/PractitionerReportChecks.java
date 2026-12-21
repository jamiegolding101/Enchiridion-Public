package au.equinoxsolstice.enchiridion.dev;

import java.time.LocalDate;
import java.util.*;

public final class PractitionerReportChecks {
    private static void check(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }
    public static void main(String[] args) {
        LocalDate first = LocalDate.of(2026, 1, 1);
        List<String> keys = List.of("Mood", "Exercise", "Socialising");
        PractitionerReport.DayReader reader = date -> {
            if (date.equals(first)) return Map.of("Mood", 4.0, "Exercise", 0.0, "Socialising", 0.0, "Secret", 999.0);
            if (date.equals(first.plusDays(1))) return Map.of("Mood", 2.0, "Socialising", 1.0);
            if (date.equals(first.plusDays(2))) return null;
            if (date.equals(first.minusDays(1))) return Map.of("Mood", 1.0, "Socialising", 0.0);
            return Collections.emptyMap();
        };
        PractitionerReport.Window current = new PractitionerReport.Window(first, first.plusDays(3), keys, reader);
        PractitionerReport.Window earlier = PractitionerReport.preceding(current, keys, reader);
        check(current.days == 4 && earlier.days == 4, "inclusive equal windows");
        check(earlier.last.equals(first.minusDays(1)), "no overlapping dates");
        check(current.mean("Mood") == 3, "mean across logged days only");
        check(current.mean("Exercise") == 0 && current.values.get("Exercise").size() == 1, "explicit zero");
        check(Double.isNaN(earlier.mean("Exercise")), "missing baseline");
        check(current.unreadable.size() == 1, "corrupt day recorded");
        Map<String,String> labels = new LinkedHashMap<>();
        keys.forEach(key -> labels.put(key, key));
        String report = PractitionerReport.report(current, earlier, labels, (key, value) -> Double.toString(value));
        check(report.contains("2/4 days") && report.contains("1/4 days"), "coverage visible");
        check(report.contains("No comparison") && report.contains("percentage points"), "no invented baseline; correct social unit");
        check(!report.contains("Secret") && !report.contains("999"), "unselected values omitted");
        String evidence = PractitionerReport.evidence(current, labels, (key, value) -> Double.toString(value));
        check(evidence.contains("2026-01-01: 0.0") && evidence.contains("Unreadable days: [2026-01-03]"), "dated zeros and unreadable evidence");
        check(!PractitionerReport.report(current, null, labels, (key, value) -> Double.toString(value)).contains("Observed difference"), "no comparison without selected baseline");
        try {
            new PractitionerReport.Window(first, first.plusDays(366), keys, reader);
            throw new AssertionError("oversized range accepted");
        } catch (IllegalArgumentException expected) { }
        try {
            new PractitionerReport.Window(first, first.minusDays(1), keys, reader);
            throw new AssertionError("reversed range accepted");
        } catch (IllegalArgumentException expected) { }
        System.out.println("PractitionerReportChecks passed 12 checks");
    }
}
