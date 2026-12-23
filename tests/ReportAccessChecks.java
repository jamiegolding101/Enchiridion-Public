package au.equinoxsolstice.enchiridion.dev;

import java.time.Instant;
import java.util.List;
import static au.equinoxsolstice.enchiridion.dev.ReportAccess.*;

/** Test all times deterministically without waiting or changing a device clock. */
public final class ReportAccessChecks {
    private static final Instant START = Instant.parse("2026-12-24T00:00:00Z");
    private static Instant now = START;
    private static final String OWNER = "sample-owner";
    private static final Recipient SAM = new Recipient("sam", "fern", true);
    private static final String SAMPLE = "Only this fictional edit.";
    private static Membership current = Membership.VERIFIED;
    private static final Directory DIRECTORY = (person, practice) -> {
        if (!person.equals(SAM.person) || !practice.equals(SAM.practice))
            throw new AssertionError("checked visitor instead of original recipient");
        return current;
    };
    private static int checks;

    private static ReportAccess approve(Recipient person, boolean consent, String report) {
        return new ReportAccess(OWNER, person, report, Lifetime.ONE_HOUR, consent, true, () -> now, DIRECTORY);
    }

    private static void check(boolean passed, String reason) {
        if (!passed) throw new AssertionError(reason);
        checks++;
    }

    private static void invalid(Runnable test) {
        try { test.run(); throw new AssertionError("Invalid approval accepted"); }
        catch (IllegalArgumentException expected) { checks++; }
    }

    private static void otherOwner(Runnable test) {
        try { test.run(); throw new AssertionError("Another owner had access"); }
        catch (SecurityException expected) { checks++; }
    }

    private static void checkPracticeChanges() {
        current = Membership.UNAVAILABLE;
        invalid(() -> approve(SAM, true, SAMPLE));
        current = Membership.VERIFIED;
        ReportAccess grant = approve(SAM, true, SAMPLE);
        String link = grant.linkFor(OWNER);
        current = Membership.UNAVAILABLE;
        check(grant.open(link, SAM) == null, "outage blocks previously verified visitor");
        check(grant.status(OWNER) == State.PAUSED, "temporary pause");
        check(grant.linkFor(OWNER) == null && grant.replaceLink(OWNER) == null, "no issuance during outage");
        check(grant.history(OWNER).stream().filter(e -> e.action == Action.CHECK_UNAVAILABLE).count() == 1,
            "repeat status checks do not create duplicate alerts");
        current = Membership.VERIFIED;
        check(SAMPLE.equals(grant.open(link, SAM)), "same practice confirmed before expiry");
        current = Membership.UNAVAILABLE;
        grant.revoke(OWNER);
        current = Membership.VERIFIED;
        check(grant.open(link, SAM) == null && grant.status(OWNER) == State.REVOKED, "revoke while paused");

        for (Membership changed : new Membership[]{Membership.LEFT_PRACTICE, Membership.NO_LONGER_VERIFIED}) {
            grant = approve(SAM, true, SAMPLE);
            link = grant.linkFor(OWNER);
            current = changed;
            check(grant.open(link, SAM) == null, "old verified session rejected");
            check(grant.status(OWNER) == State.ENDED, "membership loss ends grant");
            current = Membership.VERIFIED;
            check(grant.open(link, SAM) == null && grant.replaceLink(OWNER) == null, "return needs fresh consent");
        }
        grant = approve(SAM, true, SAMPLE);
        link = grant.linkFor(OWNER);
        current = null;
        check(grant.open(link, SAM) == null, "missing directory answer");
        now = START.plusSeconds(3600);
        current = Membership.VERIFIED;
        check(grant.open(link, SAM) == null && grant.status(OWNER) == State.EXPIRED, "outage cannot extend consent");
        now = START;
        invalid(() -> new ReportAccess(OWNER, SAM, SAMPLE, Lifetime.ONE_DAY, true, true, () -> now,
            (person, practice) -> { throw new IllegalStateException("offline"); }));
    }

