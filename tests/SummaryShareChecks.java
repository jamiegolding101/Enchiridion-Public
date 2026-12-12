package au.equinoxsolstice.enchiridion.dev;

public final class SummaryShareChecks {
    private static int checks;
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError("Summary sharing check " + (checks + 1));
        checks++;
    }
    public static void main(String[] args) {
        String reply = "Synthetic reply 🌿\nSecond line";
        String manual = SummaryShare.draft(reply, "2026-12-10", "", "");
        check(manual.equals("Enchiridion · AI-assisted summary\nSaved 2026-12-10\n\n" + reply));
        check(SummaryShare.draft(reply, "2026-12-10", "2026-12-09", "2026-12-10").equals(
            "Enchiridion · AI-assisted summary\nPeriod covered 2026-12-09 to 2026-12-10\nSaved 2026-12-10\n\n" + reply));
        check(SummaryShare.draft(reply, "2026-12-10", "2026-12-11", "2026-12-10").equals(manual));
        check(SummaryShare.draft(reply, "private account info", "sensitive input", "2026-12-01")
            .equals("Enchiridion · AI-assisted summary\n\n" + reply));
        check(!SummaryShare.valid(null));
        check(!SummaryShare.valid("\n\t \u00a0"));
        check(SummaryShare.valid("Short edited copy"));
        check(SummaryShare.valid("x".repeat(25_000)));
        check(!SummaryShare.valid("x".repeat(25_001)));
        System.out.println("PASS " + checks + " Android summary sharing checks");
    }
}
