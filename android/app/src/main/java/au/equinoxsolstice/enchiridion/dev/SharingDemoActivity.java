package au.equinoxsolstice.enchiridion.dev;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.List;
import static au.equinoxsolstice.enchiridion.dev.ReportAccess.*;

/** A disconnected rehearsal. This activity never reads journal data or accepts a report from an intent. */
public final class SharingDemoActivity extends Activity {
    private static final String OWNER = "sample-owner";
    private static final String REPORT = "I walked three mornings this week. At my next visit I’d like to discuss my sleep routine.";
    private static final Recipient SAM = new Recipient("sam", "fern", true);
    private static final Recipient JO = new Recipient("jo", "fern", true);
    private static final Recipient INBOX = new Recipient(null, "fern", false);
    private static final int GREEN = 0xff19634f;
    private final DateTimeFormatter dates = DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a z")
        .withZone(ZoneId.systemDefault());
    private LinearLayout page;
    private ReportAccess access;
    private Membership sampleMembership;
    private String currentLink;
    private String previousLink;
    private boolean alerts = true;
    private Instant simulatedTime;
    private AlertDialog preview;
    private final android.os.Handler timer = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable refreshExpiry = () -> {
        if (access == null || isFinishing()) return;
        State current = access.status(OWNER);
        if (current == State.ACTIVE || current == State.PAUSED) {
            scheduleExpiry();
        } else {
            if (preview != null) preview.dismiss();
            manage("");
        }
    };

    // Close a visible sample when its time runs out. The access check also
    // runs on every open, independent of whether this UI callback was delayed.
    private void scheduleExpiry() {
        timer.removeCallbacks(refreshExpiry);
        long delay = Duration.between(now(), access.expiresAt).toMillis();
        timer.postDelayed(refreshExpiry, Math.max(1, delay));
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        review();
    }

    private int dp(int size) {
        return Math.round(size * getResources().getDisplayMetrics().density);
    }

