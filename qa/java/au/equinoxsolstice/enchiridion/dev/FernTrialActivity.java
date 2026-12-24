package au.equinoxsolstice.enchiridion.dev;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.widget.*;
import java.util.Date;
import java.text.DateFormat;

/** Private to BackendQA. The ordinary journal has no entry point into this trial. */
public final class FernTrialActivity extends Activity {
    private LinearLayout content;
    private TextView copy, status;
    CheckBox include, confirm;
    Button action;
    volatile String approvedCopy;
    volatile boolean revoke;
    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        ScrollView page = new ScrollView(this);
        page.setFillViewport(true);
        page.setBackgroundColor(0xfff7f6f0);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(22), dp(42), dp(22), dp(48));
        page.addView(content);
        setContentView(page);
    }

    private TextView label(String text, int size) {
        TextView view = new TextView(this);
        view.setTextSize(size);
        view.setTextColor(0xff173d33);
        view.setText(text);
        view.setPadding(0, dp(6), 0, dp(6));
        content.addView(view);
        return view;
    }

    private CheckBox option(String title) {
        CheckBox view = new CheckBox(this);
        view.setText(title);
        view.setTextColor(0xff173d33);
        view.setButtonTintList(ColorStateList.valueOf(0xff24644f));
        view.setMinHeight(dp(48));
        view.setSaveEnabled(false);
        content.addView(view);
        return view;
    }

    private Button button(String title) {
        Button view = new Button(this);
        view.setAllCaps(false);
        view.setText(title);
        view.setMinHeight(dp(52));
        view.setTextColor(0xffffffff);
        view.setBackgroundTintList(new ColorStateList(
            new int[][] {new int[]{-android.R.attr.state_enabled}, new int[]{}},
            new int[] {0xff61736c, 0xff205844}));
        content.addView(view);
        return view;
    }

    private void header(String name, String code) {
        content.removeAllViews();
        label("ENCHIRIDION   /   FICTIONAL USB TRIAL", 13);
        label(name, 29).setTypeface(Typeface.SERIF);
        label("Sam Reed  ·  Fern Practice", 19).setTypeface(Typeface.DEFAULT_BOLD);
        label("Appointment preparation only", 15);
        label("Computer pairing code   " + code, 17).setTypeface(Typeface.MONOSPACE);
    }

    void preview(String name, String code, String question, String report, long deadline) {
        header(name, code);
        approvedCopy = null;
        revoke = false;
        include = option("Include the seven-day summary");
        copy = label(question, 16);
        GradientDrawable paper = new GradientDrawable();
        paper.setColor(0xffe4eee5);
        paper.setCornerRadius(dp(14));
        copy.setBackground(paper);
        copy.setPadding(dp(16), dp(15), dp(16), dp(15));
        String end = DateFormat.getTimeInstance(DateFormat.SHORT).format(new Date(deadline));
        label("Access lasts up to five minutes and ends when the USB trial closes (by " + end
            + "). Only this fictional copy will be shared.", 15);
        confirm = option("I approve this copy for Sam Reed at Fern Practice");
        action = button("Share with Fern Practice");
        action.setEnabled(false);
        // Changing the copy invalidates the earlier approval.
        include.setOnCheckedChangeListener((box, checked) -> {
            confirm.setChecked(false);
            copy.setText(checked ? report : question);
        });
        confirm.setOnCheckedChangeListener((box, checked) -> action.setEnabled(checked));
        action.setOnClickListener(view -> {
            if (!confirm.isChecked()) return;
            action.setEnabled(false);
            include.setEnabled(false);
            confirm.setEnabled(false);
            action.setText("Sharing…");
            approvedCopy = copy.getText().toString();
        });
        button("Finish trial").setOnClickListener(view -> finish());
    }

    void receipt(String name, String code, long until) {
        header(name, code);
        label("Report shared", 23).setTypeface(Typeface.SERIF);
        label("Access ends by " + DateFormat.getTimeInstance().format(new Date(until))
            + " or when the trial closes.", 16);
        status = label("Waiting for Sam to open this report.", 17);
        label("Ending access stops future reads. It cannot recall copies already saved.", 15);
        confirm = option("End Sam’s access to this report");
        action = button("Withdraw access");
        action.setEnabled(false);
        confirm.setOnCheckedChangeListener((box, checked) -> action.setEnabled(checked));
        action.setOnClickListener(view -> {
            if (!confirm.isChecked()) return;
            action.setEnabled(false);
            confirm.setEnabled(false);
            action.setText("Ending access…");
            revoke = true;
        });
        button("Finish trial and end access").setOnClickListener(view -> finish());
    }

    void opened() {
        status.setText("Sam Reed opened this report at Fern Practice.");
    }

    boolean showsOpened() {
        return status.getText().toString().startsWith("Sam Reed opened");
    }

    void message(String title, String body) {
        content.removeAllViews();
        label("FERN PRACTICE   /   FICTIONAL TRIAL", 13);
        label(title, 26).setTypeface(Typeface.SERIF);
        label(body, 17);
        button("Close").setOnClickListener(view -> finish());
    }
}
