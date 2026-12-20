package au.equinoxsolstice.enchiridion.dev;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.RippleDrawable;
import android.view.*;
import android.widget.*;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.DoubleFunction;
import au.equinoxsolstice.enchiridion.dev.OfflineInsights.Span;

/** Seven real, accessible touch targets, with a separate text value for every bar. */
final class InsightBars extends LinearLayout {
    private static final int INK = 0xff20352f, GREEN = 0xff19634f, MUTED = 0xff51675e;
    private final DateTimeFormatter full = DateTimeFormatter.ofPattern("d MMM uuuu");
    private final DateTimeFormatter shortDate = DateTimeFormatter.ofPattern("d MMM");
    private final DateTimeFormatter day = DateTimeFormatter.ofPattern("d");

    InsightBars(Context context, List<Span> bars, double scale, DoubleFunction<String> display, Consumer<Span> inspect) {
        super(context);
        setOrientation(VERTICAL);
        boolean acrossYears = bars.get(0).start.getYear() != bars.get(bars.size()-1).end.getYear();
        for (Span span : bars) {
            boolean gap = span.logged == 0;
            String value = gap ? "—" : display.apply(span.average);
            LinearLayout hit = new LinearLayout(context);
            hit.setOrientation(VERTICAL);
            hit.setGravity(Gravity.CENTER_VERTICAL);
            hit.setMinimumHeight(dp(48));
            hit.setPadding(dp(5), dp(4), dp(5), dp(5));
            hit.setBackground(new RippleDrawable(ColorStateList.valueOf(0x2419634f), null, null));
            hit.setContentDescription("Inspect " + dates(span, full) + ", " + (gap ? "no log" : value)
                + ", " + coverage(span));
            hit.setFocusable(true);
            hit.setOnClickListener(v -> inspect.accept(span));
            LinearLayout line = new LinearLayout(context);
            line.setGravity(Gravity.CENTER_VERTICAL);
            line.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            hit.addView(line, new LayoutParams(-1, -2));
            String period = dates(span, acrossYears ? full : shortDate);
            if (span.days > 1 && span.start.getYear() == span.end.getYear() && span.start.getMonth() == span.end.getMonth())
                period = span.start.format(day) + "–" + span.end.format(acrossYears ? full : shortDate);
            TextView caption = text(period, MUTED);
            TextView measure = text(value, gap ? MUTED : INK);
            measure.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            measure.setGravity(Gravity.END);
            line.addView(caption, new LayoutParams(0, -2, 3));
            line.addView(measure, new LayoutParams(0, -2, 2));
            TextView arrow = text("›", GREEN);
            arrow.setPadding(dp(7), 0, 0, 0);
            line.addView(arrow);
            ProgressBar bar = new ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal);
            bar.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            bar.setProgressBackgroundTintList(ColorStateList.valueOf(0xffd9e6dc));
            bar.setProgressTintList(ColorStateList.valueOf(GREEN));
            bar.setMax(1000);
            if (gap) bar.setVisibility(INVISIBLE);
            else bar.setProgress((int)Math.round(1000 * span.average / Math.max(scale, 1e-9)));
            hit.addView(bar, new LayoutParams(-1, dp(9)));
            addView(hit, new LayoutParams(-1, -2));
        }
    }

    static String coverage(Span span) {
        return span.logged + " of " + span.days + (span.days == 1 ? " day logged" : " days logged");
    }
    static String dates(Span span, DateTimeFormatter format) {
        return span.start.format(format) + (span.days == 1 ? "" : " – " + span.end.format(format));
    }
    private TextView text(String value, int colour) {
        TextView t = new TextView(getContext());
        t.setText(value); t.setTextSize(14); t.setTextColor(colour);
        return t;
    }
    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }
}
