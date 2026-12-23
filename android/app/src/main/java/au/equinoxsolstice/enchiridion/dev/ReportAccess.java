package au.equinoxsolstice.enchiridion.dev;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Supplier;

/**
 * Local model of the decisions the sharing service must make.
 * The demo supplies fictional sessions. A future service must obtain identity,
 * practice membership and time independently of the phone requesting access.
 */
final class ReportAccess {
    enum State { ACTIVE, EXPIRED, REVOKED }
    enum Action { APPROVED, REPLACED, OPENED, BLOCKED, REVOKED, EXPIRED, ALERTS_ON, ALERTS_OFF }
    enum Lifetime {
        ONE_HOUR(Duration.ofHours(1)), ONE_DAY(Duration.ofDays(1)), ONE_WEEK(Duration.ofDays(7));
        final Duration duration;
        Lifetime(Duration duration) { this.duration = duration; }
    }

    static final class Recipient {
        final String person;
        final String practice;
        final boolean verifiedIndividual;

        Recipient(String person, String practice, boolean verifiedIndividual) {
            this.person = person;
            this.practice = practice;
            this.verifiedIndividual = verifiedIndividual;
        }

        private boolean eligible() {
            return verifiedIndividual && person != null && !person.trim().isEmpty()
                && practice != null && !practice.trim().isEmpty();
        }

        private boolean matches(Recipient visitor) {
            return visitor != null && visitor.eligible() && person.equals(visitor.person)
                && practice.equals(visitor.practice);
        }
    }

    // No report text or link identifier goes into the activity log.
    static final class Event {
        final Instant time;
        final Action action;
        final boolean alert;

        Event(Instant time, Action action, boolean alert) {
            this.time = time;
            this.action = action;
            this.alert = alert;
        }
    }

    // One approval is for one immutable copy and one person at one practice.
    private final String owner;
    private ReportInvitation invitation = new ReportInvitation();
    private final Supplier<Instant> now;
    private final List<Event> events = new ArrayList<>();
    private final Instant approvedAt;
    final Instant expiresAt;
    final Recipient recipient;
    private String snapshot;
    private State state = State.ACTIVE;
    private boolean alerts;

    ReportAccess(String owner, Recipient recipient, String reviewedCopy, Lifetime lifetime,
                 boolean confirmed, boolean alerts, Supplier<Instant> now) {
        if (!confirmed || owner == null || owner.trim().isEmpty() || recipient == null ||
                !recipient.eligible() || !SummaryShare.valid(reviewedCopy) || lifetime == null)
            throw new IllegalArgumentException("Review the copy, recipient and expiry before approving.");
        this.owner = owner;
        this.recipient = recipient;
        this.snapshot = reviewedCopy;
        this.alerts = alerts;
        this.now = now;
        approvedAt = now.get();
        expiresAt = approvedAt.plus(lifetime.duration);
        events.add(new Event(approvedAt, Action.APPROVED, false));
    }

    private void requireOwner(String account) {
        if (!owner.equals(account)) throw new SecurityException("Owner access required");
    }

    synchronized String linkFor(String account) {
        requireOwner(account);
        return status(account) == State.ACTIVE ? invitation.address() : null;
    }

    // Replace a misplaced invitation without changing what the owner approved.
    // The previous address must stop working before the new one is returned.
    synchronized String replaceLink(String account) {
        requireOwner(account);
        Instant time = now.get();
        checkExpiry(time);
        if (state != State.ACTIVE) return null;
        invitation = new ReportInvitation();
        events.add(new Event(time, Action.REPLACED, false));
        return invitation.address();
    }

    // Expiry is final, including if the clock subsequently moves backwards.
    private void checkExpiry(Instant time) {
        if (state == State.ACTIVE && (time.isBefore(approvedAt) || !time.isBefore(expiresAt))) {
            state = State.EXPIRED;
            snapshot = null;
            events.add(new Event(time, Action.EXPIRED, false));
        }
    }

    synchronized State status(String account) {
        requireOwner(account);
        checkExpiry(now.get());
        return state;
    }

    // Recheck access for every request. A copied link alone cannot release the report.
    // Return the same empty result for every refusal.
    synchronized String open(String presentedLink, Recipient visitor) {
        if (!invitation.matches(presentedLink)) return null;
        Instant time = now.get();
        checkExpiry(time);
        boolean allowed = state == State.ACTIVE && recipient.matches(visitor);
        events.add(new Event(time, allowed ? Action.OPENED : Action.BLOCKED, alerts));
        return allowed ? snapshot : null;
    }

    synchronized void revoke(String account) {
        requireOwner(account);
        Instant time = now.get();
        checkExpiry(time);
        if (state != State.ACTIVE) return;
        state = State.REVOKED;
        snapshot = null;
        events.add(new Event(time, Action.REVOKED, false));
    }

    synchronized void setAlerts(String account, boolean enabled) {
        requireOwner(account);
        if (alerts == enabled) return;
        alerts = enabled;
        events.add(new Event(now.get(), enabled ? Action.ALERTS_ON : Action.ALERTS_OFF, false));
    }

    synchronized List<Event> history(String account) {
        requireOwner(account);
        checkExpiry(now.get());
        return Collections.unmodifiableList(new ArrayList<>(events));
    }
}
