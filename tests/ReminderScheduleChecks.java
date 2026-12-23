package au.equinoxsolstice.enchiridion.dev;

import java.time.Duration;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

import static au.equinoxsolstice.enchiridion.dev.JournalData.Period;

/** Exercise the actual repeating reminder calculation without changing a phone's clock. */
public final class ReminderScheduleChecks {
    private static final ZoneId SYDNEY = ZoneId.of("Australia/Sydney");
    private static final LocalTime EVENING = LocalTime.of(19, 0);
    private static int checks;

    private static void check(boolean ok, String description) {
        if (!ok) throw new AssertionError(description);
        checks++;
    }

    private static ZonedDateTime local(String stamp) {
        return java.time.LocalDateTime.parse(stamp).atZone(SYDNEY);
    }

    private static void expect(Period period, String now, String expected) {
        ZonedDateTime next = JournalReminders.next(period, local(now), EVENING);
        check(next.equals(local(expected)), period + " at " + now + " returned " + next);
    }

    public static void main(String[] args) {
        expect(Period.DAY, "2026-12-31T18:59", "2026-12-31T19:00");
        expect(Period.DAY, "2026-12-31T19:00", "2027-01-01T19:00");
        expect(Period.WEEK, "2026-12-28T08:00", "2027-01-03T19:00");
        expect(Period.WEEK, "2027-01-03T19:00", "2027-01-10T19:00");
        expect(Period.MONTH, "2024-02-28T20:00", "2024-02-29T19:00");
        expect(Period.MONTH, "2024-02-29T19:00", "2024-03-31T19:00");
        expect(Period.MONTH, "2027-01-31T20:00", "2027-02-28T19:00");
        expect(Period.QUARTER, "2026-03-31T18:59", "2026-03-31T19:00");
        expect(Period.QUARTER, "2026-03-31T19:00", "2026-06-30T19:00");
        expect(Period.QUARTER, "2026-12-31T20:00", "2027-03-31T19:00");
        expect(Period.YEAR, "2026-12-31T18:59", "2026-12-31T19:00");
        expect(Period.YEAR, "2026-12-31T19:00", "2027-12-31T19:00");

        ZonedDateTime autumn = local("2026-04-04T19:00");
        ZonedDateTime spring = local("2026-10-03T19:00");
        check(Duration.between(autumn, JournalReminders.next(Period.DAY, autumn, EVENING)).equals(Duration.ofHours(25)),
            "Sydney autumn clock change must preserve local time");
        check(Duration.between(spring, JournalReminders.next(Period.DAY, spring, EVENING)).equals(Duration.ofHours(23)),
            "Sydney spring clock change must preserve local time");

        LocalTime halfPastTwo = LocalTime.of(2, 30);
        ZonedDateTime skipped = JournalReminders.next(Period.DAY, spring, halfPastTwo);
        check(skipped.equals(local("2026-10-04T03:30")), "move the missing hour forward by the gap");
        check(JournalReminders.next(Period.DAY, skipped, halfPastTwo).equals(local("2026-10-05T02:30")),
            "restore the preferred time the following day");
        ZonedDateTime repeated = JournalReminders.next(Period.DAY, autumn, halfPastTwo);
        check(repeated.equals(local("2026-04-05T02:30").withEarlierOffsetAtOverlap()), "use the first repeated hour");
        check(JournalReminders.next(Period.DAY, repeated, halfPastTwo).equals(local("2026-04-06T02:30")),
            "avoid a second reminder in the repeated hour");

        ZonedDateTime east = local("2026-12-31T20:00");
        ZonedDateTime west = east.withZoneSameInstant(ZoneId.of("Australia/Perth"));
        for (Period period : Period.values()) {
            ZonedDateTime next = JournalReminders.next(period, west, EVENING);
            check(next.getZone().equals(west.getZone()) && next.isAfter(west) && next.toLocalTime().equals(EVENING),
                period + " must use the new local time zone");
        }
        check(JournalReminders.next(Period.YEAR, west, EVENING).toLocalDate().equals(west.toLocalDate()),
            "the evening is still ahead in Perth");
        System.out.println("ReminderScheduleChecks passed " + checks + " checks");
    }
}
