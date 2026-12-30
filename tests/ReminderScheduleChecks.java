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
        ZonedDateTime now = local("2027-01-03T19:05");
        check(JournalReminders.dueNow(Period.WEEK,"2027-01-03",EVENING,now), "Sunday after due time");
        check(!JournalReminders.dueNow(Period.WEEK,"2027-01-03",LocalTime.of(20,0),now), "time moved later");
        check(!JournalReminders.dueNow(Period.WEEK,"2027-01-03",EVENING,
            now.withZoneSameInstant(ZoneId.of("Australia/Perth"))), "moved west before reminder");
        check(!JournalReminders.dueNow(Period.DAY,"2027-01-02",EVENING,now), "previous reminder expired");
        check(!JournalReminders.dueNow(Period.MONTH,"2027-01-03",EVENING,now), "wrong period end");
        check(!JournalReminders.dueNow(Period.DAY,null,EVENING,now), "missing date");
        check(!JournalReminders.dueNow(Period.DAY,"bad",EVENING,now), "invalid date");
        // Lord Howe changes by thirty minutes. Never hard-code an hour of daylight saving.
        ZoneId island = ZoneId.of("Australia/Lord_Howe");
        ZonedDateTime beforeGap = ZonedDateTime.of(2026,10,3,21,0,0,0,island);
        LocalTime preferred = LocalTime.of(2,15);
        ZonedDateTime islandGap = JournalReminders.next(Period.DAY,beforeGap,preferred);
        check(islandGap.toLocalTime().equals(LocalTime.of(2,45)), "half-hour clock change");
        check(JournalReminders.next(Period.DAY,islandGap,preferred).toLocalTime().equals(preferred),
            "local time restored after half-hour gap");
        check(!JournalReminders.withinDeliveryWindow(now.minusDays(1), now), "one-off expires at boundary");
        check(JournalReminders.withinDeliveryWindow(now.minusDays(1).plusSeconds(1), now), "still eligible before cutoff");
        check(!JournalReminders.withinDeliveryWindow(now.plusSeconds(1), now), "future alert waits");
        // A repeated hour makes subtraction from "now" ambiguous. The expiry
        // belongs to the scheduled local date, independent of the current offset.
        check(JournalReminders.withinDeliveryWindow(repeated, local("2026-04-06T02:15")),
            "the first 02:30 remains eligible until the next 02:30");
        check(!JournalReminders.withinDeliveryWindow(repeated, local("2026-04-06T02:30")),
            "the next 02:30 is the exclusive cutoff");
        check(JournalReminders.withinDeliveryWindow(local("2026-10-03T02:30"), local("2026-10-04T03:10")),
            "a missing cutoff moves forward by the clock change");
        check(!JournalReminders.dueNow(Period.DAY, "2026-10-04", halfPastTwo, local("2026-10-05T02:30")),
            "yesterday's delayed alert cannot overlap today's normal reminder");
        check(JournalReminders.dueNow(Period.DAY, "2026-10-04", halfPastTwo, local("2026-10-05T02:29")),
            "the minute before the next normal reminder stays eligible");
        check(!JournalReminders.dueNow(Period.DAY, "2026-10-04", preferred, islandGap.plusDays(1).minusMinutes(30)),
            "restore normal time after the Lord Howe gap");
        check(JournalReminders.delivery(true, false) == JournalReminders.Delivery.AVAILABLE,
            "no block, including before the first alert");
        check(JournalReminders.delivery(false, false) == JournalReminders.Delivery.APP_OFF,
            "app permission is off");
        check(JournalReminders.delivery(false, true) == JournalReminders.Delivery.APP_OFF,
            "restore app notifications before the category");
        check(JournalReminders.delivery(true, true) == JournalReminders.Delivery.REMINDERS_OFF,
            "only the reminder category is off");
        // The user can select a one-off and several reviews for the same time.
        ZonedDateTime nowForPreview = local("2026-12-30T18:00");
        ZonedDateTime tomorrow = local("2026-12-31T19:00");
        java.time.format.DateTimeFormatter clock = java.time.format.DateTimeFormatter.ofPattern("HH:mm");
        JournalReminders.Preview preview = new JournalReminders.Preview(nowForPreview);
        JournalReminders.Delivery on = JournalReminders.Delivery.AVAILABLE;
        JournalReminders.Delivery blocked = JournalReminders.Delivery.REMINDERS_OFF;
        check(!preview.hasUpcoming() && preview.text(on, clock).equals("Reminders are off."), "empty schedule");
        preview.include("Weekly", tomorrow.plusDays(3));
        check(preview.text(on, clock).startsWith("Next reminder · Weekly"), "single review");
        preview.include("Yearly", tomorrow);
        preview.include("Appointment preparation", tomorrow);
        preview.include("Later", tomorrow.plusMinutes(1));
        String together = preview.text(on, clock);
        check(together.startsWith("Next reminders · Yearly, Appointment preparation"), "all matching labels");
        check(!together.contains("Weekly") && !together.contains("Later"), "exclude later reminders");
        check(together.contains("2026 at 19:00"), "include year and preferred time");
        String paused = preview.text(blocked, clock);
        check(paused.startsWith("Scheduled · ") && paused.contains("Delivery is off"), "no delivery promise");
        check(JournalReminders.saveMessage(blocked).contains("category"), "category only");
        check(JournalReminders.saveMessage(JournalReminders.Delivery.APP_OFF).contains("this app"), "app off");
        check(JournalReminders.saveMessage(on).equals("Reminders saved."), "available save");
        preview.include("Change check-in", nowForPreview);
        check(preview.text(on, clock).equals("Change check-in needs a future date and time."), "expired one-off");
        System.out.println("ReminderScheduleChecks passed " + checks + " checks");
    }
}
