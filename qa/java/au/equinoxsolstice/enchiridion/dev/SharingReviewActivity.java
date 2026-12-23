package au.equinoxsolstice.enchiridion.dev;

import android.app.Activity;
import android.os.Bundle;
import android.view.WindowManager;
import android.widget.*;
import org.json.JSONObject;
import java.util.Date;

/** Private Android trial. Only a signed-in session can request a preview or notices. */
public final class SharingReviewActivity extends Activity {
    private LinearLayout layout;
    CheckBox confirmed, alerts;
    Button submit;
    volatile boolean accepted;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        ScrollView scroll = new ScrollView(this);
        layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setBackgroundColor(0xfff4f8f2);
        int margin = Math.round(24 * getResources().getDisplayMetrics().density);
        layout.setPadding(margin, margin * 2, margin, margin * 2);
        scroll.addView(layout);
        setContentView(scroll);
        label("ENCHIRIDION  /  FICTIONAL TRIAL", 13);
    }

    private void label(String text, int size) {
        TextView view = new TextView(this);
        view.setTextSize(size);
        view.setTextColor(0xff183f33);
        view.setText(text);
        view.setPadding(0, 14, 0, 14);
        layout.addView(view);
    }

    private CheckBox choice(String text) {
        CheckBox box = new CheckBox(this);
        box.setText(text);
        box.setSaveEnabled(false);
        box.setTextColor(0xff183f33);
        layout.addView(box);
        return box;
    }

    private void controls(String title) {
        submit = new Button(this);
        submit.setAllCaps(false);
        submit.setText(title);
        submit.setTextColor(0xffffffff);
        submit.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xff285c49));
        submit.setEnabled(confirmed == null);
        if (confirmed != null) confirmed.setOnCheckedChangeListener((button, checked) -> submit.setEnabled(checked));
        submit.setOnClickListener(view -> {
            if (confirmed == null || confirmed.isChecked()) accepted = true;
        });
        layout.addView(submit);
        Button cancel = new Button(this);
        cancel.setText("Cancel");
        cancel.setOnClickListener(view -> finish());
        layout.addView(cancel);
    }

    void review(JSONObject details, boolean revoke) {
        label(revoke ? "End access?" : "Review before sharing", 26);
        label(details.optString("name") + "  ·  " + details.optString("practice") + " practice", 19);
        label(details.optString("purpose"), 16);
        if (revoke) {
            label("This stops future access. Copies already saved cannot be recalled.", 16);
            confirmed = choice("End this person's access now");
            controls("Revoke access");
        } else {
            label(details.optString("report"), 20);
            label("Only this copy is available for one hour. You can withdraw access at any time.", 16);
            alerts = choice("Notify me in Enchiridion when this report is opened");
            confirmed = choice("I approve this report for this person and purpose");
            controls("Share for one hour");
        }
    }

    void notice(JSONObject event) {
        label("Access notifications", 26);
        String kind = event.optString("kind");
        label("opened".equals(kind) ? "Your shared report was opened."
                : "revoked".equals(kind) ? "You ended access to a report."
                : "Access to a shared report ended.", 19);
        label(java.text.DateFormat.getDateTimeInstance().format(new Date(event.optLong("at"))), 15);
        controls("Mark as read");
    }
}