    private void screen(String heading) {
        ScrollView scroll = new ScrollView(this);
        scroll.setOnApplyWindowInsetsListener((view, insets) -> {
            view.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets;
        });
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(22), dp(20), dp(22), dp(30));
        scroll.addView(page);
        setContentView(scroll);
        text("SHARING DEMO", 13, true);
        text(heading, 25, true);
        text("Fictional data only. Nothing leaves this phone. Closing the demo clears its history.", 15, false);
    }

    private TextView text(String value, int size, boolean bold) {
        TextView label = new TextView(this);
        label.setText(value);
        label.setTextSize(size);
        label.setTextColor(bold ? GREEN : 0xff20352f);
        if (bold) label.setTypeface(Typeface.DEFAULT_BOLD);
        label.setPadding(0, dp(6), 0, dp(8));
        page.addView(label);
        return label;
    }

    private Button button(String title, Runnable action) {
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setText(title);
        button.setMinHeight(dp(48));
        button.setOnClickListener(view -> action.run());
        page.addView(button);
        return button;
    }

    private CheckBox option(String title, boolean checked) {
        CheckBox option = new CheckBox(this);
        option.setText(title);
        option.setChecked(checked);
        option.setMinHeight(dp(48));
        page.addView(option);
        return option;
    }

    // 1. Review exactly one snapshot. Changing the choice requires fresh consent.
    private void review() {
        timer.removeCallbacks(refreshExpiry);
        access = null;
        sampleMembership = Membership.VERIFIED;
        currentLink = null;
        previousLink = null;
        simulatedTime = null;
        screen("Review a sample report");
        text("Appointment notes", 18, true);
        text(REPORT, 17, false);
        text("Only this copy is included. Future edits stay private.", 15, false);
        text("Sam Reed · Fern Practice", 18, true);
        text("Verified individual in this example. A shared clinic inbox cannot open the report.", 15, false);
        text("Access lasts for", 17, true);
        RadioGroup duration = new RadioGroup(this);
        page.addView(duration);
        for (Lifetime lifetime : Lifetime.values()) {
            RadioButton choice = new RadioButton(this);
            choice.setId(View.generateViewId());
            choice.setTag(lifetime);
            switch (lifetime) {
                case ONE_HOUR: choice.setText("1 hour"); break;
                case ONE_DAY: choice.setText("24 hours"); break;
                case ONE_WEEK: choice.setText("7 days"); break;
            }
            choice.setMinHeight(dp(48));
            duration.addView(choice);
        }
        duration.check(duration.getChildAt(0).getId());
        CheckBox notify = option("Show access alerts in this demo", true);
        CheckBox consent = option("I approve this sample copy for Sam Reed at Fern Practice", false);
        Button create = button("Create demo link", () -> {
            if (!consent.isChecked() || access != null) return;
            RadioButton selected = duration.findViewById(duration.getCheckedRadioButtonId());
            if (selected == null) return;
            alerts = notify.isChecked();
            access = new ReportAccess(OWNER, SAM, REPORT, (Lifetime) selected.getTag(),
                consent.isChecked(), alerts, this::now, this::checkPractice);
            currentLink = access.linkFor(OWNER);
            manage("");
        });
        create.setEnabled(false);
        consent.setOnCheckedChangeListener((view, checked) -> create.setEnabled(checked));
        duration.setOnCheckedChangeListener((group, id) -> consent.setChecked(false));
        button("Close demo", this::finish);
    }

    private Instant now() {
        return simulatedTime == null ? Instant.now() : simulatedTime;
    }

    private Membership checkPractice(String person, String practice) {
        if (!SAM.person.equals(person) || !SAM.practice.equals(practice)) return Membership.UNAVAILABLE;
        return sampleMembership;
    }

    private void simulateMembership(Membership change) {
        sampleMembership = change;
        manage("");
    }

    // 2. A real recipient would sign in separately. Buttons stand in for that service here.
    private void manage(String notice) {
        screen("Manage access");
        text("Sam Reed · Fern Practice", 18, true);
        State state = access.status(OWNER);
        boolean canRevoke = state == State.ACTIVE || state == State.PAUSED;
        if (canRevoke) {
            scheduleExpiry();
            if (state == State.PAUSED) {
                text("Access paused", 18, true);
                text("We can’t check Sam’s practice right now. The report stays closed until verification succeeds. You can still revoke access.", 15, false);
            }
            text("Expires " + dates.format(access.expiresAt), 16, true);
        } else {
            timer.removeCallbacks(refreshExpiry);
            if (state == State.ENDED) {
                text("Access ended", 18, true);
                text("Sam is no longer verified at Fern Practice. This link cannot be reactivated. Sharing again requires new consent.", 15, false);
            } else text(state == State.REVOKED ? "Access revoked" : "Link expired", 18, true);
        }
        if (!notice.isEmpty()) text(notice, 16, true);
        text("Proposed invitation address", 16, true);
        text(ReportInvitation.HOST, 15, false);
        text("This address is a preview. The public website does not receive the report.", 15, false);
        text("Stopping access prevents future opens. Anyone who already copied the report may still have it.", 15, false);
        if (state == State.ACTIVE) {
            button("Replace demo link", () -> dialog("Replace this link?",
                "The old link will stop working. The recipient, report and expiry will stay the same.", () -> {
                    String replacement = access.replaceLink(OWNER);
                    if (replacement == null) { manage("This link is no longer active."); return; }
                    previousLink = currentLink;
                    currentLink = replacement;
                    manage("Link replaced. The old address no longer works.");
                }));
        }
        if (canRevoke) {
            button("Revoke access", () -> dialog("Revoke access for Sam Reed?",
                "The demo link will stop working immediately.", () -> {
                    access.revoke(OWNER);
                    manage("");
                }));
        }
        option("Show access alerts in this demo", alerts).setOnCheckedChangeListener((view, checked) -> {
            alerts = checked;
            access.setAlerts(OWNER, checked);
            manage("");
        });
        text("Try opening this link", 18, true);
        button("Open as Sam Reed", () -> attempt(currentLink, SAM));
        button("Open as another practitioner", () -> attempt(currentLink, JO));
        button("Open as the clinic inbox", () -> attempt(currentLink, INBOX));
        if (previousLink != null) button("Try the old link", () -> attempt(previousLink, SAM));
        if (canRevoke) {
            text("Test a change in access", 18, true);
            if (state == State.ACTIVE)
                button("Simulate a directory outage", () -> simulateMembership(Membership.UNAVAILABLE));
            else button("Restore directory check", () -> simulateMembership(Membership.VERIFIED));
            button("Sam leaves the practice", () -> simulateMembership(Membership.LEFT_PRACTICE));
            button("Sam loses verification", () -> simulateMembership(Membership.NO_LONGER_VERIFIED));
        }
        if (canRevoke) button("Simulate expiry", () -> {
            simulatedTime = access.expiresAt;
            manage("Demo time advanced to the expiry date.");
        });
        text("Consent and access history", 18, true);
        List<Event> history = access.history(OWNER);
        for (int i = history.size() - 1; i >= 0; i--) {
            Event event = history.get(i);
            text(describe(event.action) + "\n" + dates.format(event.time), 15, false);
        }
        if (!canRevoke) button("Reset demo and clear history", this::review);
        button("Close demo", this::finish);
    }

    private void attempt(String address, Recipient visitor) {
        int before = access.history(OWNER).size();
        String report = access.open(address, visitor);
        List<Event> history = access.history(OWNER);
        Event latest = history.get(history.size() - 1);
        manage(history.size() > before && latest.alert ? "Demo alert · " + describe(latest.action) : "");
        dialog(report == null ? "Access denied" : "Sample report",
            report == null ? "This link is unavailable for this account." : report, null);
    }

    private String describe(Action action) {
        switch (action) {
            case APPROVED: return "Approved appointment notes for Sam Reed at Fern Practice";
            case REPLACED: return "You replaced the invitation link";
            case CHECK_UNAVAILABLE: return "Access paused during a directory outage";
            case CHECK_RESTORED: return "Sam’s practice membership was confirmed again";
            case PRACTICE_LEFT: return "Sam left Fern Practice";
            case VERIFICATION_LOST: return "Sam’s verification ended";
            case BLOCKED: return "Access attempt blocked";
            case OPENED: return "Sam Reed opened the report";
            case REVOKED: return "You revoked access";
            case EXPIRED: return "Link expired";
            case ALERTS_ON: return "Access alerts enabled";
            case ALERTS_OFF: return "Access alerts disabled";
            default: throw new IllegalArgumentException();
        }
    }

    private void dialog(String title, String detail, Runnable confirm) {
        AlertDialog.Builder builder = new AlertDialog.Builder(this).setTitle(title).setMessage(detail);
        if (confirm == null) builder.setPositiveButton("Done", null);
        else builder.setNegativeButton("Cancel", null).setPositiveButton("Confirm", (dialog, which) -> confirm.run());
        preview = builder.create();
        preview.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        preview.show();
    }

    @Override protected void onStop() {
        timer.removeCallbacks(refreshExpiry);
        if (preview != null) preview.dismiss();
        super.onStop();
    }

    @Override protected void onDestroy() {
        timer.removeCallbacks(refreshExpiry);
        super.onDestroy();
    }

    @Override protected void onResume() {
        super.onResume();
        if (access != null) manage("");
    }
}
