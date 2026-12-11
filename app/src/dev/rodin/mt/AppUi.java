package dev.rodin.mt;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Small, system-font-friendly design palette for the translation Activity. */
final class AppUi {
    enum Emphasis { PRIMARY, OUTLINED, QUIET }
    final Context context;
    final boolean dark;
    final int page, surface, field, ink, muted, accent, onAccent, soft, outline, stroke, danger, ripple;
    private final float density;

    AppUi(Context context) {
        this.context = context;
        density = context.getResources().getDisplayMetrics().density;
        dark = (context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        page = color("F2F6F4", "111A17");
        surface = color("FFFFFF", "1B2723");
        field = color("F9FBFA", "15211C");
        ink = color("162C23", "E6F2EB");
        muted = color("485F54", "B4C9BE");
        accent = color("185D45", "A5DDC0");
        onAccent = color("FFFFFF", "102E22");
        soft = color("E5F3EA", "283E34");
        outline = color("73877D", "768F83");
        stroke = color("D7E4DC", "3A5146");
        danger = color("912F32", "FFB5B3");
        ripple = Color.parseColor(dark ? "#28D9F9E8" : "#24244C39");
    }

    private int color(String day, String night) { return Color.parseColor("#" + (dark ? night : day)); }
    int dp(float value) { return Math.round(value * density); }
    void pad(View view, int h, int v) { view.setPadding(dp(h), dp(v), dp(h), dp(v)); }

    GradientDrawable shape(int fill, int radius, int border) {
        GradientDrawable result = new GradientDrawable();
        result.setColor(fill);
        result.setCornerRadius(dp(radius));
        if (border != 0) result.setStroke(dp(1), border);
        return result;
    }

    LinearLayout column() {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.VERTICAL);
        return row;
    }

    void append(LinearLayout parent, View view, int top) {
        var params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(top);
        parent.addView(view, params);
    }

    void rule(LinearLayout parent) {
        View rule = new View(context);
        rule.setBackgroundColor(stroke);
        rule.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        parent.addView(rule, new LinearLayout.LayoutParams(-1, dp(1)));
    }

    TextView text(String value, int sp, int color) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextSize(sp);
        view.setTextColor(color);
        view.setLineSpacing(dp(2), 1.08f);
        return view;
    }

    TextView heading(String value, int sp) {
        TextView view = text(value, sp, ink);
        view.setTypeface(Typeface.create(Typeface.DEFAULT, 650, false));
        view.setAccessibilityHeading(true);
        return view;
    }

    Button button(String label, Emphasis emphasis) {
        Button button = new Button(context);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(16);
        button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setMinHeight(dp(52));
        button.setMinimumHeight(dp(52));
        button.setGravity(Gravity.CENTER);
        button.setStateListAnimator(null);
        style(button, emphasis);
        return button;
    }

    void style(Button button, Emphasis emphasis) {
        boolean primary = emphasis == Emphasis.PRIMARY;
        boolean outlined = emphasis == Emphasis.OUTLINED;
        int[][] states = { {-android.R.attr.state_enabled}, {} };
        button.setTextColor(new ColorStateList(states, new int[] { muted, primary ? onAccent : accent }));
        var background = new android.graphics.drawable.StateListDrawable();
        background.addState(states[0], shape(soft, 12, outlined ? outline : 0));
        background.addState(states[1], shape(primary ? accent : outlined ? surface : Color.TRANSPARENT,
                12, outlined ? outline : 0));
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(ripple), background, shape(Color.WHITE, 12, 0)));
        pad(button, 14, 8);
    }
}
