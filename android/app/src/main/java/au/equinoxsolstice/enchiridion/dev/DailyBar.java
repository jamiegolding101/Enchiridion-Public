package au.equinoxsolstice.enchiridion.dev;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.*;
import android.view.Gravity;
import android.view.View;
import android.widget.*;

/** Persistent journal and review shortcuts. The keyboard gets a small status / Done row instead. */
final class DailyBar extends LinearLayout {
    private static final int FOREST=0xff195b48, PAPER=0xffedf5ee;
    private final ScrollView scroll;
    private final View[] anchors;
    private final Button[] jumps=new Button[3];
    private final Button done;
    private final TextView status;
    private final Rect bounds=new Rect();
    private final int gap;
    private boolean editing;
    private boolean savePending;
    private boolean readingConfirmation;

    DailyBar(Context context, ScrollView screen, View[] headings, JournalData.Period period, Runnable finish, Runnable retry) {
        super(context);
        scroll=screen;
        anchors=headings.clone();
        gap=dp(6);
        setGravity(Gravity.CENTER_VERTICAL);
        setBackgroundColor(PAPER);
        setPadding(gap,gap,gap,gap);
        setElevation(dp(3));
        String first = period == JournalData.Period.YEAR ? "Quarters"
            : period == JournalData.Period.QUARTER ? "Months" : "Goals";
        String middle = period == JournalData.Period.DAY ? "Quick log" : "Trends";
        String[] labels={first, middle, "Reflect"};
        String[] descriptions={"Jump to " + first.toLowerCase(java.util.Locale.ROOT),
            "Jump to " + middle.toLowerCase(java.util.Locale.ROOT), "Jump to reflection"};
        for(int i=0;i<3;i++) {
            final int index=i;
            jumps[i]=control(labels[i],descriptions[i],()->jump(index),1);
        }
        status = new TextView(context) {
            @Override public CharSequence getAccessibilityClassName() {
                return isClickable() ? Button.class.getName() : TextView.class.getName();
            }
        };
        status.setTextSize(14); status.setPadding(dp(10),0,dp(6),0);
        status.setMinHeight(dp(48)); status.setGravity(Gravity.CENTER_VERTICAL);
        status.setOnClickListener(v->retry.run());
        addView(status,new LayoutParams(0,-2,2));
        done=control("Done","Finish writing",finish,1);
        // Done is an action, not a selected section.
        editing(false);
        scroll.setOnScrollChangeListener((v,x,y,oldX,oldY)->highlight());
        scroll.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->highlight());
    }
    private int dp(int n) {return Math.round(n*getResources().getDisplayMetrics().density);}
    private Button control(String title,String description,Runnable action,int weight) {
        Button button=new Button(getContext());
        button.setText(title);button.setAllCaps(false);button.setTextSize(14);
        button.setContentDescription(description);
        button.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        button.setMinWidth(0);button.setMinimumWidth(0);button.setMinHeight(dp(48));button.setMinimumHeight(dp(48));
        button.setStateListAnimator(null);button.setBackgroundTintList(null);
        int[][] states={{android.R.attr.state_selected},{}};
        button.setTextColor(new ColorStateList(states,new int[]{0xffffffff,FOREST}));
        GradientDrawable fill=new GradientDrawable();fill.setCornerRadius(dp(13));
        fill.setColor(new ColorStateList(states,new int[]{FOREST,PAPER}));
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x3375a48c),fill,null));
        button.setPadding(dp(2),dp(5),dp(2),dp(5));
        button.setOnClickListener(v->action.run());
        addView(button,new LayoutParams(0,-2,weight));
        return button;
    }
    private int start(int index) {
        View card=(View)anchors[index].getParent();
        bounds.set(0,0,card.getWidth(),card.getHeight());
        scroll.offsetDescendantRectToMyCoords(card,bounds);
        return Math.max(0,bounds.top-scroll.getPaddingTop()-gap);
    }
    private void jump(int index) {
        moveToHeading(anchors[index], index == 0 ? 0 : start(index));
    }

    void showLoggedEntries(View heading) {
        bounds.set(0, 0, heading.getWidth(), heading.getHeight());
        scroll.offsetDescendantRectToMyCoords(heading, bounds);
        moveToHeading(heading, Math.max(0, bounds.top - scroll.getPaddingTop() - gap));
    }

    // Keep touch, keyboard and screen-reader navigation together without editing the journal.
    private void moveToHeading(View heading, int offset) {
        scroll.scrollTo(0, offset);
        android.view.accessibility.AccessibilityManager manager =
            getContext().getSystemService(android.view.accessibility.AccessibilityManager.class);
        if (manager != null && manager.isTouchExplorationEnabled()) {
            heading.performAccessibilityAction(
                android.view.accessibility.AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
        } else if (!isInTouchMode()) {
            heading.setFocusable(true);
            heading.requestFocus();
        }
        highlight();
    }
    private void highlight() {
        if(editing || savePending || scroll.getHeight()==0) return;
        int y=scroll.getScrollY()+dp(20);
        int current=y>=start(2) || (!scroll.canScrollVertically(1) && scroll.canScrollVertically(-1)) ? 2 : y>=start(1)?1:0;
        for(int i=0;i<3;i++) jumps[i].setSelected(i==current);
    }
    void editing(boolean active) {
        editing=active;
        readingConfirmation = false;
        updateControls();
    }

    // Keep Retry within reach even after the editor loses focus or the page redraws.
    private void updateControls() {
        boolean showStatus = editing || savePending || readingConfirmation;
        for (Button jump : jumps) jump.setVisibility(showStatus ? GONE : VISIBLE);
        done.setVisibility(editing || readingConfirmation ? VISIBLE : GONE);
        status.setVisibility(showStatus ? VISIBLE : GONE);
        if (!showStatus) highlight();
    }
    void saved(boolean dirty,boolean hasRecord) {
        String label = dirty ? "Save failed. Retry saving" : hasRecord ? "Writing saved" : "Write at your pace";
        if (label.contentEquals(status.getText())) return;

        // Hiding the focused Retry control immediately sends TalkBack to an unrelated
        // button. Keep the confirmation in place until Done or the next edit.
        boolean recovered = savePending && !dirty && hasRecord;
        readingConfirmation = recovered && !editing && status.isAccessibilityFocused();
        savePending = dirty;
        updateControls();
        status.setTextColor(dirty ? 0xff873522 : FOREST);
        status.setAccessibilityLiveRegion(dirty || recovered
            ? ACCESSIBILITY_LIVE_REGION_POLITE : ACCESSIBILITY_LIVE_REGION_NONE);
        status.setClickable(dirty);
        status.setFocusable(dirty);
        status.setText(label);
    }
}
