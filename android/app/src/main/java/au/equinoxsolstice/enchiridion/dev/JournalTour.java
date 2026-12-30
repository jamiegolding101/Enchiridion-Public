package au.equinoxsolstice.enchiridion.dev;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

final class JournalTour extends FrameLayout {
    private static final int SURFACE = 0xffedf6ee, GREEN = 0xff19634f, INK = 0xff20352f, BUTTON = 0xffdfede4;
    private final ScrollView journal;
    private final View anchor;
    private final ScrollView popup;
    private final TextView heading;
    private final RectF highlight = new RectF();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path shape = new Path();
    private float pointerX, pointerBase, pointerTip;

    JournalTour(Context context, ScrollView journal, View anchor, String title, String message,
                Runnable back, Runnable close, String nextLabel, Runnable next, String closeLabel, Runnable write) {
        super(context);
        this.journal = journal;
        this.anchor = anchor;
        setWillNotDraw(false);
        setClickable(true);
        setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        if (android.os.Build.VERSION.SDK_INT >= 28) setAccessibilityPaneTitle(title);

        popup = new ScrollView(context);
        popup.setFillViewport(true);
        GradientDrawable background = new GradientDrawable();
        background.setColor(SURFACE);
        background.setCornerRadius(dp(24));
        popup.setBackground(background);
        popup.setElevation(dp(2));
        popup.setClipToOutline(true);
        LinearLayout contents = new LinearLayout(context);
        contents.setOrientation(LinearLayout.VERTICAL);
        contents.setPadding(dp(16), dp(15), dp(16), dp(8));
        popup.addView(contents, new ScrollView.LayoutParams(-1, -2));

        heading = text(contents, title, 21);
        heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        if (android.os.Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        heading.setFocusable(true);
        text(contents, message, 16).setPadding(0, dp(6), 0, dp(7));
        if (write != null) button(contents, "Write now", write, true);
        LinearLayout navigation = new LinearLayout(context);
        navigation.setGravity(Gravity.END);
        android.content.res.Configuration config = getResources().getConfiguration();
        if (config.fontScale >= 1.3f || config.screenWidthDp < 360)
            navigation.setOrientation(LinearLayout.VERTICAL);
        contents.addView(navigation);
        if (back != null) button(navigation, "Back", back, false);
        button(navigation, closeLabel, close, false);
        button(navigation, nextLabel, next, write == null);
        addView(popup, new FrameLayout.LayoutParams(0, 0));
    }

    private int dp(float value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private TextView text(LinearLayout parent, String value, int size) {
        TextView label = new TextView(getContext());
        label.setText(value);
        label.setTextSize(size);
        label.setTextColor(INK);
        parent.addView(label, new LinearLayout.LayoutParams(-1, -2));
        return label;
    }

    private void button(LinearLayout row, String name, Runnable action, boolean primary) {
        Button button = new Button(getContext(), null, primary ? android.R.attr.buttonStyle : android.R.attr.borderlessButtonStyle);
        button.setAllCaps(false);
        button.setText(name);
        button.setTextColor(GREEN);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(dp(5), 0, dp(5), 0);
        if (primary) button.setBackgroundTintList(ColorStateList.valueOf(BUTTON));
        button.setOnClickListener(view -> action.run());
        button.setMinHeight(dp(48));
        row.addView(button, row.getOrientation() == LinearLayout.VERTICAL
            ? new LinearLayout.LayoutParams(-1, -2) : new LinearLayout.LayoutParams(0, -2, 1f));
    }

    @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        post(this::position);
    }

    private void position() {
        if (!isAttachedToWindow() || getWidth() == 0 || !anchor.isShown()) return;
        Rect content = new Rect(0, 0, anchor.getWidth(), anchor.getHeight());
        journal.offsetDescendantRectToMyCoords(anchor, content);
        journal.scrollTo(0, Math.max(0, content.top - journal.getPaddingTop() - dp(25)));
        int top = journal.getPaddingTop() + dp(10);
        int bottom = getHeight() - journal.getPaddingBottom() - dp(10);
        int left = journal.getPaddingLeft() + dp(14);
        int right = getWidth() - journal.getPaddingRight() - dp(14);
        if (bottom <= top || right <= left) return;

        int[] origin = new int[2], target = new int[2];
        getLocationInWindow(origin);
        anchor.getLocationInWindow(target);
        float anchorLeft = target[0] - origin[0], anchorTop = target[1] - origin[1];
        highlight.set(anchorLeft - dp(5), Math.max(top, anchorTop - dp(4)),
            anchorLeft + anchor.getWidth() + dp(5), Math.min(bottom, anchorTop + anchor.getHeight() + dp(4)));

        int width = Math.min(right - left, dp(370));
        popup.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        int naturalHeight = popup.getMeasuredHeight();
        int gap = dp(14);
        int below = (int) (bottom - highlight.bottom) - gap;
        int above = (int) (highlight.top - top) - gap;
        boolean placeBelow = below >= naturalHeight || below >= above;
        int height = Math.min(naturalHeight, Math.max(1, placeBelow ? below : above));
        int bubbleLeft = Math.min(right - width, Math.max(left, Math.round(highlight.centerX() - width / 2f)));
        int bubbleTop = placeBelow ? (int) highlight.bottom + gap : (int) highlight.top - gap - height;
        boolean compact = height < Math.min(naturalHeight, dp(180));
        if (compact) {
            height = Math.min(naturalHeight, bottom - top);
            bubbleTop = top + (bottom - top - height) / 2;
            highlight.setEmpty();
        }
        FrameLayout.LayoutParams layout = new FrameLayout.LayoutParams(width, height);
        layout.leftMargin = bubbleLeft;
        layout.topMargin = bubbleTop;
        popup.setLayoutParams(layout);

        pointerX = Math.min(bubbleLeft + width - dp(24), Math.max(bubbleLeft + dp(24), highlight.centerX()));
        pointerBase = placeBelow ? bubbleTop + dp(2) : bubbleTop + height - dp(2);
        pointerTip = placeBelow ? highlight.bottom + dp(2) : highlight.top - dp(2);
        heading.requestFocus();
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        shape.reset();
        shape.setFillType(Path.FillType.EVEN_ODD);
        shape.addRect(0, 0, getWidth(), getHeight(), Path.Direction.CW);
        if (!highlight.isEmpty()) shape.addRoundRect(highlight, dp(12), dp(12), Path.Direction.CW);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x96203930);
        canvas.drawPath(shape, paint);
        if (highlight.isEmpty()) return;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(2));
        paint.setColor(SURFACE);
        canvas.drawRoundRect(highlight, dp(12), dp(12), paint);
        paint.setStyle(Paint.Style.FILL);
        shape.reset();
        shape.moveTo(pointerX - dp(10), pointerBase);
        shape.lineTo(pointerX, pointerTip);
        shape.lineTo(pointerX + dp(10), pointerBase);
        shape.close();
        canvas.drawPath(shape, paint);
    }
}
