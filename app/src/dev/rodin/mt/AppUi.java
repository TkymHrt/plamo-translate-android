package dev.rodin.mt;

import android.app.Dialog;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Small, system-font-friendly design palette for the translation Activity. */
final class AppUi {
    static final int PANEL_RADIUS = 22;
    static final int PANEL_INSET = 6;
    static final int CONTENT_INSET = 18 - PANEL_INSET;
    enum Emphasis { PRIMARY, OUTLINED, QUIET }
    final Context context;
    final boolean dark;
    final int page, surface, ink, muted, accent, onAccent, soft, stroke, danger, ripple;
    private final float density;

    AppUi(Context context) {
        this.context = context;
        density = context.getResources().getDisplayMetrics().density;
        dark = (context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        page = color("F5F6FB", "10111A");
        surface = color("FFFFFF", "1C1E2B");
        ink = color("191C33", "F3F2FF");
        muted = color("60647A", "B3B6CC");
        accent = color("5147CB", "BBB6FF");
        onAccent = color("FFFFFF", "231B66");
        soft = color("EAE9FF", "282647");
        stroke = color("DFE1EF", "33364B");
        danger = color("AD2934", "FFB5B3");
        ripple = Color.parseColor(dark ? "#30DEDCFF" : "#225147CB");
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

    LinearLayout row() {
        var row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }

    void expand(LinearLayout parent, View view) {
        parent.addView(view, new LinearLayout.LayoutParams(0, -2, 1));
    }

    Dialog screen(String title, View content) {
        var dialog = new Dialog(context, dark ? android.R.style.Theme_Material_NoActionBar
                : android.R.style.Theme_Material_Light_NoActionBar);
        dialog.getWindow().setDecorFitsSystemWindows(false);
        var root = column();
        root.setBackgroundColor(surface);
        root.setFocusableInTouchMode(true);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            var inset = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout()
                    | WindowInsets.Type.ime());
            view.setPadding(inset.left + dp(16), inset.top + dp(8), inset.right + dp(16), inset.bottom);
            return insets;
        });
        var header = row();
        expand(header, heading(title, 20));
        var close = iconButton(R.drawable.ic_clear, "閉じる");
        close.setOnClickListener(v -> dialog.dismiss());
        header.addView(close);
        append(root, header, 0);
        root.addView(content, new LinearLayout.LayoutParams(-1, 0, 1));
        dialog.setContentView(root);
        root.requestFocus();
        return dialog;
    }

    Drawable icon(int id, int size, int tint) {
        var drawable = context.getDrawable(id).mutate();
        drawable.setTint(tint);
        drawable.setBounds(0, 0, dp(size), dp(size));
        return drawable;
    }

    Button iconButton(int id, String description) {
        var button = button("", Emphasis.QUIET);
        button.setContentDescription(description);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(ripple), null, shape(Color.WHITE, 24, 0)));
        button.setCompoundDrawables(icon(id, 24, ink), null, null, null);
        pad(button, 12, 12);
        button.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(48)));
        return button;
    }

    Button action(int id, String label) {
        Button button = button(label, Emphasis.QUIET);
        // Equal insets and concentric corners keep the pressed state parallel to the panel.
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(ripple), null,
                shape(Color.WHITE, PANEL_RADIUS - PANEL_INSET, 0)));
        button.setCompoundDrawables(icon(id, 19, accent), null, null, null);
        button.setCompoundDrawablePadding(dp(6));
        button.setTextSize(14);
        pad(button, CONTENT_INSET, 6);
        return button;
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
        button.setMinHeight(dp(48));
        button.setMinimumHeight(dp(48));
        button.setGravity(Gravity.CENTER);
        button.setStateListAnimator(null);
        boolean primary = emphasis == Emphasis.PRIMARY;
        boolean outlined = emphasis == Emphasis.OUTLINED;
        int[][] states = { {-android.R.attr.state_enabled}, {} };
        button.setTextColor(new ColorStateList(states, new int[] { muted, primary ? onAccent : accent }));
        var background = new android.graphics.drawable.StateListDrawable();
        background.addState(states[0], shape(stroke, 18, 0));
        background.addState(states[1], shape(primary ? accent : outlined ? surface : Color.TRANSPARENT,
                18, outlined ? stroke : 0));
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(ripple), background, shape(Color.WHITE, 18, 0)));
        pad(button, 14, 8);
        return button;
    }
}
