package au.equinoxsolstice.enchiridion.dev;

import java.time.LocalDate;
import java.util.Collections;
import java.util.Locale;

/** Shared by the two fictional trials. There is no arbitrary text input. */
final class FernExample {
    final String id, name, question, report;

    FernExample(String id) {
        if ("riley".equals(id)) {
            this.id = id;
            name = "Riley Hart";
            question = name + " · Fictional appointment report\n" + FernTrend.QUESTION;
            // Never use a live journal as the source for a trial transmission.
            report = question + FernTrend.report(FernTrend::entry);
            return;
        }
        if (!"maya".equals(id) && !"noah".equals(id)) throw new IllegalArgumentException("Unknown example");
        this.id = id;
        boolean maya = id.equals("maya");
        name = maya ? "Maya Chen" : "Noah Bell";
        question = name + " · Fictional appointment report\n" + (maya
            ? "Some mornings I still feel tired after a longer sleep. Can we look at those days together?"
            : "I’d like to make more time for walks by the river.");
        report = question + summary(maya);
    }

    // Use the same calculation as the Android appointment screen, with a fixed
    // in-memory reader instead of ever opening a journal or a draft.
    private static String summary(boolean maya) {
        String metric = maya ? "Sleep" : "Walking";
        int[] values = maya ? new int[]{6,7,8,-1,7,8,6} : new int[]{20,0,-1,30,15,-1,35};
        LocalDate start = LocalDate.of(2026, 12, 9);
        PractitionerReport.Window week = new PractitionerReport.Window(start, start.plusDays(6),
            Collections.singletonList(metric), date -> {
                int value = values[date.getDayOfMonth() - 9];
                return value < 0 ? Collections.emptyMap() : Collections.singletonMap(metric, (double) value);
            });
        return PractitionerReport.report(week, null, Collections.singletonMap(metric, metric),
            (key, value) -> String.format(Locale.ROOT, "%.0f", value) + (maya ? " h" : " min"));
    }
}