    public static void main(String[] args) {
        checkPracticeChanges();
        Recipient clinic = new Recipient(null, "fern", false);
        Recipient unverified = new Recipient("sam", "fern", false);
        invalid(() -> approve(clinic, true, SAMPLE));
        invalid(() -> approve(unverified, true, SAMPLE));
        invalid(() -> approve(SAM, false, SAMPLE));
        invalid(() -> approve(SAM, true, "   "));
        invalid(() -> approve(SAM, true, "a".repeat(25001)));
        ReportAccess day = new ReportAccess(OWNER, SAM, SAMPLE, Lifetime.ONE_DAY, true, false, () -> now, DIRECTORY);
        ReportAccess week = new ReportAccess(OWNER, SAM, SAMPLE, Lifetime.ONE_WEEK, true, true, () -> now, DIRECTORY);
        check(day.expiresAt.equals(START.plusSeconds(86400)), "24 hours");
        check(week.expiresAt.equals(START.plusSeconds(7 * 86400)), "seven days");
        day.setAlerts(OWNER, true);
        check(day.open(day.linkFor(OWNER), SAM) != null && day.history(OWNER).get(2).alert,
            "alerts can be re-enabled");

        ReportAccess grant = approve(SAM, true, SAMPLE);
        String link = grant.linkFor(OWNER);
        String base = "https://share.equinoxandsolstice.com.au/r/";
        check(link.startsWith(base), "dedicated invitation domain");
        String reference = link.substring(base.length());
        check(java.util.UUID.fromString(reference).toString().equals(reference), "only opaque reference");
        for (String invalid : new String[]{
                null, reference, link.replace("https:", "http:"),
                link.replace("share.", "www."), link.replace("share.", ""),
                link.replace(".au/", ".au.invalid/"), link.replace(".au/", ".au@other.invalid/"),
                link + "?redirect=other", link + "#fragment", link + "/", link.replace("/r/", "/%72/")}) {
            check(grant.open(invalid, SAM) == null, "reject changed invitation");
        }
        check(grant.history(OWNER).size() == 1, "unrecognised links cannot create false alerts");
        otherOwner(() -> grant.replaceLink("other"));
        otherOwner(() -> grant.linkFor("other"));
        otherOwner(() -> grant.status("other"));
        otherOwner(() -> grant.revoke("other"));
        otherOwner(() -> grant.history("other"));
        otherOwner(() -> grant.setAlerts("other", false));
        check(grant.open(link, null) == null, "anonymous visitor");
        check(grant.open(link, clinic) == null, "shared address");
        check(grant.open(link, new Recipient("sam", "elm", true)) == null, "wrong practice");
        check(grant.open(link, new Recipient("jo", "fern", true)) == null, "colleague");
        check(grant.open(link, unverified) == null, "verification withdrawn");
        check(grant.open("different", SAM) == null, "wrong link");
        check(SAMPLE.equals(grant.open(link, SAM)), "approved copy");
        List<Event> previous = grant.history(OWNER);
        check(previous.get(0).action == Action.APPROVED, "consent recorded");
        check(previous.get(1).action == Action.BLOCKED && previous.get(1).alert, "denial alert");
        check(previous.get(previous.size()-1).alert, "open alert");
        grant.setAlerts(OWNER, false);
        grant.open(link, SAM);
        List<Event> current = grant.history(OWNER);
        check(current.size() == previous.size() + 2, "history retained while muted");
        Event muted = current.get(current.size()-1);
        check(muted.action == Action.OPENED && !muted.alert, "muted event");
        grant.revoke(OWNER);
        grant.revoke(OWNER);
        check(grant.replaceLink(OWNER) == null && grant.linkFor(OWNER) == null, "no reissue after revocation");
        check(grant.open(link, SAM) == null, "revoked immediately");
        check(grant.history(OWNER).stream().filter(event -> event.action == Action.REVOKED).count() == 1,
            "repeated revoke recorded once");

        ReportAccess renewed = approve(SAM, true, "Different copy");
        String newLink = renewed.linkFor(OWNER);
        check(renewed.open(link, SAM) == null, "old link cannot open a replacement");
        now = START.plusSeconds(3599);
        check("Different copy".equals(renewed.open(newLink, SAM)), "before deadline");
        String replacement = renewed.replaceLink(OWNER);
        check(renewed.open(newLink, SAM) == null, "old invitation invalidated");
        check(renewed.open(replacement, unverified) == null, "verification still required");
        check("Different copy".equals(renewed.open(replacement, SAM)), "same approved copy");
        now = START.plusSeconds(3600);
        check(renewed.open(replacement, SAM) == null, "replacement still expires at original deadline");
        check(renewed.replaceLink(OWNER) == null, "no reissue after expiry");
        check(renewed.status(OWNER) == State.EXPIRED, "expired state");
        now = START;
        check(renewed.open(replacement, SAM) == null, "clock rollback cannot revive expiry");
        ReportAccess backwards = approve(SAM, true, SAMPLE);
        now = START.minusSeconds(1);
        check(backwards.open(backwards.linkFor(OWNER), SAM) == null, "clock before consent");
        System.out.println("Passed " + checks + " report access checks");
    }
}
