package au.equinoxsolstice.enchiridion.dev;

import java.util.UUID;

/**
 * Proposed Android invitation format. Only used inside the fictional demo.
 * The public Squarespace site never receives the report reference.
 */
final class ReportInvitation {
    static final String HOST = "share.equinoxandsolstice.com.au";
    private static final String PREFIX = "https://" + HOST + "/r/";

    private final String invitation = PREFIX + UUID.randomUUID();

    String address() {
        return invitation;
    }

    boolean matches(String candidate) {
        // Compare the entire generated address. No aliases, redirect parameters,
        // extra paths or alternate hosts can resolve to this invitation.
        return invitation.equals(candidate);
    }
}
