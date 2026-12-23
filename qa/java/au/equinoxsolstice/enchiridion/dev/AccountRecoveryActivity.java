package au.equinoxsolstice.enchiridion.dev;

import android.app.Activity;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.view.WindowManager;
import android.widget.*;
import org.json.JSONObject;

/** Sharing-account recovery only. This screen never asks for a journal PIN or backup key. */
public final class AccountRecoveryActivity extends Activity {
    EditText account, code, password, confirmation;
    Button submit;
    TextView message;
    volatile boolean completed;
    volatile boolean successful;
    private JSONObject endpoint;
    private LinearLayout form;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        ScrollView scroll = new ScrollView(this);
        form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setBackgroundColor(0xfff4f8f2);
        int gap = Math.round(24 * getResources().getDisplayMetrics().density);
        form.setPadding(gap, gap * 2, gap, gap * 2);
        form.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        scroll.addView(form);
        setContentView(scroll);

        label("ENCHIRIDION  /  FICTIONAL TRIAL", 13);
        label("Recover your sharing account", 26);
        label("Use a spare recovery code and a new test password. This signs you out on all devices. Your journal PIN and backups stay the same.", 16);
        account = field("Account ID", false);
        code = field("Single-use recovery code", true);
        password = field("New test password · 16 or more characters", true);
        confirmation = field("Confirm new password", true);
        message = label("", 16);
        message.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        submit = button("Reset password");
        submit.setEnabled(false);
        submit.setOnClickListener(view -> recover());
        button("Close").setOnClickListener(view -> finish());
        label("Lost all your codes? You need an unused code for this trial. Never enter a real password here.", 14);
    }

    private TextView label(String text, int size) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextColor(0xff183f33);
        view.setTextSize(size);
        view.setPadding(0, 12, 0, 8);
        form.addView(view);
        return view;
    }

    private EditText field(String name, boolean hidden) {
        TextView caption = label(name, 15);
        EditText input = new EditText(this);
        input.setId(View.generateViewId());
        caption.setLabelFor(input.getId());
        input.setSaveEnabled(false);
        input.setSingleLine(true);
        input.setTextColor(0xff183f33);
        input.setInputType(InputType.TYPE_CLASS_TEXT | (hidden
                ? InputType.TYPE_TEXT_VARIATION_PASSWORD : InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS));
        form.addView(input);
        return input;
    }

    private Button button(String text) {
        Button button = new Button(this);
        button.setText(text);
        button.setAllCaps(false);
        button.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xff285c49));
        button.setTextColor(0xffffffff);
        form.addView(button);
        return button;
    }

    void connect(JSONObject server) {
        endpoint = server;
        submit.setEnabled(true);
    }

    private void recover() {
        String id = account.getText().toString().trim();
        String secret = code.getText().toString().trim().toLowerCase(java.util.Locale.ROOT);
        String next = password.getText().toString();
        if (id.isEmpty() || !secret.matches("[a-f0-9]{64}")) {
            message.setText("Enter your account ID and 64-character recovery code.");
            return;
        }
        if (next.length() < 16 || next.length() > 256) {
            message.setText("Choose a password between 16 and 256 characters.");
            return;
        }
        if (!next.equals(confirmation.getText().toString())) {
            message.setText("The passwords do not match.");
            return;
        }
        submit.setEnabled(false);
        message.setText("Checking your code…");
        new Thread(() -> {
            try {
                JSONObject request = new JSONObject().put("id", id).put("code", secret).put("newPassword", next);
                JSONObject response = BackendChecks.post(endpoint, "recover", request, null, 0);
                boolean ok = response.length() == 1 && response.optBoolean("recovered");
                runOnUiThread(() -> showResult(ok, ok
                        ? "Password changed. Sign in again and keep your remaining code safe."
                        : "Recovery failed. Check the account and unused code, or wait a minute and retry."));
            } catch (Exception failure) {
                runOnUiThread(() -> showResult(false,
                        "Could not confirm the change. Try signing in with the new password first."));
            }
        }, "Sharing recovery").start();
    }

    private void showResult(boolean ok, String text) {
        if (isFinishing() || isDestroyed()) return;
        code.setText("");
        password.setText("");
        confirmation.setText("");
        submit.setEnabled(!ok);
        message.setText(text);
        message.requestFocus();
        successful = ok;
        completed = true;
    }
}
