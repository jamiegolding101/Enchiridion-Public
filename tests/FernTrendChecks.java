package au.equinoxsolstice.enchiridion.dev;

import java.time.LocalDate;

public class FernTrendChecks {
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError("Unexpected fictional report");
    }

    public static void main(String[] args) {
        String report = new FernExample("riley").report;
        check(report.contains("7.25 hours · 24/28 days\nEarlier: 6.25 hours · 24/28 days"));
        check(report.contains("35 min · 24/28 days\nEarlier: 15 min · 24/28 days"));
        check(report.contains("3.5 / 5 · 28/28 days\nEarlier: 2.5 / 5 · 28/28 days"));
        check(report.contains("6.5 / 10 · 28/28 days\nEarlier: 4.5 / 10 · 28/28 days"));
        check(!report.contains("veranda") && !report.contains("garden"));
        LocalDate first = FernTrend.FIRST;
        check(JournalData.value(FernTrend.entry(first),"Exercise","") == 0);
        check(Double.isNaN(JournalData.value(FernTrend.entry(first.plusDays(5)),"Exercise","")));
        check(!new FernExample("riley").question.contains("Selected:"));
        System.out.println("Passed fictional journal and report checks.");
    }
}
