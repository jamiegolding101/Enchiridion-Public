package au.equinoxsolstice.enchiridion.dev;

import static au.equinoxsolstice.enchiridion.dev.JournalData.*;

import android.app.*;
import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.text.*;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Consumer;
import org.json.*;

public final class JournalActivity extends Activity {
    private static final int INK = 0xff20352f, GREEN = 0xff19634f, MUTED = 0xff51675e;
    private static final int PAPER = 0xffb5cbbd, CARD = 0xffc9dbce, WASH = 0xffdfede4, EDGE = 0xff708e7e;
    private static final DateTimeFormatter SHORT_DATE = DateTimeFormatter.ofPattern("d MMM");
    private static final String AI_PROMPT_CLIP = "Enchiridion ChatGPT prompt";
    private static final int MAX_AI_REPLY_LENGTH = 24_000;
    private JournalData data;
    private Period period = Period.DAY;
    private LocalDate date = LocalDate.now();
    private JSONObject note;
    private ScrollView screen;
    private FrameLayout page;
    private JournalTour tourOverlay;
    private Dialog navigationDialog;
    private final List<Dialog> dialogs = new ArrayList<>();
    private final View[] tourAnchors = new View[5];
    private LinearLayout fields;
    private TextView status;
    private boolean dirty, locked;
    private boolean resumed;
    private JournalChatGpt chat;
    java.util.function.Supplier<ChatGptPlanClient> chatFactory = ChatGptPlanClient::new;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        data = new JournalData(this);
        if (state == null) destination(getIntent());
        else {
            period = Period.valueOf(state.getString("period"));
            date = LocalDate.parse(state.getString("date"));
        }
        if (extraLock()) gate(); else open(period, date);
        JournalReminders.ensureScheduled(this);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putString("period", period.name());
        state.putString("date", date.toString());
        super.onSaveInstanceState(state);
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        // The browser link only brings this task forward. OAuth is validated
        // exclusively through the one-time loopback listener.
        if (Intent.ACTION_VIEW.equals(intent.getAction())) return;
        if (dirty && !save()) return;
        if (chat != null) chat.cancel();
        dismissDialogs();
        destination(intent);
        if (locked || extraLock()) { page = null; screen = null; gate(); }
        else open(period, date);
    }

    private void destination(Intent intent) {
        if (!JournalReminders.OPEN.equals(intent.getAction())) return;
        try {
            Period target = Period.valueOf(intent.getStringExtra("period"));
            LocalDate day = LocalDate.parse(intent.getStringExtra("date"));
            period = target;
            date = day;
        } catch (RuntimeException ignored) { }
    }

    private SharedPreferences privacy() { return getSharedPreferences("privacy", MODE_PRIVATE); }
    private boolean extraLock() { return privacy().getBoolean("locked", false); }

    private void gate() {
        dismissTour();
        if (navigationDialog != null) navigationDialog.dismiss();
        for (Dialog dialog : new ArrayList<>(dialogs)) dialog.hide();
        locked = true;
        LinearLayout layout = column();
        layout.setGravity(Gravity.CENTER);
        layout.setPadding(dp(24), dp(24), dp(24), dp(24));
        label(layout, "Enchiridion", 30, true);
        button(layout, "Unlock Enchiridion", () -> {
            Intent prompt = getSystemService(KeyguardManager.class)
                .createConfirmDeviceCredentialIntent("Unlock Enchiridion", "Confirm your phone screen lock");
            if (prompt != null) startActivityForResult(prompt, 2);
            else message("Set up a screen lock on this phone first.");
        });
        setContentView(layout);
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        if (chat != null) chat.foreground(!locked);
    }

    @Override protected void onPause() {
        resumed = false;
        if (chat != null) chat.foreground(false);
        super.onPause();
    }

    @Override protected void onStop() {
        super.onStop();
        if (extraLock() && !locked) gate();
    }

    @Override protected void onActivityResult(int request, int result, Intent intent) {
        super.onActivityResult(request, result, intent);
        if (request != 2 || result != RESULT_OK) return;
        locked = false;
        if (chat != null) chat.foreground(resumed);
        if (page != null && screen != null) setContentView(page);
        else open(period, date);
        for (Dialog dialog : new ArrayList<>(dialogs)) dialog.show();
    }

    private <T extends Dialog> T showDialog(T dialog) {
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialogs.add(dialog);
        dialog.setOnDismissListener(ignored -> dialogs.remove(dialog));
        dialog.show();
        if (locked) dialog.hide();
        return dialog;
    }

    private void dismissDialogs() {
        for (Dialog dialog : new ArrayList<>(dialogs)) dialog.dismiss();
    }

    @Override protected void onDestroy() {
        if (chat != null) chat.cancel();
        dismissDialogs();
        super.onDestroy();
    }

    private void lockSettings() {
        boolean enabled = extraLock();
        showDialog(new AlertDialog.Builder(this).setTitle("App lock")
            .setMessage(enabled ? "Screen lock required when returning." : "Require your phone screen lock when returning?")
            .setNegativeButton("Cancel", null).setPositiveButton(enabled ? "Turn off" : "Turn on", (dialog, which) -> {
                if (!enabled && !getSystemService(KeyguardManager.class).isDeviceSecure()) {
                    message("Set up your phone screen lock first.");
                } else if (!privacy().edit().putBoolean("locked", !enabled).commit()) {
                    message("Setting could not be saved.");
                } else if (!enabled) gate();
            }).create());
    }

    private void open(Period target, LocalDate anchor) {
        if (dirty && !save()) return;
        try { note = data.read(target, anchor); }
        catch (IllegalArgumentException error) { message("This entry could not be read."); return; }
        period = target;
        date = anchor;
        dirty = data.hasDraft(period, date);
        draw();
        if (dirty) save();
        if (period == Period.DAY && !data.settings.getBoolean("tourSeen", false)) tour(0);
    }

    private boolean save() {
        dirty = !data.save(period, date, note);
        status.setText(dirty ? "Save failed · Tap to retry" : "Saved on this phone");
        return !dirty;
    }

    private void refresh() {
        int offset = screen.getScrollY();
        draw();
        screen.post(() -> screen.scrollTo(0, offset));
    }

    private void update() { save(); refresh(); }
    private int dp(float value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private void message(String text) { Toast.makeText(this, text, Toast.LENGTH_LONG).show(); }
    private LinearLayout column() {
        LinearLayout view = new LinearLayout(this);
        view.setOrientation(LinearLayout.VERTICAL);
        return view;
    }
    private LinearLayout row(LinearLayout parent) {
        LinearLayout view = new LinearLayout(this);
        view.setGravity(Gravity.CENTER_VERTICAL);
        parent.addView(view);
        return view;
    }
    private TextView label(LinearLayout parent, String text, int size, boolean bold) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(INK);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        parent.addView(view);
        return view;
    }
    private Button button(LinearLayout parent, String text, Runnable action) {
        Button view = actionButton(text);
        view.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams layout = parent.getOrientation() == LinearLayout.HORIZONTAL
            ? new LinearLayout.LayoutParams(0, -2, 1f) : new LinearLayout.LayoutParams(-1, -2);
        layout.setMargins(dp(2), dp(3), dp(2), dp(3));
        parent.addView(view, layout);
        return view;
    }
    private GradientDrawable surface(int fill, int stroke, int width, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fill);
        shape.setCornerRadius(dp(radius));
        shape.setStroke(dp(width), stroke);
        return shape;
    }

    private android.graphics.drawable.StateListDrawable focusSurface(int fill, int stroke, int radius) {
        android.graphics.drawable.StateListDrawable states = new android.graphics.drawable.StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, surface(fill, GREEN, 2, radius));
        states.addState(new int[0], surface(fill, stroke, 1, radius));
        return states;
    }

    private Button actionButton(String title) {
        Button button = new Button(this);
        button.setText(title);
        button.setAllCaps(false);
        button.setTextSize(15);
        button.setTextColor(GREEN);
        button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setMinHeight(dp(48));
        button.setMinimumHeight(dp(48));
        button.setStateListAnimator(null);
        button.setBackgroundTintList(null);
        button.setBackground(new android.graphics.drawable.RippleDrawable(
            ColorStateList.valueOf(0x2419634f), focusSurface(WASH, 0xffa0bbaa, 13), null));
        button.setPadding(dp(10), dp(6), dp(10), dp(6));
        return button;
    }

    private LinearLayout section(String title) {
        LinearLayout card = column();
        card.setBackground(surface(CARD, 0xff91ac9a, 1, 20));
        card.setPadding(dp(16), dp(14), dp(16), dp(12));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(12);
        fields.addView(card, params);
        TextView heading = label(card, title, 21, true);
        heading.setPadding(0, 0, 0, dp(8));
        if (Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        return card;
    }
    private LinearLayout tourSection(int index, String title) {
        LinearLayout section = section(title);
        tourAnchors[index] = section.getChildAt(0);
        return section;
    }

    private EditText input(LinearLayout layout, String hint, boolean single) {
        EditText field = new EditText(this);
        field.setTextColor(INK);
        field.setHintTextColor(MUTED);
        field.setHint(hint);
        field.setContentDescription(hint);
        field.setTextSize(16);
        field.setSingleLine(single);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            | (single ? 0 : InputType.TYPE_TEXT_FLAG_MULTI_LINE));
        field.setGravity(Gravity.TOP);
        field.setBackgroundTintList(null);
        field.setBackground(focusSurface(WASH, EDGE, 13));
        field.setPadding(dp(12), dp(10), dp(12), dp(10));
        layout.addView(field, new LinearLayout.LayoutParams(-1, -2));
        return field;
    }
    private void writing(LinearLayout card, String key, String title, int lines) {
        label(card, title, 16, true).setPadding(0, dp(9), 0, dp(5));
        EditText input = input(card, "Write here", false);
        input.setContentDescription(title);
        input.setMinLines(lines);
        input.setText(note.optString(key));
        input.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            public void afterTextChanged(Editable text) {}
            public void onTextChanged(CharSequence text, int start, int before, int count) {
                put(note, key, text.toString());
                save();
            }
        });
    }
    private void draw() {
        dismissTour();
        Arrays.fill(tourAnchors, null);
        page = new FrameLayout(this);
        screen = new ScrollView(this);
        screen.setFillViewport(true);
        screen.setBackgroundColor(PAPER);
        fields = column();
        fields.setPadding(dp(16), dp(10), dp(16), dp(28));
        fields.setFocusableInTouchMode(true);
        screen.addView(fields);
        screen.setOnApplyWindowInsetsListener((view, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets pad = insets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                view.setPadding(pad.left, pad.top, pad.right, pad.bottom);
            } else view.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets;
        });
        page.addView(screen, new FrameLayout.LayoutParams(-1, -1));
        setContentView(page);
        LinearLayout header = row(fields);
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.enchiridion_mark);
        header.addView(logo, new LinearLayout.LayoutParams(dp(36), dp(36)));
        TextView title = label(header, "Enchiridion", 22, true);
        title.setPadding(dp(8), 0, 0, 0);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        Button menu = actionButton("Menu");
        menu.setContentDescription("Open navigation and settings");
        menu.setOnClickListener(view -> menu());
        header.addView(menu);
        tourAnchors[4] = menu;
        tourAnchors[2] = menu;
        TextView dateTitle = label(fields, period.title(date), 30, false);
        dateTitle.setTypeface(Typeface.create("serif", Typeface.BOLD));
        dateTitle.setPadding(0, dp(10), 0, dp(2));
        if (Build.VERSION.SDK_INT >= 28) dateTitle.setAccessibilityHeading(true);
        if (period == Period.WEEK) {
            LocalDate start = period.start(date);
            label(fields, start.format(SHORT_DATE) + " – " + start.plusDays(6).format(SHORT_DATE), 15, false);
        }
        LinearLayout statusRow = row(fields);
        status = label(statusRow, dirty ? "Save pending · Tap to retry" :
            data.notes.contains(period.key(date)) ? "Saved on this phone" : "Empty entry", 13, false);
        status.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        Button insights = actionButton("✦  Insights");
        insights.setContentDescription("Insights");
        accent(insights);
        insights.setOnClickListener(v -> { if (!dirty || save()) aiSummaries(null, true); });
        statusRow.addView(insights);
        status.setTextColor(MUTED);
        status.setOnClickListener(view -> { if (dirty) save(); });
        LinearLayout nav = row(fields);
        button(nav, "Previous", () -> open(period, period.shift(date, -1)));
        button(nav, period == Period.DAY ? "Today" : "Current", () -> open(period, LocalDate.now()));
        button(nav, "Next", () -> open(period, period.shift(date, 1)));
        switch (period) {
            case DAY: daily(); break;
            case WEEK: weekly(); break;
            case MONTH: monthly(); break;
            case QUARTER: quarterly(); break;
            case YEAR: yearly(); break;
        }
    }

    private void calendar() {
        LinearLayout content = column();
        content.setPadding(dp(8), dp(4), dp(8), dp(8));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Daily calendar")
            .setView(scroll).setNegativeButton("Close", null).create();
        navigationDialog = dialog;
        calendarMonth(content, date.withDayOfMonth(1), dialog);
        showDialog(dialog);
    }

    private void calendarMonth(LinearLayout content, LocalDate month, Dialog dialog) {
        content.removeAllViews();
        LinearLayout bar = row(content);
        Button previous = actionButton("‹");
        previous.setContentDescription("Previous month");
        previous.setOnClickListener(view -> calendarMonth(content, month.minusMonths(1), dialog));
        bar.addView(previous);
        String monthName = month.format(DateTimeFormatter.ofPattern("MMMM uuuu"));
        TextView heading = label(bar, monthName, 18, true);
        heading.setGravity(Gravity.CENTER);
        heading.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        Button next = actionButton("›");
        next.setContentDescription("Next month");
        next.setOnClickListener(view -> calendarMonth(content, month.plusMonths(1), dialog));
        bar.addView(next);
        LinearLayout weekdays = row(content);
        for (DayOfWeek weekday : DayOfWeek.values()) {
            TextView day = label(weekdays,
                weekday.getDisplayName(java.time.format.TextStyle.SHORT, Locale.getDefault()), 13, true);
            day.setGravity(Gravity.CENTER);
            day.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        }
        int offset = month.getDayOfWeek().getValue() - 1;
        for (int n = 1 - offset; n <= month.lengthOfMonth();) {
            LinearLayout week = row(content);
            for (int col = 0; col < 7; col++, n++) {
                LinearLayout.LayoutParams cell = new LinearLayout.LayoutParams(0, -2, 1);
                if (n < 1 || n > month.lengthOfMonth()) {
                    week.addView(new Space(this), cell);
                    continue;
                }
                LocalDate day = month.withDayOfMonth(n);
                boolean saved = data.hasDailyEntry(day);
                Button pick = actionButton(Integer.toString(n) + (saved ? "\n•" : ""));
                pick.setPadding(0, dp(2), 0, dp(2));
                pick.setSelected(day.equals(date));
                if (day.equals(date)) pick.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
                pick.setContentDescription(day.format(DateTimeFormatter.ofPattern("EEEE d MMMM uuuu"))
                    + (saved ? ", entry saved" : ", empty"));
                pick.setOnClickListener(view -> { dialog.dismiss(); open(Period.DAY, day); });
                week.addView(pick, cell);
            }
        }
        label(content, "•  Saved daily entry", 14, false).setPadding(dp(4), dp(6), 0, 0);
    }

    private LinearLayout form() {
        LinearLayout form = column();
        form.setPadding(dp(22), dp(6), dp(22), 0);
        return form;
    }

    private Spinner picker(LinearLayout form, String description, String[] values) {
        Spinner picker = new Spinner(this);
        picker.setContentDescription(description);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, values);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        picker.setAdapter(adapter);
        form.addView(picker, new LinearLayout.LayoutParams(-1, dp(48)));
        return picker;
    }

    private void editDialog(String title, LinearLayout form, EditText focus, Consumer<AlertDialog> submit) {
        editDialog(title, form, focus, submit, null);
    }

    private void editDialog(String title, LinearLayout form, EditText focus, Consumer<AlertDialog> submit, Runnable remove) {
        AlertDialog.Builder builder = new AlertDialog.Builder(this).setTitle(title).setView(form)
            .setNegativeButton("Cancel", null).setPositiveButton("Save", null);
        if (remove != null) builder.setNeutralButton("Remove", (dialog, which) ->
            showDialog(new AlertDialog.Builder(this).setMessage("Remove this log?")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Remove", (confirmation, action) -> remove.run()).create()));
        AlertDialog dialog = builder.create();
        focus.requestFocus();
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        showDialog(dialog);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> submit.accept(dialog));
        focus.setImeOptions(EditorInfo.IME_ACTION_DONE);
        focus.setOnEditorActionListener((view, event, key) -> {
            if (event != EditorInfo.IME_ACTION_DONE) return false;
            submit.accept(dialog);
            return true;
        });
    }

    private void daily() {
        LinearLayout plan = tourSection(0, "🎯 Goals and intentions");
        writing(plan, "intention", "What is my intention today?", 1);
        if (note.opt("goals") instanceof String) writing(plan, "goals", "Earlier goals for today", 2);
        List<JSONObject> weekly = data.goals(Period.WEEK, date);
        for (JSONObject task : data.goals(Period.DAY, date)) {
            CheckBox box = check(plan, task, linkedText(task, weekly), "done");
            JSONObject local = findGoal("tasks", task.optString("id"));
            if (local != null) {
                box.setOnLongClickListener(view -> {
                    goalEditor("tasks", "Daily goal", "weekly goal", weekly, local);
                    return true;
                });
            }
        }
        button(plan, "Add daily goal", () -> goalEditor("tasks", "Daily goal", "weekly goal", weekly, null));
        if (!weekly.isEmpty()) {
            label(plan, "This week", 15, true);
            for (JSONObject goal : weekly) label(plan, goal.optString("text"), 16, false);
            button(plan, "Open weekly goals", () -> open(Period.WEEK, date));
        }
        if (note.has("step")) writing(plan, "step", "My small step towards this week’s goals", 2);

        quickLog();
        writing(section("✍️ Free writing"), "body", "What’s on my mind?", 4);
        guided(tourSection(3, "🪞 Guided reflection"), new String[][] {
            {"feel", "How did the day go?"},
            {"thanks", "What was I grateful for today?"},
            {"happened", "What happened today?"},
            {"well", "What went well?"},
            {"challenge", "What challenged me, and what did I learn?"},
            {"nourish", "How did movement, food, water and rest affect how I felt?"},
            {"connect", "Who did I connect with?"},
            {"notice", "What did I pause and notice?"},
            {"learn", "What did I learn or practise?"},
            {"give", "What kindness or help did I offer?"},
            {"helped", "What helped me take these steps, and what got in the way?"},
            {"support", "What support, rest or boundary did I need?"},
            {"tomorrow", "What did today teach me about what would help tomorrow?"}
        });
    }

    private void guided(LinearLayout card, String[][] prompts) {
        for (String[] prompt : prompts) writing(card, prompt[0], prompt[1], 2);
    }

    private CheckBox check(LinearLayout card, JSONObject item, String detail, String key) {
        String id = item.optString("id");
        CheckBox check = new CheckBox(this);
        check.setTextColor(INK);
        check.setButtonTintList(ColorStateList.valueOf(GREEN));
        check.setText(item.optString("text") + (detail.isEmpty() ? "" : "\n" + detail));
        JSONObject stored = note.optJSONObject(key);
        check.setChecked(stored != null && stored.optBoolean(id));
        check.setOnCheckedChangeListener((view, checked) -> {
            JSONObject flags = note.optJSONObject(key);
            if (flags == null) {
                flags = new JSONObject();
                put(note, key, flags);
            }
            put(flags, id, checked);
            save();
        });
        card.addView(check);
        return check;
    }

    private String linkedText(JSONObject item, List<JSONObject> links) {
        String id = item.optString("parent");
        for (JSONObject link : links) if (id.equals(link.optString("id"))) return link.optString("text");
        return item.optString("parentText");
    }

    private void goalEditor(String field, String title, String link, List<JSONObject> links, JSONObject existing) {
        LinearLayout form = form();
        EditText text = input(form, title, true);
        if (existing != null) text.setText(existing.optString("text"));
        List<String> names = new ArrayList<>();
        names.add("No linked " + link);
        for (JSONObject item : links) names.add(item.optString("text"));
        Spinner selection = links.isEmpty() ? null : picker(form, "Linked " + link, names.toArray(new String[0]));
        if (selection != null && existing != null) {
            for (int index = 0; index < links.size(); index++) {
                if (existing.optString("parent").equals(links.get(index).optString("id"))) selection.setSelection(index + 1);
            }
        }
        editDialog(title, form, text, dialog -> {
            String value = text.getText().toString().trim();
            if (value.isEmpty()) { text.setError("Enter a goal"); return; }
            int selected = selection == null ? 0 : selection.getSelectedItemPosition();
            JSONObject parent = selected == 0 ? new JSONObject() : links.get(selected - 1);
            JSONObject goal = existing == null ? item(value, "") : existing;
            put(goal, "text", value);
            if (selection != null || existing == null) {
                put(goal, "parent", parent.optString("id"));
                put(goal, "parentText", parent.optString("text"));
            }
            JSONArray goals = array(note, field);
            if (existing == null) goals.put(goal);
            put(note, field, goals);
            dialog.dismiss();
            update();
        });
    }

    private JSONObject findGoal(String field, String id) {
        for (JSONObject goal : objects(array(note, field))) {
            if (id.equals(goal.optString("id"))) return goal;
        }
        return null;
    }

    private void weekly() {
        LinearLayout goals = section("This week’s goals");
        List<JSONObject> active = data.goals(Period.WEEK, date);
        List<JSONObject> currentIntentions = data.intentions(date);
        button(goals, "Add a goal for this week",
            () -> goalEditor("currentGoals", "This week's goal", "monthly intention", currentIntentions, null));
        if (active.isEmpty()) label(goals, "Goals planned in the previous week also appear here.", 15, false);
        for (JSONObject goal : active) {
            String detail = linkedText(goal, currentIntentions);
            int count = data.actionCount(goal.optString("id"), date);
            String progress = count + (count == 1 ? " daily action completed" : " daily actions completed");
            CheckBox box = check(goals, goal, detail.isEmpty() ? progress : detail + " · " + progress, "done");
            JSONObject local = findGoal("currentGoals", goal.optString("id"));
            if (local != null) box.setOnLongClickListener(view -> {
                goalEditor("currentGoals", "This week's goal", "monthly intention", currentIntentions, local);
                return true;
            });
        }
        charts(Period.WEEK);
        LinearLayout review = section("🪞 Weekly reflection");
        String plan = data.read(Period.WEEK, date.minusWeeks(1)).optString("plan");
        if (!plan.isEmpty()) {
            label(review, "Last week’s improvement plan", 15, true);
            label(review, plan, 16, false);
        }
        guided(review, new String[][] {
            {"improved", "Did I improve?"}, {"how", "How did I improve?"},
            {"amount", "How much improvement did I notice?"}, {"further", "How could I improve further?"},
            {"better", "How could I have done better this week?"}, {"plan", "What will I put into practice next week?"}
        });
        writing(review, "body", "Reflection on the past week", 4);
        LinearLayout next = section("Goals for next week");
        LocalDate nextWeek = Period.WEEK.shift(date, 1);
        List<JSONObject> intentions = data.intentions(nextWeek);
        for (JSONObject goal : objects(array(note, "goals"))) {
            String description = linkedText(goal, intentions);
            button(next, goal.optString("text") + (description.isEmpty() ? "" : "\n" + description),
                () -> goalEditor("goals", "Weekly goal", "monthly intention", intentions, goal));
        }
        button(next, "Add a goal for next week", () -> goalEditor("goals", "Weekly goal", "monthly intention", intentions, null));
        monthLink(next, nextWeek);
        LocalDate weekEnd = nextWeek.plusDays(6);
        if (nextWeek.getMonth() != weekEnd.getMonth()) monthLink(next, weekEnd);
    }

    private void monthLink(LinearLayout card, LocalDate day) {
        button(card, day.format(DateTimeFormatter.ofPattern("MMMM")) + " intentions", () -> open(Period.MONTH, day));
    }

    private void monthly() {
        LinearLayout plan = section("🌱 Monthly intentions");
        List<JSONObject> intentions = objects(array(note, "intentions"));
        for (JSONObject intention : intentions) check(plan, intention, "", "intentionsDone");
        button(plan, "Add intention", () -> goalEditor("intentions", "Monthly intention", "", Collections.emptyList(), null));

        LinearLayout goals = section("Goals for this month");
        for (JSONObject goal : objects(array(note, "monthlyGoals"))) {
            CheckBox box = check(goals, goal, linkedText(goal, intentions), "done");
            box.setOnLongClickListener(view -> {
                goalEditor("monthlyGoals", "Monthly goal", "monthly intention", intentions, goal);
                return true;
            });
        }
        button(goals, "Add monthly goal",
            () -> goalEditor("monthlyGoals", "Monthly goal", "monthly intention", intentions, null));

        monthlyWeeklyGoals();
        LinearLayout links = section("Weekly reviews");
        for (LocalDate week = Period.WEEK.start(Period.MONTH.start(date));
             week.isBefore(Period.MONTH.shift(date, 1)); week = week.plusWeeks(1)) {
            reviewLink(links, Period.WEEK, week, "body", "how", "better", "plan");
        }
        charts(Period.MONTH);
        LinearLayout review = section("🪞 Monthly reflection");
        guided(review, new String[][] {
            {"monthReview", "What progress did I make on my goals this month?"},
            {"differences", "What might explain the differences between weeks?"}, {"mitigate", "What could I change to help?"}
        });
        writing(review, "body", "Reflection on the month", 4);
    }

    private void monthlyWeeklyGoals() {
        LinearLayout card = section("Weekly goal achievements");
        Map<String, JSONObject> goals = new LinkedHashMap<>();
        Set<String> completedInWeek = new HashSet<>();
        LocalDate first = Period.MONTH.start(date);
        for (LocalDate week = Period.WEEK.start(first); week.isBefore(first.plusMonths(1)); week = week.plusWeeks(1)) {
            JSONObject review = data.read(Period.WEEK, week);
            for (JSONObject goal : data.goals(Period.WEEK, week)) {
                String id = goal.optString("id");
                if (id.isEmpty()) continue;
                goals.put(id, goal);
                if (completed(review, goal)) completedInWeek.add(id);
            }
        }
        if (goals.isEmpty()) label(card, "Weekly goals appear here when you have one for this month.", 15, false);
        JSONObject results = note.optJSONObject("weeklyAchievements");
        for (Map.Entry<String, JSONObject> entry : goals.entrySet()) {
            String id = entry.getKey();
            String name = entry.getValue().optString("text");
            label(card, name, 16, true);
            RadioGroup choices = new RadioGroup(this);
            choices.setOrientation(getResources().getConfiguration().fontScale > 1.3f
                ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
            RadioButton yes = outcomeChoice(choices, "Achieved", name);
            RadioButton no = outcomeChoice(choices, "Not achieved", name);
            if (results != null && results.has(id)) choices.check(results.optBoolean(id) ? yes.getId() : no.getId());
            else if (completedInWeek.contains(id)) choices.check(yes.getId());
            choices.setOnCheckedChangeListener((group, checked) -> {
                JSONObject stored = note.optJSONObject("weeklyAchievements");
                if (stored == null) { stored = new JSONObject(); put(note, "weeklyAchievements", stored); }
                put(stored, id, checked == yes.getId());
                save();
            });
            card.addView(choices);
        }
    }

    private RadioButton outcomeChoice(RadioGroup group, String title, String goal) {
        RadioButton choice = new RadioButton(this);
        choice.setId(View.generateViewId());
        choice.setText(title);
        choice.setContentDescription(goal + ", " + title);
        choice.setMinHeight(dp(48));
        group.addView(choice);
        return choice;
    }

    private void quarterly() {
        LinearLayout links = section("Review these three months");
        for (int index = 0; index < 3; index++) {
            LocalDate month = Period.QUARTER.start(date).plusMonths(index);
            button(links, Period.MONTH.title(month), () -> open(Period.MONTH, month));
        }
        LinearLayout review = section("🪞 Quarterly reflection");
        writing(review, "quarterReview", "What stands out across these three months?", 2);
        writing(review, "body", "Reflection on the quarter", 4);
    }

    private void yearly() {
        LinearLayout links = section("Quarterly reviews");
        for (int index = 0; index < 4; index++) {
            LocalDate quarter = Period.YEAR.start(date).plusMonths(index * 3L);
            reviewLink(links, Period.QUARTER, quarter, "quarterReview", "body");
        }
        LinearLayout review = section("🪞 Yearly reflection");
        guided(review, new String[][] {
            {"best", "What mattered most this year?"}, {"learnt", "What did I learn about what supported me?"},
            {"next", "What would I like to carry into next year?"}
        });
        writing(review, "body", "Reflection on the year", 4);
    }

    private void reviewLink(LinearLayout card, Period period, LocalDate anchor, String... keys) {
        button(card, period.title(anchor), () -> open(period, anchor));
        JSONObject review = data.read(period, anchor);
        for (String key : keys) {
            String excerpt = review.optString(key).trim();
            if (excerpt.isEmpty()) continue;
            TextView preview = label(card, excerpt, 15, false);
            preview.setMaxLines(3);
            preview.setEllipsize(TextUtils.TruncateAt.END);
            preview.setPadding(dp(8), 0, dp(8), dp(8));
            return;
        }
        label(card, "No reflection yet", 14, false).setPadding(dp(8), 0, dp(8), dp(8));
    }

    private JSONObject habits() { return parse(data.settings.getString("habits", "{}")); }

    private List<String> trackers(boolean hidden) {
        List<String> keys = new ArrayList<>(Arrays.asList(BUILT_INS));
        habits().keys().forEachRemaining(keys::add);
        if (!hidden) keys.removeIf(key -> !data.settings.getBoolean("enabled/" + key, true));
        return keys;
    }

    private String trackerName(String key) { return habits().optString(key, key); }
    private String waterUnit() { return data.settings.getString("waterUnit", "L"); }

    private String unit(String key) {
        switch (key) {
            case "Water": return waterUnit();
            case "Sleep": return "hours";
            case "Mood": return "/ 5";
            case "Energy": return "/ 10";
            case "Exercise": case "Meditation": return "min";
            default: return data.settings.getString("unit/" + key, "count");
        }
    }

    private void quickLog() {
        LinearLayout card = tourSection(1, "🌿 Quick log");
        List<String> enabled = trackers(false);
        if (enabled.isEmpty()) button(card, "Choose trackers", this::trackerMenu);
        int columns = getResources().getConfiguration().fontScale >= 1.5f
            || getResources().getConfiguration().screenWidthDp < 320 ? 1 : 2;
        LinearLayout line = null;
        int index = 0;
        for (String key : enabled) {
            boolean food = key.equals("Food");
            String[] names = food ? new String[]{"Meal", "Snack"} : new String[]{trackerName(key)};
            for (String name : names) {
                if (index % columns == 0) line = row(card);
                Runnable log = key.equals("Socialising") ? this::socialEditor
                    : () -> record(key, -1, food ? name : "");
                Button tile = button(line, name, log);
                tile.getLayoutParams().height = LinearLayout.LayoutParams.MATCH_PARENT;
                tile.setMinHeight(dp(52));
                tile.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
                tile.setPadding(dp(14), dp(9), dp(12), dp(9));
                String tally = trackerTally(key, name);
                if (!tally.isEmpty()) {
                    SpannableString caption = new SpannableString(name + "\n" + tally);
                    caption.setSpan(new android.text.style.RelativeSizeSpan(.86f), name.length() + 1,
                        caption.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    tile.setText(caption);
                }
                tile.setContentDescription("Log " + name + (tally.isEmpty() ? "" : ", " + tally));
                index++;
            }
        }
        if (columns == 2 && index % 2 == 1) line.addView(new Space(this), new LinearLayout.LayoutParams(0, 1, 1));
        loggedEntries(card);
    }

    private String trackerTally(String key, String name) {
        if (key.equals("Socialising")) {
            double answer = socialResult(note);
            if (Double.isNaN(answer)) return "";
            return answer == 1 ? "Yes" : "No";
        }
        double value = JournalData.value(note, key, name);
        if (!Double.isFinite(value)) return "";
        if (key.equals("Food")) return format(value) + " logged";
        return format(displayValue(key, value)) + " " + unit(key);
    }

    private void loggedEntries(LinearLayout card) {
        LinearLayout list = column();
        for (String key : trackers(true)) {
            if (key.equals("Socialising") && !Double.isNaN(socialResult(note))) {
                JSONObject social = note.optJSONObject("social");
                String who = social == null ? "" : social.optString("who");
                String detail = socialResult(note) == 1 ? "Yes" : "No";
                logEntry(list, "Socialising · " + detail + (who.isEmpty() ? "" : " · " + who), this::socialEditor);
                continue;
            }
            JSONArray entries = array(note, key);
            for (int index = 0; index < entries.length(); index++) {
                JSONObject entry = entries.optJSONObject(index);
                if (entry == null) continue;
                int position = index;
                boolean food = key.equals("Food");
                String kind = entry.optString("kind", "Meal");
                String name = food ? kind : trackerName(key);
                String detail = entry.optString("value") + (food ? "" : " " + entry.optString("unit", unit(key)));
                String time = entry.optString("time");
                logEntry(list, name + " · " + detail + (time.isEmpty() ? "" : "   " + time),
                    () -> record(key, position, kind));
            }
        }
        if (list.getChildCount() > 0) {
            label(card, "Logged entries", 15, true).setPadding(0, dp(12), 0, dp(4));
            card.addView(list);
        }
    }

    private void logEntry(LinearLayout list, String text, Runnable edit) {
        Button entry = button(list, text, edit);
        entry.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        entry.setTextSize(14);
        entry.setContentDescription("Edit " + text);
    }

    private void socialEditor() {
        JSONObject old = note.optJSONObject("social");
        LinearLayout form = form();
        RadioGroup answers = new RadioGroup(this);
        answers.setOrientation(LinearLayout.HORIZONTAL);
        RadioButton yes = new RadioButton(this);
        yes.setId(View.generateViewId());
        yes.setText("Yes");
        answers.addView(yes);
        RadioButton no = new RadioButton(this);
        no.setId(View.generateViewId());
        no.setText("No");
        answers.addView(no);
        form.addView(answers);
        EditText who = input(form, "Who was it with? (optional)", true);
        TextView help = label(form, "Separate people or groups with commas.", 14, false);
        double existing = socialResult(note);
        if (!Double.isNaN(existing)) answers.check(existing == 1 ? yes.getId() : no.getId());
        if (old != null) who.setText(old.optString("who"));
        boolean show = answers.getCheckedRadioButtonId() == yes.getId();
        who.setVisibility(show ? View.VISIBLE : View.GONE);
        help.setVisibility(show ? View.VISIBLE : View.GONE);
        answers.setOnCheckedChangeListener((group, id) -> {
            boolean showField = id == yes.getId();
            who.setVisibility(showField ? View.VISIBLE : View.GONE);
            help.setVisibility(showField ? View.VISIBLE : View.GONE);
        });
        AlertDialog.Builder builder = new AlertDialog.Builder(this).setTitle("Did I socialise?")
            .setView(form).setNegativeButton("Cancel", null).setPositiveButton("Save", null);
        if (!Double.isNaN(existing)) builder.setNeutralButton("Remove", (editor, which) ->
            showDialog(new AlertDialog.Builder(this).setMessage("Remove this day's socialising check-in and its contact details?")
                .setNegativeButton("Cancel", null).setPositiveButton("Remove", (confirmation, action) -> {
                    note.remove("social");
                    // Older builds may also have stored this day's check-in as minutes.
                    note.remove("Socialising");
                    update();
                }).create()));
        AlertDialog dialog = builder.create();
        showDialog(dialog);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            int choice = answers.getCheckedRadioButtonId();
            if (choice == View.NO_ID) { message("Choose Yes or No."); return; }
            JSONObject result = new JSONObject();
            put(result, "yes", choice == yes.getId());
            put(result, "who", choice == yes.getId() ? who.getText().toString().trim() : "");
            put(note, "social", result);
            dialog.dismiss();
            update();
        });
    }

    private void record(String key, int index, String kind) {
        JSONArray records = array(note, key);
        JSONObject old = records.optJSONObject(index);
        boolean food = key.equals("Food");
        String unit = old == null ? unit(key) : old.optString("unit", unit(key));
        LinearLayout form = form();
        EditText field = input(form, food ? "What did you have?" : "Amount (" + unit + ")", true);
        if (!food) numeric(field, false);
        if (old != null) {
            field.setText(old.optString("value"));
            field.setSelectAllOnFocus(true);
        }
        Spinner foodKind = food && old != null ? picker(form, "Food type", new String[]{"Meal", "Snack"}) : null;
        if (foodKind != null && kind.equals("Snack")) foodKind.setSelection(1);
        editDialog(food ? kind : trackerName(key), form, field, dialog -> {
            String text = field.getText().toString().trim();
            if (text.isEmpty()) { field.setError("Enter a value"); return; }
            double value = number(text);
            double scale = scale(key);
            if (!food && (!Double.isFinite(value) || value < 0 || (key.equals("Water") && value == 0) ||
                (scale > 0 && (value < 1 || value > scale || value != Math.rint(value))))) {
                field.setError("Check the amount");
                return;
            }
            JSONObject record = old == null ? new JSONObject() : old;
            put(record, "value", text);
            if (food) put(record, "kind", foodKind == null ? kind : foodKind.getSelectedItem());
            else put(record, "unit", unit);
            if (old == null) {
                put(record, "time", LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm")));
                records.put(record);
            }
            put(note, key, records);
            dialog.dismiss();
            update();
        }, old == null ? null : () -> {
            records.remove(index);
            update();
        });
    }

    private void numeric(EditText input, boolean integer) {
        input.setInputType(InputType.TYPE_CLASS_NUMBER | (integer ? 0 : InputType.TYPE_NUMBER_FLAG_DECIMAL));
    }

    private double scale(String key) { return key.equals("Mood") ? 5 : key.equals("Energy") ? 10 : 0; }
    private String targetKey(String key, String kind) { return "target/" + key + "/" + kind; }
    private double target(String key, String kind) { return number(data.settings.getString(targetKey(key, kind), "")); }
    private boolean atMost(String key) { return data.settings.getBoolean("atMost/" + key, false); }

    private String format(double value) {
        java.text.NumberFormat format = java.text.NumberFormat.getNumberInstance();
        format.setMaximumFractionDigits(3);
        return format.format(value);
    }

    private double displayValue(String key, double value) {
        return key.equals("Water") ? value / waterFactor(waterUnit()) : value;
    }

    private void charts(Period review) {
        List<String> keys = trackers(false);
        if (keys.isEmpty()) return;
        LinearLayout legend = section(review == Period.WEEK ? "Compare days" : "Compare weeks");
        label(legend, "✓ Target met   ○ Target missed   — No log", 15, false);
        if (review == Period.MONTH) {
            label(legend, "Bars show daily averages, meal and snack totals, or the share of logged days with social contact.", 14, false);
        }

        List<LocalDate> dates = new ArrayList<>();
        List<List<JSONObject>> groups = new ArrayList<>();
        LocalDate end = review.shift(date, 1);
        for (LocalDate day = review.start(date); day.isBefore(end); day = day.plusDays(1)) {
            if (dates.isEmpty() || review == Period.WEEK || day.getDayOfWeek() == DayOfWeek.MONDAY) {
                dates.add(day);
                groups.add(new ArrayList<>());
            }
            groups.get(groups.size() - 1).add(data.read(Period.DAY, day));
        }
        for (String key : keys) {
            LinearLayout chart = section(trackerName(key));
            if (key.equals("Food")) {
                series(chart, key, "Meal", review, dates, groups);
                series(chart, key, "Snack", review, dates, groups);
            } else if (key.equals("Socialising")) socialChart(chart, review, dates, groups);
            else series(chart, key, "", review, dates, groups);
        }
    }

    private void series(LinearLayout chart, String key, String kind, Period review,
                        List<LocalDate> dates, List<List<JSONObject>> groups) {
        boolean food = key.equals("Food");
        if (food) label(chart, kind + "s", 15, true).setPadding(0, dp(7), 0, 0);
        String unit = food ? "" : " " + unit(key);
        double target = target(key, kind);
        boolean hasTarget = Double.isFinite(target), upper = atMost(key);
        if (hasTarget) label(chart, "Daily target " + (upper ? "≤ " : "≥ ") + format(displayValue(key, target)) + unit, 13, false);
        double max = Math.max(scale(key), hasTarget ? target : 0);
        double[] values = new double[groups.size()];
        String[] outcomes = new String[groups.size()];
        for (int index = 0; index < groups.size(); index++) {
            double total = 0;
            int logged = 0, met = 0;
            for (JSONObject entry : groups.get(index)) {
                double amount = JournalData.value(entry, key, kind);
                if (!Double.isFinite(amount)) continue;
                total += amount;
                logged++;
                if (upper ? amount <= target + 1e-9 : amount >= target - 1e-9) met++;
            }
            values[index] = logged == 0 ? Double.NaN : food ? total : total / logged;
            if (Double.isFinite(values[index])) max = Math.max(max, values[index]);
            outcomes[index] = logged == 0 || !hasTarget ? "" : review == Period.WEEK
                ? (met == logged ? "  ✓" : "  ○") : " · " + met + "/" + logged + " met";
        }
        List<String> captions = captions(review, dates);
        int columnWidth = chartLabelWidth(captions);
        for (int index = 0; index < dates.size(); index++) {
            double value = values[index];
            String detail = Double.isNaN(value) ? "—" : format(displayValue(key, value)) + unit + outcomes[index];
            chartRow(chart, captions.get(index), columnWidth, detail, value / Math.max(max, Double.MIN_NORMAL));
        }
    }

    private List<String> captions(Period review, List<LocalDate> dates) {
        List<String> captions = new ArrayList<>();
        for (LocalDate day : dates) {
            String title = review == Period.WEEK ? day.format(DateTimeFormatter.ofPattern("EEE d"))
                : Period.WEEK.title(day).split(" · ")[0];
            captions.add(title.replace(' ', '\u00a0'));
        }
        return captions;
    }

    private int chartLabelWidth(List<String> captions) {
        TextView probe = new TextView(this);
        probe.setTextSize(14);
        float longest = 0;
        for (String caption : captions) longest = Math.max(longest, probe.getPaint().measureText(caption));
        return (int) Math.ceil(longest) + dp(10);
    }

    private void chartRow(LinearLayout chart, String caption, int columnWidth, String detail, double fraction) {
        LinearLayout line = row(chart);
        TextView date = label(line, caption, 14, false);
        date.setSingleLine(true);
        date.setLayoutParams(new LinearLayout.LayoutParams(columnWidth, -2));
        ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        bar.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        bar.setProgressTintList(ColorStateList.valueOf(GREEN));
        if (Double.isNaN(fraction)) bar.setVisibility(View.INVISIBLE);
        else bar.setProgress((int) Math.round(1000 * fraction));
        line.addView(bar, new LinearLayout.LayoutParams(0, dp(12), 1));
        TextView text = label(line, detail, 14, false);
        text.setPadding(dp(7), dp(4), 0, dp(4));
        text.setMaxWidth(dp(142));
        text.setMaxLines(2);
        text.setEllipsize(TextUtils.TruncateAt.END);
        text.setContentDescription(detail.replace("✓", "target met").replace("○", "target missed").replace("—", "No log"));
    }

    private void socialChart(LinearLayout chart, Period review, List<LocalDate> dates, List<List<JSONObject>> groups) {
        List<String> captions = captions(review, dates);
        int width = chartLabelWidth(captions);
        for (int index = 0; index < dates.size(); index++) {
            int yes = 0, logged = 0;
            for (JSONObject day : groups.get(index)) {
                double answer = socialResult(day);
                if (Double.isNaN(answer)) continue;
                logged++;
                if (answer == 1) yes++;
            }
            String detail = logged == 0 ? "—" : review == Period.WEEK ? (yes == 1 ? "Yes" : "No")
                : yes + "/" + logged + " days";
            chartRow(chart, captions.get(index), width, detail, logged == 0 ? Double.NaN : (double) yes / logged);
        }
        Map<String, Integer> recurring = socialContacts(groups);
        if (!recurring.isEmpty()) {
            label(chart, "Who came up more than once", 15, true).setPadding(0, dp(8), 0, 0);
            recurring.forEach((name, count) -> label(chart, name + " · " + count + " days", 14, false));
            label(chart, "Who else would I like to spend time with?", 14, false);
        }
    }

    private void menu() {
        Dialog drawer = new Dialog(this);
        navigationDialog = drawer;
        drawer.requestWindowFeature(Window.FEATURE_NO_TITLE);
        ScrollView scroll = new ScrollView(this);
        LinearLayout panel = column();
        panel.setBackgroundColor(PAPER);
        panel.setPadding(dp(16), dp(16), dp(16), dp(24));
        scroll.addView(panel);
        label(panel, "Journal", 22, true);
        drawerAction(panel, drawer, "Calendar", this::calendar);
        drawerAction(panel, drawer, "AI summaries", this::aiSummaries);
        for (Period target : Period.values()) {
            Button item = button(panel, target.label, () -> { drawer.dismiss(); open(target, date); });
            item.setSelected(target == period);
            if (target == period) item.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        }
        label(panel, "Settings", 20, true).setPadding(0, dp(16), 0, dp(4));
        drawerAction(panel, drawer, "App tour", () -> {
            if (period != Period.DAY) open(Period.DAY, date);
            if (period == Period.DAY) tour(0);
        });
        drawerAction(panel, drawer, "Measurements", this::measurementSettings);
        drawerAction(panel, drawer, "Trackers and targets", this::trackerMenu);
        drawerAction(panel, drawer, "Add a custom habit", this::addHabit);
        drawerAction(panel, drawer, "Journal reminders", this::reminderSettings);
        drawerAction(panel, drawer, "App lock", this::lockSettings);
        drawer.setContentView(scroll);
        Window window = drawer.getWindow();
        window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(PAPER));
        window.setGravity(Gravity.START | Gravity.TOP);
        window.setLayout(Math.min(dp(320), page.getWidth() * 4 / 5), -1);
        drawer.setCanceledOnTouchOutside(true);
        showDialog(drawer);
    }

    private void drawerAction(LinearLayout panel, Dialog drawer, String label, Runnable action) {
        button(panel, label, () -> { drawer.dismiss(); action.run(); });
    }

    private SharedPreferences aiSettings() { return getSharedPreferences("ai-summaries", MODE_PRIVATE); }

    private JSONArray savedAiSummaries() {
        try { return new JSONArray(aiSettings().getString("summaries", "[]")); }
        catch (JSONException error) { throw new IllegalArgumentException("Could not read saved summaries", error); }
    }

    private void accent(Button button) {
        button.setTextColor(0xffffffff);
        button.setBackground(new android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x44ffffff),
            surface(GREEN, GREEN, 1, 16), null));
    }

    private void aiSummaries() {
        if (dirty && !save()) return;
        aiSummaries(null);
    }

    private void aiSummaries(JSONObject newest) {
        aiSummaries(newest, false);
    }

    private void aiSummaries(JSONObject newest, boolean quick) {
        LinearLayout content = form();
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);
        AlertDialog overview = new AlertDialog.Builder(this).setTitle("AI summaries")
            .setView(scroll).setNegativeButton("Close", null).create();
        if (!aiSettings().getBoolean("enabled", false)) {
            label(content, "Look for patterns in your habits and reflections. Choose which entries to include and review the exact text before sending it to ChatGPT.", 16, false);
            button(content, "Enable AI summaries", () -> enableAiSummaries(overview));
        } else {
            try {
                if (chat == null) chat = new JournalChatGpt(this, aiSettings(), chatFactory);
                chat.foreground(resumed && !locked);
                accountControls(content, overview);
            } catch (Exception error) {
                label(content, "Couldn’t open the saved connection on this phone. Your journal is still available.", 15, false);
            }
            accent(button(content, "Review entire journal", () -> reviewAiPrompt(overview, true, true, true, true)));
            label(content, "All recorded days, habits, writing, goals and reviews through today. Check the preview before sending.", 14, false);
            label(content, "Custom selection", 17, true).setPadding(0, dp(14), 0, dp(2));
            label(content, "Last 30 days unless you select full history.", 14, false);
            CheckBox habits = checkbox(content, "Include habit logs", true);
            CheckBox writing = checkbox(content, "Include daily writing", false);
            CheckBox fullHistory = checkbox(content, "Use full history", false);
            fullHistory.setOnClickListener(view -> {
                if (!fullHistory.isChecked()) return;
                fullHistory.setChecked(false);
                showDialog(new AlertDialog.Builder(this).setTitle("Use full history?")
                    .setMessage("This includes all saved days through today for the categories you select. With writing selected, it also includes goals and period reviews.")
                    .setNegativeButton("Cancel", null).setPositiveButton("Allow full history", (dialog, which) -> fullHistory.setChecked(true))
                    .create());
            });
            button(content, "Generate insights", () -> reviewAiPrompt(overview, fullHistory.isChecked(), habits.isChecked(), writing.isChecked(), false));
            label(content, "Saved summaries", 18, true).setPadding(0, dp(12), 0, dp(4));
            button(content, "Add ChatGPT reply", () -> addAiReply(overview));
            try {
                JSONArray summaries = savedAiSummaries();
                if (summaries.length() == 0) label(content, "No summaries saved yet.", 15, false);
                for (int index = summaries.length() - 1; index >= 0; index--) {
                    JSONObject summary = summaries.optJSONObject(index);
                    if (summary == null) continue;
                    int position = index;
                    label(content, summaryDetails(summary), 14, false);
                    button(content, "View summary", () -> viewAiSummary(overview, summary, position));
                }
            } catch (IllegalArgumentException error) {
                label(content, "Could not read saved summaries. Withdrawing consent will clear the saved data.", 15, false);
            }
            button(content, "Withdraw AI consent", () -> withdrawAiConsent(overview));
        }
        showDialog(overview);
        if (quick && aiSettings().getBoolean("enabled", false) && chat != null && !chat.store.activeId().isEmpty()) {
            reviewAiPrompt(overview, true, true, true, true, true);
        }
        if (newest != null && aiSettings().getBoolean("enabled", false)) {
            viewAiSummary(overview, newest, savedAiSummaries().length() - 1);
        }
    }

    private String summaryDetails(JSONObject summary) {
        String date = summary.optString("date");
        if (!summary.has("model")) return date;
        return date + " · " + summary.optString("model") + "\n" + summary.optString("start") + " to " + summary.optString("end");
    }

    private String accountName(String id) {
        try {
            JSONArray list = chat.store.registrations();
            for (int i = 0; i < list.length(); i++) {
                JSONObject item = list.getJSONObject(i);
                if (id.equals(item.getString("id"))) return chat.displayName(item);
            }
        } catch (Exception ignored) {}
        return "";
    }

    private void accountControls(LinearLayout content, AlertDialog overview) throws Exception {
        String selected = chat.store.activeId();
        JSONArray values = chat.store.registrations();
        label(content, selected.isEmpty() ? "ChatGPT is disconnected" : "Connected · " + accountName(selected), 16, true);
        if (values.length() == 0) {
            button(content, "Connect ChatGPT", () -> connectChat(overview, null));
        } else {
            button(content, "Manage ChatGPT accounts", () -> {
                LinearLayout menu = form();
                ScrollView scroll = new ScrollView(this);
                scroll.addView(menu);
                AlertDialog picker = new AlertDialog.Builder(this).setTitle("ChatGPT accounts")
                    .setView(scroll).setNegativeButton("Close", null).create();
                for (int i = 0; i < values.length(); i++) {
                    JSONObject entry = values.optJSONObject(i);
                    if (entry == null) continue;
                    String id = entry.optString("id");
                    boolean connected = chat.store.connected(id);
                    label(menu, chat.displayName(entry) + (selected.equals(id) ? " · Active" : connected ? "" : " · Signed out"), 16, true);
                    if (connected) {
                        if (!selected.equals(id)) button(menu, "Use this account", () -> {
                            try {
                                chat.cancel();
                                chat.store.activate(id);
                                picker.dismiss();
                                reopenAiSummaries(overview);
                            } catch (Exception failure) { message("Couldn’t switch accounts. Try signing in again."); }
                        });
                        button(menu, "Sign out", () -> {
                            try {
                                chat.disconnect(id, this::message);
                                picker.dismiss();
                                reopenAiSummaries(overview);
                            } catch (Exception failure) { message("Couldn’t confirm sign-out. Please try again."); }
                        });
                    }
                    button(menu, connected ? "Sign in again" : "Sign in", () -> {
                        picker.dismiss();
                        connectChat(overview, entry);
                    });
                }
                button(menu, "Add another account", () -> { picker.dismiss(); connectChat(overview, null); });
                showDialog(picker);
            });
        }
    }

    private void connectChat(AlertDialog overview, JSONObject registration) {
        if (!aiSettings().getBoolean("enabled", false)) return;
        AlertDialog prompt = new AlertDialog.Builder(this).setTitle("Connect ChatGPT")
            .setMessage("Sign in through your browser and allow plan usage. Enchiridion keeps the connection encrypted on this phone. Signing in sends no journal entries. You’ll choose a model and review the text before sending. Check Settings → Usage in ChatGPT for your limits and any credit purchases.")
            .setNegativeButton("Cancel", null).setPositiveButton("Continue with ChatGPT", null).create();
        showDialog(prompt);
        prompt.setOnCancelListener(ignored -> chat.cancel());
        prompt.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(v -> { chat.cancel(); prompt.dismiss(); });
        prompt.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            v.setEnabled(false);
            prompt.setMessage("Finish signing in through your browser, then return here. Your journal stays on this phone.");
            chat.connect(registration, ignored -> {
                prompt.dismiss();
                overview.dismiss();
                aiSummaries(null, true);
            }, error -> {
                prompt.setMessage(error);
                v.setEnabled(true);
            });
        });
    }

    private void directControls(LinearLayout content, AlertDialog overview, AlertDialog dialog, AiSummarySource.Preview preview, boolean quick) {
        String id = chat.store.activeId();
        String account = accountName(id);
        if (account.isEmpty()) return;
        label(content, account, 17, true).setPadding(0, dp(16), 0, dp(4));
        TextView notice = label(content, "Choose a model from your ChatGPT account. Loading models sends no journal data.", 15, false);
        Button load = button(content, "Load ChatGPT models", () -> {});
        Spinner picker = new Spinner(this);
        picker.setContentDescription("ChatGPT model");
        picker.setMinimumHeight(dp(52));
        content.addView(picker, new LinearLayout.LayoutParams(-1, -2));
        Button send = button(content, quick ? "Send entire journal" : "Send to ChatGPT", () -> {});
        Button cancel = button(content, "Cancel request", () -> { chat.cancel(); dialog.dismiss(); });
        accent(send);
        picker.setVisibility(View.GONE); send.setVisibility(View.GONE); cancel.setVisibility(View.GONE);
        load.setOnClickListener(v -> {
            if (!resumed || locked) return;
            load.setEnabled(false);
            cancel.setVisibility(View.VISIBLE);
            notice.setText("Loading models…");
            chat.models(id, choices -> {
                if (!dialog.isShowing()) return;
                load.setVisibility(View.GONE);
                cancel.setVisibility(View.GONE);
                picker.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, choices.names));
                int last = choices.slugs.indexOf(aiSettings().getString("model/" + id, ""));
                if (last >= 0) picker.setSelection(last);
                picker.setVisibility(View.VISIBLE); send.setVisibility(View.VISIBLE);
                notice.setText("Uses your ChatGPT plan and saves one reply here. Credit settings apply.");
                send.setOnClickListener(action -> {
                    int index = picker.getSelectedItemPosition();
                    if (!resumed || locked || index < 0 || index >= choices.slugs.size() || !aiSettings().getBoolean("enabled", false)) return;
                    send.setEnabled(false); picker.setEnabled(false); cancel.setVisibility(View.VISIBLE);
                    notice.setText("Waiting for ChatGPT…");
                    chat.generate(choices, index, preview, number -> {
                        if (preview.requests.count > 1) notice.setText("Reviewing journal · Request " + number + " of " + preview.requests.count);
                    }, reply -> {
                        if (!dialog.isShowing() || !aiSettings().getBoolean("enabled", false)) return;
                        cancel.setVisibility(View.GONE);
                        try {
                            JSONArray summaries = savedAiSummaries();
                            JSONObject entry = new JSONObject();
                            put(entry, "date", LocalDate.now().toString());
                            put(entry, "start", preview.start.toString()); put(entry, "end", preview.end.toString());
                            put(entry, "text", reply); put(entry, "model", choices.slugs.get(index));
                            put(entry, "days", preview.dayCount); put(entry, "reviews", preview.reviewCount);
                            put(entry, "whole", quick);
                            summaries.put(entry);
                            if (!aiSettings().edit().putString("model/" + id, choices.slugs.get(index)).putString("summaries", summaries.toString()).commit())
                                throw new IllegalStateException();
                            dialog.dismiss();
                            overview.dismiss();
                            aiSummaries(entry);
                        } catch (RuntimeException error) {
                            notice.setText("Couldn’t confirm saving. Your reply is shown below. Keep this screen open to read it.\n\n" + reply);
                        }
                    }, error -> {
                        notice.setText(error); send.setEnabled(true); picker.setEnabled(true); cancel.setVisibility(View.GONE);
                    });
                });
            }, error -> {
                notice.setText(error); load.setEnabled(true); cancel.setVisibility(View.GONE);
            });
        });
        if (quick) dialog.setOnShowListener(ignored -> load.performClick());
    }

    private void enableAiSummaries(AlertDialog overview) {
        showDialog(new AlertDialog.Builder(this).setTitle("Enable AI summaries?")
            .setMessage("Enchiridion prepares a preview on your phone. Sending shares that text with OpenAI for processing. A completed reply is saved here. You can withdraw consent to delete local summaries and disconnect. This cannot recall information already sent to OpenAI. Manage provider data and usage in ChatGPT Settings.")
            .setNegativeButton("Cancel", null).setPositiveButton("Enable", (dialog, which) -> {
                if (!aiSettings().edit().putBoolean("enabled", true).commit()) {
                    message("Could not save consent. Please try again.");
                    return;
                }
                reopenAiSummaries(overview);
            }).create());
    }

    private void reviewAiPrompt(AlertDialog overview, boolean fullHistory, boolean habits, boolean writing, boolean quick) {
        reviewAiPrompt(overview, fullHistory, habits, writing, quick, false);
    }

    private void reviewAiPrompt(AlertDialog overview, boolean fullHistory, boolean habits, boolean writing, boolean quick, boolean shortcut) {
        if (!aiSettings().getBoolean("enabled", false)) return;
        if (!habits && !writing) { message("Choose habits, daily writing, or both."); return; }
        AiSummarySource.Preview preview;
        try { preview = AiSummarySource.create(data, LocalDate.now(), fullHistory, habits, writing); }
        catch (IllegalArgumentException error) { message(error.getMessage()); return; }
        LinearLayout content = form();
        LinearLayout coverage = column();
        coverage.setBackground(surface(0xffe3f0e8, 0xffc6ded0, 1, 18));
        coverage.setPadding(dp(16), dp(16), dp(16), dp(16));
        content.addView(coverage, new LinearLayout.LayoutParams(-1, -2));
        DateTimeFormatter stamp = DateTimeFormatter.ofPattern("d MMM uuuu");
        label(coverage, preview.start.format(stamp) + " – " + preview.end.format(stamp), 15, true).setTextColor(GREEN);
        label(coverage, preview.dayCount + (preview.dayCount == 1 ? " day" : " days") + "  ·  "
            + preview.reviewCount + (preview.reviewCount == 1 ? " review" : " reviews"), 23, true).setPadding(0, dp(6), 0, dp(6));
        label(coverage, quick ? "Includes habits, private writing, goals and weekly to yearly reviews through today."
            : habits && writing ? "Habits and journal writing" : habits ? "Habit logs only" : "Journal writing and goals", 14, false);
        if (preview.requests.count > 1) label(content, "Long journal · " + preview.requests.count
            + " ChatGPT requests. Each part is reviewed, then the results are combined. All requests use your plan.", 15, true);
        label(content, quick ? "Sending shares these records with OpenAI. Check for sensitive details or choose a smaller selection."
            : "Check the text below before sharing it with OpenAI.", 14, false).setPadding(0, dp(8), 0, dp(6));
        LinearLayout exact = column();
        if (quick) {
            exact.setVisibility(View.GONE);
            Button expand = button(content, "Preview exact text", () -> {});
            expand.setOnClickListener(v -> {
                boolean show = exact.getVisibility() != View.VISIBLE;
                exact.setVisibility(show ? View.VISIBLE : View.GONE);
                expand.setText(show ? "Hide exact text" : "Preview exact text");
            });
        }
        content.addView(exact, new LinearLayout.LayoutParams(-1, -2));
        TextView text = label(exact, preview.requests.parts.get(0), 14, false);
        text.setTag("ai-prompt-preview");
        if (preview.requests.parts.size() > 1) {
            LinearLayout pages = row(exact);
            int[] index = {0};
            Button previous = button(pages, "Previous part", () -> {});
            Button next = button(pages, "Next part", () -> {});
            Runnable update = () -> {
                text.setText(preview.requests.parts.get(index[0]));
                previous.setEnabled(index[0] > 0);
                next.setEnabled(index[0] < preview.requests.parts.size() - 1);
                exact.requestRectangleOnScreen(new android.graphics.Rect(0,0,1,1));
            };
            previous.setOnClickListener(v -> { --index[0]; update.run(); });
            next.setOnClickListener(v -> { ++index[0]; update.run(); });
            update.run();
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(quick ? "Entire journal" : "Review what you’ll share")
            .setView(scroll).setNegativeButton("Close", null).create();
        if (chat != null && !chat.store.activeId().isEmpty()) {
            directControls(content, overview, dialog, preview, quick);
        } else label(content, "Connect ChatGPT in AI summaries to send directly.", 15, false);
        if (quick) {
            if (shortcut) {
                dialog.setOnCancelListener(ignored -> overview.dismiss());
                dialog.setButton(AlertDialog.BUTTON_NEGATIVE, "Close", (d, which) -> overview.dismiss());
            }
            try {
                JSONArray saved = savedAiSummaries();
                int latest = saved.length() - 1;
                JSONObject summary = saved.optJSONObject(latest);
                if (summary != null) button(content, "View latest summary", () -> {
                    dialog.dismiss();
                    viewAiSummary(overview, summary, latest);
                });
            } catch (IllegalArgumentException ignored) { /* Overview explains unreadable archives. */ }
            button(content, "Saved summaries & options", dialog::dismiss);
        }
        else if (preview.requests.count == 1) {
            label(content, "Share manually", 16, true);
            button(content, "Copy prompt", () -> copyAiPrompt(preview.prompt));
            button(content, "Open ChatGPT", this::openChatGpt);
        }
        showDialog(dialog);
        dialog.setOnDismissListener(ignored -> { dialogs.remove(dialog); if (chat != null) chat.cancel(); });
    }

    private void copyAiPrompt(String prompt) {
        if (!aiSettings().getBoolean("enabled", false)) return;
        getSystemService(android.content.ClipboardManager.class).setPrimaryClip(createAiPromptClip(prompt));
        message("Prompt copied. Paste it into ChatGPT when you’re ready.");
    }

    static ClipData createAiPromptClip(String prompt) {
        ClipData clip = ClipData.newPlainText(AI_PROMPT_CLIP, prompt);
        PersistableBundle extras = new PersistableBundle();
        extras.putBoolean("android.content.extra.IS_SENSITIVE", true);
        clip.getDescription().setExtras(extras);
        return clip;
    }

    private void openChatGpt() {
        if (!aiSettings().getBoolean("enabled", false)) return;
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://chatgpt.com/"))); }
        catch (ActivityNotFoundException error) { message("Open chatgpt.com in a browser to continue."); }
    }

    private void addAiReply(AlertDialog overview) {
        LinearLayout content = form();
        label(content, "Paste the response you want to keep in Enchiridion.", 15, false);
        EditText reply = input(content, "ChatGPT reply", false);
        reply.setMinLines(5);
        reply.setMaxLines(9);
        reply.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        AlertDialog editor = new AlertDialog.Builder(this).setTitle("Add ChatGPT reply").setView(content)
            .setNegativeButton("Cancel", null).setPositiveButton("Save", null).create();
        showDialog(editor);
        editor.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            if (!aiSettings().getBoolean("enabled", false)) return;
            String response = reply.getText().toString().trim();
            if (response.isEmpty()) { reply.setError("Paste a ChatGPT reply first"); return; }
            if (response.length() > MAX_AI_REPLY_LENGTH) { reply.setError("Choose a shorter reply to save"); return; }
            try {
                JSONArray summaries = savedAiSummaries();
                JSONObject entry = new JSONObject();
                put(entry, "date", LocalDate.now().toString());
                put(entry, "text", response);
                summaries.put(entry);
                if (!aiSettings().edit().putString("summaries", summaries.toString()).commit()) {
                    message("Could not save the summary. Please try again.");
                    return;
                }
            } catch (IllegalArgumentException error) {
                message("Could not read saved summaries.");
                return;
            }
            editor.dismiss();
            reopenAiSummaries(overview);
        });
    }

    private void viewAiSummary(AlertDialog overview, JSONObject summary, int position) {
        LinearLayout content = form();
        label(content, summaryDetails(summary), 14, true);
        if (summary.has("days")) label(content, (summary.optBoolean("whole") ? "Entire journal · " : "")
            + summary.optInt("days") + " days · " + summary.optInt("reviews") + " reviews", 15, true);
        Button share = button(content, "Share summary", () -> reviewSummaryCopy(summary, position));
        share.setTextColor(ColorStateList.valueOf(0xffffffff));
        share.setBackground(new android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x44ffffff),
            surface(GREEN, GREEN, 1, 13), null));
        label(content, summary.optString("text"), 16, false);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);
        showDialog(new AlertDialog.Builder(this).setTitle("Saved summary").setView(scroll)
            .setNegativeButton("Close", null).setNeutralButton("Delete summary", (ignored, action) ->
                showDialog(new AlertDialog.Builder(this).setTitle("Delete this summary?")
                    .setNegativeButton("Cancel", null).setPositiveButton("Delete", (dialog, which) -> {
                        if (!aiSettings().getBoolean("enabled", false)) return;
                        try {
                            JSONArray summaries = savedAiSummaries();
                            summaries.remove(position);
                            if (aiSettings().edit().putString("summaries", summaries.toString()).commit()) reopenAiSummaries(overview);
                            else message("Could not delete the summary. Please try again.");
                        } catch (IllegalArgumentException error) { message("Could not read saved summaries."); }
                    }).create())).create());
    }

    private boolean canShare(JSONObject summary, int position) {
        if (!resumed || locked || !aiSettings().getBoolean("enabled", false)) return false;
        try {
            JSONObject stored = savedAiSummaries().optJSONObject(position);
            return stored != null && summary.toString().equals(stored.toString()) && !summary.optString("text").trim().isEmpty();
        } catch (IllegalArgumentException error) { return false; }
    }

    private void reviewSummaryCopy(JSONObject summary, int position) {
        if (!canShare(summary, position)) { message("Reopen the saved summary to share it."); return; }
        LinearLayout content = form();
        label(content, "Share with your care team", 18, true);
        label(content, "Check for errors and remove anything private. Edits affect this copy only. Choose a channel agreed with your healthcare professional and check the recipient before sending.", 15, false);
        EditText copy = input(content, "Summary to share", false);
        copy.setMinLines(5);
        copy.setMaxLines(10);
        copy.setSaveEnabled(false);
        copy.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        copy.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        copy.setText(SummaryShare.draft(summary.optString("text"), summary.optString("date"),
            summary.optString("start"), summary.optString("end")));
        copy.setSelection(0);
        label(content, "Only the text above will be shared. Deleting the original cannot recall shared copies.", 14, false);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);
        AlertDialog editor = new AlertDialog.Builder(this).setTitle("Review shared copy").setView(scroll)
            .setNegativeButton("Cancel", null).setPositiveButton("Choose app", null).create();
        showDialog(editor);
        editor.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (!canShare(summary, position)) { editor.dismiss(); message("Reopen the saved summary to share it."); return; }
            String text = copy.getText().toString();
            if (!SummaryShare.valid(text)) { copy.setError("Enter 1 to 25,000 characters."); return; }
            Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text);
            try {
                startActivity(Intent.createChooser(send, "Share summary"));
                editor.dismiss();
            } catch (ActivityNotFoundException | SecurityException error) {
                message("Couldn’t open sharing. Try another app or cancel.");
            }
        });
    }

    private void withdrawAiConsent(AlertDialog overview) {
        showDialog(new AlertDialog.Builder(this).setTitle("Withdraw AI consent?")
            .setMessage("This stops pending requests, signs out of all connected accounts and deletes saved summaries on this phone. Your journal and habit logs stay here. Account labels are kept for reconnection. Manage information already sent to OpenAI in ChatGPT Settings.")
            .setNegativeButton("Cancel", null).setPositiveButton("Delete summaries and turn off", (dialog, which) -> {
                if (chat != null) chat.cancel();
                if (!aiSettings().edit().clear().commit()) { message("Could not confirm deletion. Please try again."); return; }
                try {
                    if (chat == null) chat = new JournalChatGpt(this, aiSettings(), chatFactory);
                    chat.disconnect(null, this::message);
                } catch (Exception failure) { message("Couldn’t confirm sign-out. Disconnect Enchiridion in ChatGPT Settings."); }
                android.content.ClipboardManager clipboard = getSystemService(android.content.ClipboardManager.class);
                ClipDescription clip = clipboard.getPrimaryClipDescription();
                if (clip != null && AI_PROMPT_CLIP.equals(String.valueOf(clip.getLabel()))) {
                    if (Build.VERSION.SDK_INT >= 28) clipboard.clearPrimaryClip();
                    else clipboard.setPrimaryClip(ClipData.newPlainText("", ""));
                }
                reopenAiSummaries(overview);
            }).create());
    }

    private void reopenAiSummaries(AlertDialog overview) {
        overview.dismiss();
        aiSummaries();
    }

    private void trackerMenu() {
        List<String> keys = trackers(true);
        showDialog(new AlertDialog.Builder(this).setTitle("Trackers and targets")
            .setItems(keys.stream().map(this::trackerName).toArray(String[]::new),
                (dialog, index) -> trackerSettings(keys.get(index))).create());
    }

    private void trackerSettings(String key) {
        LinearLayout form = form();
        CheckBox show = checkbox(form, "Show tracker", data.settings.getBoolean("enabled/" + key, true));
        if (key.equals("Socialising")) {
            showDialog(new AlertDialog.Builder(this).setTitle("Socialising").setView(form)
                .setNegativeButton("Cancel", null).setPositiveButton("Save", (dialog, which) -> {
                    if (data.settings.edit().putBoolean("enabled/" + key, show.isChecked()).commit()) refresh();
                    else message("Settings could not be saved.");
                }).create());
            return;
        }
        Spinner water = key.equals("Water") ? picker(form, "Preferred water unit", WATER_UNITS) : null;
        if (water != null) water.setSelection(Arrays.asList(WATER_UNITS).indexOf(waterUnit()));
        boolean food = key.equals("Food");
        String kind = food ? "Meal" : "";
        EditText amount = input(form, food ? "Meals per day (optional)" : "Daily target (optional)", true);
        numeric(amount, food || scale(key) > 0);
        double current = target(key, kind);
        if (Double.isFinite(current)) amount.setText(decimal(displayValue(key, current)));
        EditText snacks = food ? input(form, "Snacks per day (optional)", true) : null;
        if (snacks != null) {
            numeric(snacks, true);
            double existing = target(key, "Snack");
            if (Double.isFinite(existing)) snacks.setText(decimal(existing));
        }
        if (water != null) water.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            private String last = waterUnit();
            @Override public void onNothingSelected(AdapterView<?> parent) { }
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                String selected = WATER_UNITS[position];
                double typed = number(amount.getText().toString());
                if (!last.equals(selected) && Double.isFinite(typed)) {
                    amount.setText(decimal(litres(typed, last) / waterFactor(selected)));
                }
                last = selected;
                amount.setHint("Daily target in " + selected + " (optional)");
            }
        });
        CheckBox upper = checkbox(form, "Target is a maximum", atMost(key));
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(trackerName(key)).setView(form)
            .setNegativeButton("Cancel", null).setPositiveButton("Save", null).create();
        showDialog(dialog);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            if (!validTarget(amount, food || scale(key) > 0, scale(key)) ||
                (snacks != null && !validTarget(snacks, true, 0))) return;
            String text = amount.getText().toString().trim();
            SharedPreferences.Editor edit = data.settings.edit().putBoolean("enabled/" + key, show.isChecked())
                .putBoolean("atMost/" + key, upper.isChecked());
            if (water != null) {
                String selected = WATER_UNITS[water.getSelectedItemPosition()];
                edit.putString("waterUnit", selected);
                if (!text.isEmpty()) text = Double.toString(litres(number(text), selected));
            }
            edit.putString(targetKey(key, kind), text);
            if (snacks != null) edit.putString(targetKey(key, "Snack"), snacks.getText().toString().trim());
            if (!edit.commit()) { message("Settings could not be saved."); return; }
            dialog.dismiss();
            refresh();
        });
    }

    private String decimal(double number) {
        return java.math.BigDecimal.valueOf(number).setScale(9, java.math.RoundingMode.HALF_UP)
            .stripTrailingZeros().toPlainString();
    }

    private boolean validTarget(EditText field, boolean integer, double max) {
        String raw = field.getText().toString().trim();
        double value = number(raw);
        if (raw.isEmpty() || (Double.isFinite(value) && value >= 0 && (max <= 0 || value <= max)
            && (!integer || value == Math.rint(value)))) return true;
        field.setError("Check the target");
        return false;
    }

    private CheckBox checkbox(LinearLayout form, String text, boolean checked) {
        CheckBox check = new CheckBox(this);
        check.setText(text);
        check.setChecked(checked);
        form.addView(check);
        return check;
    }

    private void addHabit() {
        LinearLayout form = form();
        EditText name = input(form, "Habit name", true);
        EditText measurement = input(form, "Unit, such as drinks or cigarettes", true);
        CheckBox addTask = period == Period.DAY ? checkbox(form, "Add a checkable goal to log this habit", false) : null;
        editDialog("Add custom habit", form, name, dialog -> {
            String text = name.getText().toString().trim();
            if (text.isEmpty()) { name.setError("Enter a habit name"); return; }
            for (String key : trackers(true)) {
                if (trackerName(key).equalsIgnoreCase(text)) { name.setError("A tracker already uses this name"); return; }
            }
            String id = "habit-" + UUID.randomUUID();
            JSONObject habits = habits();
            put(habits, id, text);
            String unit = measurement.getText().toString().trim();
            if (!data.settings.edit().putString("habits", habits.toString())
                .putString("unit/" + id, unit.isEmpty() ? "count" : unit).commit()) {
                message("Habit could not be saved.");
                return;
            }
            if (addTask != null && addTask.isChecked()) {
                JSONArray tasks = array(note, "tasks");
                tasks.put(item("Log " + text, ""));
                put(note, "tasks", tasks);
                update();
            } else refresh();
            dialog.dismiss();
        });
    }

    private void tour(int step) {
        dismissTour();
        if (step == 0) {
            getSystemService(android.view.inputmethod.InputMethodManager.class)
                .hideSoftInputFromWindow(screen.getWindowToken(), 0);
            fields.requestFocus();
        }
        String[] headings = {"Start with today", "Log as you go", "Open a review", "Reflect on the day", "Make it yours"};
        String[] instructions = {
            "Set an intention and add checkable goals. Unfinished daily goals carry forward.",
            "Tap a tracker to log it. Your entries appear underneath. Tap an entry to edit it.",
            "Open Menu to switch journals or choose Calendar to open a daily entry. A dot marks a saved day.",
            "Write freely, or scroll through the reflection questions and type under any that speak to you.",
            "Would you like to change the default water measurement or add a habit?"
        };
        View anchor = tourAnchors[step] == null ? tourAnchors[0] : tourAnchors[step];
        if (anchor == null) return;
        boolean last = step == headings.length - 1;
        tourOverlay = new JournalTour(this, screen, anchor, headings[step], instructions[step],
            step > 0 ? () -> tour(step - 1) : null, () -> closeTour(),
            last ? "Set up" : "Next", last ? () -> { closeTour(); tourSetup(); } : () -> tour(step + 1),
            last ? "Keep settings" : "Skip");
        screen.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        page.addView(tourOverlay, new FrameLayout.LayoutParams(-1, -1));
    }

    private void dismissTour() {
        if (tourOverlay == null) return;
        if (tourOverlay.getParent() instanceof ViewGroup) {
            ((ViewGroup) tourOverlay.getParent()).removeView(tourOverlay);
        }
        if (screen != null) screen.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        tourOverlay = null;
    }

    private void closeTour() {
        data.settings.edit().putBoolean("tourSeen", true).apply();
        dismissTour();
        screen.smoothScrollTo(0, 0);
    }

    @Override public void onBackPressed() {
        if (tourOverlay != null) closeTour();
        else super.onBackPressed();
    }

    private void tourSetup() {
        showDialog(new AlertDialog.Builder(this).setTitle("Set up your trackers")
            .setItems(new String[]{"Change water measurement", "Add a custom habit"}, (dialog, which) -> {
                if (which == 0) measurementSettings();
                else addHabit();
            }).setNegativeButton("Done", null).create());
    }

    private void measurementSettings() {
        showDialog(new AlertDialog.Builder(this).setTitle("Water measurement")
            .setSingleChoiceItems(WATER_UNITS, Arrays.asList(WATER_UNITS).indexOf(waterUnit()), (dialog, which) -> {
                if (!data.settings.edit().putString("waterUnit", WATER_UNITS[which]).commit()) {
                    message("Measurement could not be saved.");
                    return;
                }
                dialog.dismiss();
                refresh();
            }).setNegativeButton("Cancel", null).create());
    }

    private void reminderSettings() {
        LinearLayout form = form();
        label(form, "Choose the journals you want a reminder for. All selected reminders use the same time.", 15, false);
        String[] schedule = {"Every day", "Every Sunday", "Last day of the month",
            "31 Mar, 30 Jun, 30 Sep and 31 Dec", "31 December"};
        CheckBox[] checks = new CheckBox[Period.values().length];
        for (Period item : Period.values()) {
            int index = item.ordinal();
            checks[index] = checkbox(form, item.label + " · " + schedule[index], JournalReminders.enabled(this, item));
        }
        LocalTime[] time = {JournalReminders.time(this)};
        TextView next = label(form, "", 14, false);
        Button changeTime = button(form, "Reminder time · " + reminderTime(time[0]), () -> {});
        Runnable preview = () -> {
            java.time.ZonedDateTime now = java.time.ZonedDateTime.now();
            java.time.ZonedDateTime soonest = null;
            for (Period period : Period.values()) {
                if (!checks[period.ordinal()].isChecked()) continue;
                java.time.ZonedDateTime candidate = JournalReminders.next(period, now, time[0]);
                if (soonest == null || candidate.isBefore(soonest)) soonest = candidate;
            }
            next.setText(soonest == null ? "Reminders are off."
                : "Next reminder · " + soonest.format(DateTimeFormatter.ofPattern("EEE, d MMM")) +
                    " at " + reminderTime(soonest.toLocalTime()));
            changeTime.setEnabled(soonest != null);
        };
        changeTime.setOnClickListener(view -> showDialog(new TimePickerDialog(this, (picker, hour, minute) -> {
            time[0] = LocalTime.of(hour, minute);
            changeTime.setText("Reminder time · " + reminderTime(time[0]));
            preview.run();
        }, time[0].getHour(), time[0].getMinute(), android.text.format.DateFormat.is24HourFormat(this))));
        for (CheckBox check : checks) check.setOnCheckedChangeListener((view, checked) -> preview.run());
        preview.run();

        if (!getSystemService(NotificationManager.class).areNotificationsEnabled()) {
            label(form, "Android notifications are off for this app.", 14, false);
            button(form, "Open Android notification settings", () -> startActivity(
                new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, getPackageName())));
        }
        ScrollView container = new ScrollView(this);
        container.addView(form);
        showDialog(new AlertDialog.Builder(this).setTitle("Journal reminders").setView(container).setNegativeButton("Cancel", null)
            .setPositiveButton("Save reminders", (dialog, which) -> {
                SharedPreferences.Editor edit = data.settings.edit().putString("reminderTime", time[0].toString());
                boolean any = false;
                for (Period item : Period.values()) {
                    boolean checked = checks[item.ordinal()].isChecked();
                    any |= checked;
                    edit.putBoolean("reminder/" + item.name(), checked);
                }
                if (!edit.commit()) { message("Reminders could not be saved."); return; }
                JournalReminders.reschedule(this);
                if (any && Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 3);
                }
            }).create());
    }

    private String reminderTime(LocalTime time) {
        return time.format(DateTimeFormatter.ofPattern(
            android.text.format.DateFormat.is24HourFormat(this) ? "HH:mm" : "h:mm a"));
    }
}
