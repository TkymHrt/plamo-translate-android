package dev.rodin.mt;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Rect;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.Layout;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import static dev.rodin.mt.AppUi.Emphasis.OUTLINED;
import static dev.rodin.mt.AppUi.Emphasis.PRIMARY;
import static dev.rodin.mt.AppUi.Emphasis.QUIET;
import static dev.rodin.mt.AppUi.CONTENT_INSET;
import static dev.rodin.mt.AppUi.PANEL_INSET;
import static dev.rodin.mt.AppUi.PANEL_RADIUS;

public final class MainActivity extends Activity {
    private static final int PICK_MODEL = 100;
    private final ExecutorService worker = Translator.WORKER;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Translator translator = Translator.SHARED;
    // These fields are owned by the Activity/main thread; native state stays on worker.
    private boolean foreground, completed, truncated, revealPending, imeVisible;
    private Language from, to;
    private AtomicBoolean current;
    private boolean currentIsTranslation;

    private AppUi ui;
    private Dialog picker, settingsDialog, statsDialog;
    private CheckBox debug;
    private Button statsButton;
    private final TextView[] statsValues = new TextView[TranslationStats.LABELS.length];
    private String[] latestStats;
    private TextView stateLabel;
    private Translator.Form form;
    private LinearLayout root, setup, editor, sourcePanel, resultSection, statusPanel, footer, actions;
    private ScrollView scroll;
    private CheckBox stream;
    private EditText input;
    private TextView count, status, output, outputTitle;
    private ProgressBar progress;
    private Button start, cancel, add, download, replace, copy, share, swap, settings, paste, clear, sourceButton, targetButton;

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        ui = new AppUi(this);
        var prefs = getPreferences(MODE_PRIVATE);
        from = Language.find(saved == null ? prefs.getString("from", "ja") : saved.getString("from"), Language.JA);
        to = Language.find(saved == null ? prefs.getString("to", "en") : saved.getString("to"), Language.EN);
        if (to == Language.AUTO || to == from) to = from == Language.EN ? Language.JA : Language.EN;
        getWindow().setDecorFitsSystemWindows(false);
        root = ui.column();
        root.setBackgroundColor(ui.page);
        root.setFocusableInTouchMode(true);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            var bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            var ime = insets.getInsets(WindowInsets.Type.ime());
            view.setPadding(bars.left, bars.top, bars.right, Math.max(bars.bottom, ime.bottom));
            boolean showing = insets.isVisible(WindowInsets.Type.ime());
            if (showing && !imeVisible) {
                // After the IME resize, bring more than the cursor line into the remaining viewport.
                input.postDelayed(() -> {
                    if (foreground && imeVisible && input.hasFocus()) {
                        int height = Math.min(input.getHeight(), scroll.getHeight() - ui.dp(12));
                        if (height > 0) input.requestRectangleOnScreen(new Rect(0, 0, input.getWidth(), height), true);
                    }
                }, 220);
            }
            imeVisible = showing;
            if (resultSection != null) updateResultVisibility();
            return insets;
        });
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        var body = ui.column();
        body.setPadding(ui.dp(16), ui.dp(8), ui.dp(16), ui.dp(20));
        scroll.addView(centered(body));

        var header = ui.row();
        var mark = new ImageView(this);
        mark.setImageResource(R.drawable.mark);
        header.addView(mark);
        var title = ui.heading("端末翻訳", 21);
        ui.pad(title, 10, 0);
        ui.expand(header, title);
        settings = ui.iconButton(R.drawable.ic_settings, "設定を開く");
        header.addView(settings);
        ui.append(body, header, 0);
        buildSettings();
        buildSetup(body);
        buildEditor(body);
        buildFooter();
        buildStats();
        setContentView(root);
        root.requestFocus();
        root.requestApplyInsets();
        if (saved != null) {
            String[] retained = (String[])getLastNonConfigurationInstance();
            input.setText(retained == null ? saved.getString("draft", "") : retained[0]);
            String previous = retained == null ? saved.getString("result", "") : retained[1];
            if (!previous.isEmpty()) {
                completed = true;
                output.setText(previous);
                truncated = saved.getBoolean("truncated");
                if (truncated) showLimit();
            }
            if (saved.getBoolean("settings_open") && Model.ready(this)) settingsDialog.show();
            if (debug.isChecked() && completed) setStats(saved.getStringArray("stats"));
        } else {
            Intent intent = getIntent();
            String key = Intent.ACTION_PROCESS_TEXT.equals(intent.getAction()) ? Intent.EXTRA_PROCESS_TEXT
                    : Intent.ACTION_SEND.equals(intent.getAction()) ? Intent.EXTRA_TEXT : null;
            CharSequence shared = key == null ? null : intent.getCharSequenceExtra(key);
            if (shared != null) input.setText(shared.toString());
        }
        updateDirection();
        refresh();
    }

    private FrameLayout centered(LinearLayout content) {
        FrameLayout outer = new FrameLayout(this);
        outer.addView(content, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        outer.addOnLayoutChangeListener((view, l, t, r, b, ol, ot, or, ob) -> {
            int width = Math.min(r - l, ui.dp(640));
            var params = content.getLayoutParams();
            if (width > 0 && params.width != width) {
                params.width = width;
                content.setLayoutParams(params);
            }
        });
        return outer;
    }

    private void buildSetup(LinearLayout body) {
        setup = ui.column();
        setup.setBackground(ui.shape(ui.surface, 22, ui.stroke));
        ui.pad(setup, 20, 24);
        ui.append(body, setup, 20);
        ui.append(setup, ui.heading("モデルを取り込む", 20), 0);
        ui.append(setup, ui.text("初回のみ、翻訳用のファイル（約573 MB）が必要です。端末に保存した次のファイルを選んでください。", 15, ui.muted), 8);
        var filename = ui.text(Model.DOWNLOAD_NAME, 14, ui.ink);
        filename.setTextIsSelectable(true);
        ui.append(setup, filename, 8);
        add = ui.button("GGUFファイルを選ぶ", PRIMARY);
        add.setOnClickListener(v -> pickModel());
        ui.append(setup, add, 16);
        download = ui.button("公式の配布ページを開く", QUIET);
        download.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(Model.DOWNLOAD_PAGE)));
            } catch (android.content.ActivityNotFoundException e) {
                showStatus("配布ページを開けません。ブラウザを有効にしてください。", true, -1);
            }
        });
        ui.append(setup, download, 6);
    }

    private Button languageButton(boolean source) {
        var button = ui.button("", QUIET);
        button.setTextSize(16);
        button.setBreakStrategy(Layout.BREAK_STRATEGY_BALANCED);
        button.setBackground(new RippleDrawable(
                ColorStateList.valueOf(ui.ripple), null, ui.shape(ui.surface, 16, 0)));
        button.setTextColor(ui.ink);
        ui.pad(button, 8, 6);
        button.setCompoundDrawables(null, null, ui.icon(R.drawable.ic_down, 17, ui.muted), null);
        button.setOnClickListener(v -> {
            hideKeyboard();
            String recent = getPreferences(MODE_PRIVATE).getString("recent", "");
            picker = new LanguagePicker(ui, source, source ? from : to, recent).show(language -> {
                if (language == (source ? from : to)) return;
                if (language == (source ? to : from)) reverse();
                else changeLanguages(source ? language : from, source ? to : language);
            });
            picker.setOnDismissListener(dialog -> { if (picker == dialog) picker = null; });
        });
        return button;
    }

    private void buildEditor(LinearLayout body) {
        editor = ui.column();
        ui.append(body, editor, 16);
        var direction = ui.row();
        direction.setBackground(ui.shape(ui.surface, 20, ui.stroke));
        ui.pad(direction, 6, 6);
        sourceButton = languageButton(true);
        targetButton = languageButton(false);
        ui.expand(direction, sourceButton);
        swap = ui.iconButton(R.drawable.ic_swap, "原文と訳文の言語を入れ替える");
        swap.setCompoundDrawables(ui.icon(R.drawable.ic_swap, 24, ui.accent), null, null, null);
        swap.setBackground(new RippleDrawable(
                ColorStateList.valueOf(ui.ripple), ui.shape(ui.soft, 24, 0), null));
        swap.setOnClickListener(v -> reverse());
        direction.addView(swap);
        ui.expand(direction, targetButton);
        ui.append(editor, direction, 0);

        sourcePanel = ui.column();
        ui.pad(sourcePanel, PANEL_INSET, PANEL_INSET);
        ui.append(editor, sourcePanel, 16);
        var labelRow = ui.row();
        var inputTitle = ui.heading("原文", 14);
        inputTitle.setTextColor(ui.muted);
        ui.pad(inputTitle, CONTENT_INSET, 0);
        ui.expand(labelRow, inputTitle);
        clear = ui.iconButton(R.drawable.ic_clear, "原文を消去");
        clear.setOnClickListener(v -> input.setText(""));
        labelRow.addView(clear);
        ui.append(sourcePanel, labelRow, 0);
        input = new EditText(this);
        // We save the draft ourselves, keeping large strings out of the Activity transaction.
        input.setSaveEnabled(false);
        input.setId(View.generateViewId());
        inputTitle.setLabelFor(input.getId());
        input.setHint("翻訳する文章を入力");
        input.setTextSize(20);
        input.setTextColor(ui.ink);
        input.setHintTextColor(ui.muted);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        input.setGravity(Gravity.TOP | Gravity.START);
        input.setMinLines(3);
        input.setMaxLines(8);
        input.setVerticalScrollBarEnabled(true);
        input.setOnTouchListener((v, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN
                    && (v.canScrollVertically(-1) || v.canScrollVertically(1))) {
                v.getParent().requestDisallowInterceptTouchEvent(true);
            }
            return false;
        });
        input.setLineSpacing(ui.dp(3), 1.12f);
        input.setBackground(null);
        ui.pad(input, CONTENT_INSET, 2);
        input.setOnFocusChangeListener((v, focused) -> styleSource());
        ui.append(sourcePanel, input, 0);
        var tools = ui.row();
        paste = ui.action(R.drawable.ic_paste, "貼り付け");
        paste.setOnClickListener(v -> pasteText());
        tools.addView(paste);
        count = ui.text("", 13, ui.muted);
        count.setGravity(Gravity.END);
        ui.pad(count, CONTENT_INSET, 0);
        ui.expand(tools, count);
        ui.append(sourcePanel, tools, 8);

        resultSection = ui.column();
        resultSection.setBackground(ui.shape(ui.soft, PANEL_RADIUS, 0));
        resultSection.setPadding(ui.dp(PANEL_INSET), ui.dp(PANEL_INSET), ui.dp(PANEL_INSET), ui.dp(18));
        ui.append(editor, resultSection, 14);
        var resultHeader = ui.row();
        resultHeader.setMinimumHeight(ui.dp(48));
        outputTitle = ui.heading("訳文", 14);
        ui.pad(outputTitle, CONTENT_INSET, 0);
        outputTitle.setTextColor(ui.accent);
        ui.expand(resultHeader, outputTitle);
        share = ui.iconButton(R.drawable.ic_share, "訳文を共有");
        share.setCompoundDrawables(ui.icon(R.drawable.ic_share, 21, ui.accent), null, null, null);
        share.setOnClickListener(v -> {
            Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, output.getText().toString());
            startActivity(Intent.createChooser(send, null));
        });
        resultHeader.addView(share);
        copy = ui.action(R.drawable.ic_copy, "コピー");
        copy.setContentDescription("訳文をコピー");
        copy.setOnClickListener(v -> getSystemService(ClipboardManager.class)
                .setPrimaryClip(ClipData.newPlainText("訳文", output.getText().toString())));
        resultHeader.addView(copy);
        ui.append(resultSection, resultHeader, 0);
        output = ui.text("", 20, ui.ink);
        output.setHint("ここに訳文が表示されます");
        output.setHintTextColor(ui.muted);
        output.setMinLines(4);
        output.setLineSpacing(ui.dp(3), 1.12f);
        ui.pad(output, CONTENT_INSET, 2);
        ui.append(resultSection, output, 0);
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int added) {
                if (output.length() > 0) clearResult();
                setStats(null);
                if (current == null && status.length() > 0) showStatus("", false, -1);
                updateCount();
            }
            @Override public void afterTextChanged(Editable e) {}
        });
    }

    private void pasteText() {
        var clip = getSystemService(ClipboardManager.class).getPrimaryClip();
        CharSequence text = clip == null || clip.getItemCount() == 0 ? null : clip.getItemAt(0).getText();
        if (text == null || text.length() == 0) {
            showStatus("貼り付けるテキストがありません。", false, -1);
            return;
        }
        int start = input.hasFocus() ? input.getSelectionStart() : input.length();
        int end = input.hasFocus() ? input.getSelectionEnd() : input.length();
        input.getText().replace(Math.min(start, end), Math.max(start, end), text.toString());
        input.setSelection(Math.min(start, end) + text.length());
    }

    private void styleSource() {
        sourcePanel.setBackground(ui.shape(ui.surface, PANEL_RADIUS, input.hasFocus() ? ui.accent : ui.stroke));
    }

    private void buildSettings() {
        var prefs = getPreferences(MODE_PRIVATE);
        var details = ui.column();
        details.setPadding(0, 0, 0, ui.dp(24));
        var content = new ScrollView(this);
        content.addView(centered(details));
        settingsDialog = ui.screen("設定", content);
        settings.setOnClickListener(v -> {
            hideKeyboard();
            settingsDialog.show();
        });

        ui.append(details, ui.heading("訳文の表示", 16), 16);
        stream = new CheckBox(this);
        stream.setText("翻訳中も訳文を表示");
        stream.setTextSize(15);
        stream.setTextColor(ui.ink);
        stream.setMinHeight(ui.dp(52));
        stream.setChecked(prefs.getBoolean("stream", false));
        stream.setOnCheckedChangeListener((v, enabled) -> prefs.edit().putBoolean("stream", enabled).apply());
        ui.append(details, stream, 4);

        ui.append(details, ui.heading("日本語に翻訳するときの文体", 16), 16);
        form = Translator.Form.find(prefs.getString("form", ""));
        var forms = new RadioGroup(this);
        for (Translator.Form option : Translator.Form.values()) {
            var radio = new RadioButton(this);
            radio.setId(View.generateViewId());
            radio.setText(option.label);
            radio.setTextColor(ui.ink);
            radio.setTextSize(15);
            radio.setMinHeight(ui.dp(52));
            radio.setTag(option);
            ui.append(forms, radio, 0);
            if (option == form) forms.check(radio.getId());
        }
        forms.setOnCheckedChangeListener((group, id) -> {
            form = (Translator.Form)group.findViewById(id).getTag();
            prefs.edit().putString("form", form.code).apply();
            if (to == Language.JA && completed) {
                clearResult();
                setStats(null);
                showStatus("", false, -1);
            }
        });
        ui.append(details, forms, 4);

        ui.append(details, ui.heading("長文の翻訳", 16), 20);
        ui.append(details, ui.text("長い原文は段落や文の切れ目を優先して自動で分け、順番に翻訳します。"
                + "翻訳中にアプリを離れると処理が止まります。", 14, ui.muted), 8);
        ui.append(details, ui.heading("デバッグ", 16), 20);
        debug = new CheckBox(this);
        debug.setText("翻訳の処理状況を表示");
        debug.setTextSize(15);
        debug.setTextColor(ui.ink);
        debug.setMinHeight(ui.dp(52));
        debug.setChecked(prefs.getBoolean("debug_stats", false));
        debug.setOnCheckedChangeListener((v, enabled) -> {
            prefs.edit().putBoolean("debug_stats", enabled).apply();
            if (!enabled) setStats(null);
        });
        ui.append(details, debug, 4);
        ui.append(details, ui.text("次の翻訳から「処理状況」で速度やトークン数、停止理由を確認できます。", 14, ui.muted), 0);
        ui.append(details, ui.heading("翻訳モデル", 16), 24);
        ui.append(details, ui.text("PLaMo 3 Translate 0.8B · Q4_K_M\n翻訳はすべて端末内で行います。", 14, ui.muted), 4);
        replace = ui.button("モデルを取り込み直す", OUTLINED);
        replace.setOnClickListener(v -> {
            settingsDialog.dismiss();
            pickModel();
        });
        ui.append(details, replace, 14);
    }

    private void buildFooter() {
        footer = ui.column();
        footer.setPadding(ui.dp(16), ui.dp(4), ui.dp(16), ui.dp(12));
        root.addView(centered(footer), new LinearLayout.LayoutParams(-1, -2));
        statusPanel = ui.column();
        ui.append(footer, statusPanel, 0);
        status = ui.text("", 14, ui.ink);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        ui.append(statusPanel, status, 0);
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setProgressTintList(ColorStateList.valueOf(ui.accent));
        progress.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        statusPanel.addView(progress, new LinearLayout.LayoutParams(-1, ui.dp(5)));
        actions = ui.row();
        ui.append(footer, actions, 6);
        start = ui.button("翻訳する", PRIMARY);
        start.setTextSize(18);
        start.setMinHeight(ui.dp(56));
        cancel = ui.button("中断", OUTLINED);
        actions.addView(start, new LinearLayout.LayoutParams(0, -2, 2));
        actions.addView(cancel, new LinearLayout.LayoutParams(0, -2, 1));
        statsButton = ui.button("処理状況", OUTLINED);
        statsButton.setMinHeight(ui.dp(56));
        cancel.setMinHeight(ui.dp(56));
        statsButton.setVisibility(View.GONE);
        var statsParams = new LinearLayout.LayoutParams(0, -2, 1.5f);
        statsParams.setMarginStart(ui.dp(8));
        actions.addView(statsButton, statsParams);
        start.setOnClickListener(v -> {
            if (!completed) {
                startTranslation();
                return;
            }
            input.setText("");
            scroll.scrollTo(0, 0);
            input.requestFocus();
            getSystemService(InputMethodManager.class).showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
        });
        cancel.setOnClickListener(v -> {
            if (current == null) return;
            current.set(true);
            if (currentIsTranslation) clearResult();
            cancel.setEnabled(false);
            showStatus("中断中", false, -1);
        });
        showStatus("", false, -1);
    }

    private void buildStats() {
        var rows = ui.column();
        var content = new ScrollView(this);
        content.addView(centered(rows));
        statsDialog = ui.screen("処理状況", content);
        for (int i = 0; i < statsValues.length; i++) {
            var row = ui.row();
            row.setMinimumHeight(ui.dp(44));
            ui.pad(row, 4, 6);
            var label = ui.text(TranslationStats.LABELS[i], 14, ui.muted);
            if (i == statsValues.length - 1) stateLabel = label;
            ui.expand(row, label);
            var value = ui.text("—", 15, ui.ink);
            value.setGravity(Gravity.END);
            ui.expand(row, value);
            statsValues[i] = value;
            ui.append(rows, row, 0);
        }
        var copyStats = ui.action(R.drawable.ic_copy, "計測結果をコピー");
        copyStats.setOnClickListener(v -> {
            if (latestStats == null) return;
            var text = new StringBuilder();
            for (int i = 0; i < latestStats.length; i++) {
                if (i > 0) text.append('\n');
                text.append(i == latestStats.length - 1 ? stateLabel.getText() : TranslationStats.LABELS[i])
                        .append(' ').append(latestStats[i]);
            }
            getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("処理状況", text.toString()));
        });
        var copyParams = new LinearLayout.LayoutParams(-2, -2);
        copyParams.gravity = Gravity.CENTER_HORIZONTAL;
        copyParams.topMargin = ui.dp(12);
        rows.addView(copyStats, copyParams);
        statsButton.setOnClickListener(v -> {
            displayStats();
            statsDialog.show();
        });
    }

    private void setStats(String[] values) {
        latestStats = values;
        statsButton.setVisibility(values == null ? View.GONE : View.VISIBLE);
        if (values == null) {
            if (statsDialog.isShowing()) statsDialog.dismiss();
            return;
        }
        if (statsDialog.isShowing()) displayStats();
    }

    private void displayStats() {
        stateLabel.setText(current == null ? "停止理由" : "状態");
        for (int i = 0; i < latestStats.length; i++) statsValues[i].setText(latestStats[i]);
    }

    private void reverse() {
        if (from == Language.AUTO) return;
        String translation = completed && !truncated ? output.getText().toString() : null;
        changeLanguages(to, from);
        if (translation != null) input.setText(translation);
    }

    private void changeLanguages(Language source, Language target) {
        setStats(null);
        from = source;
        to = target;
        var prefs = getPreferences(MODE_PRIVATE);
        var recent = new LinkedHashSet<String>();
        recent.add(to.code);
        recent.add(from.code);
        recent.addAll(Arrays.asList(prefs.getString("recent", "").split(",")));
        recent.remove("");
        prefs.edit().putString("from", from.code).putString("to", to.code)
                .putString("recent", String.join(",", recent.stream().limit(6).toArray(String[]::new))).apply();
        clearResult();
        showStatus("", false, -1);
        updateDirection();
        refresh();
    }

    private void updateDirection() {
        sourceButton.setText(from.label);
        sourceButton.setContentDescription("原文の言語、" + from.label);
        targetButton.setText(to.label);
        targetButton.setContentDescription("訳文の言語、" + to.label);
        swap.setAlpha(from == Language.AUTO ? 0.45f : 1f);
        input.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        output.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
    }

    private void updateCount() {
        String source = input.getText().toString().strip();
        int n = source.codePointCount(0, source.length());
        clear.setVisibility(input.length() > 0 ? View.VISIBLE : View.INVISIBLE);
        start.setEnabled(current == null && n > 0);
        count.setText(n == 0 ? "" : String.format(Locale.JAPAN, "%,d 文字", n));
    }

    private void clearResult() {
        completed = false;
        truncated = false;
        output.setText("");
        updateResult();
    }

    private void updateResultVisibility() {
        resultSection.setVisibility(imeVisible && output.length() == 0 ? View.GONE : View.VISIBLE);
    }

    private void updateResult() {
        updateResultVisibility();
        boolean present = output.length() != 0;
        output.setTextIsSelectable(completed);
        start.setText(completed ? "新しい翻訳" : "翻訳する");
        resultSection.setAccessibilityPaneTitle(present && completed ? "訳文" : null);
        outputTitle.setText(!present || completed ? "訳文" : "途中訳");
        share.setVisibility(present && completed ? View.VISIBLE : View.GONE);
        share.setEnabled(present && completed && current == null);
        copy.setVisibility(present && completed ? View.VISIBLE : View.GONE);
        copy.setEnabled(present && completed && current == null);
    }

    private void revealResult() {
        if (!revealPending) return;
        revealPending = false;
        // Wait for the translated text to be laid out before scrolling.
        resultSection.post(() -> resultSection.postOnAnimation(() -> {
            if (foreground && output.length() != 0) {
                int height = Math.min(resultSection.getHeight(), scroll.getHeight() - ui.dp(12));
                if (height > 0) resultSection.requestRectangleOnScreen(new Rect(0, 0, resultSection.getWidth(), height), false);
            }
        }));
    }

    // The bar conveys actual import progress; model preparation and inference use text only.
    private void showStatus(String text, boolean error, int progressValue) {
        status.setTextColor(error ? ui.danger : ui.ink);
        status.setText(text);
        statusPanel.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
        progress.setVisibility(progressValue < 0 ? View.GONE : View.VISIBLE);
        if (progressValue >= 0) progress.setProgress(progressValue);
        updateFooter();
    }

    private void updateFooter() {
        if (footer == null || actions == null) return;
        boolean hasActions = Model.ready(this) || current != null;
        actions.setVisibility(hasActions ? View.VISIBLE : View.GONE);
        footer.setVisibility(hasActions || statusPanel.getVisibility() == View.VISIBLE ? View.VISIBLE : View.GONE);
    }

    private void refresh() {
        boolean ready = Model.ready(this);
        boolean idle = current == null;
        root.setKeepScreenOn(!idle && currentIsTranslation);
        if (latestStats != null && statsDialog.isShowing()) displayStats();
        setup.setVisibility(ready ? View.GONE : View.VISIBLE);
        settings.setVisibility(ready ? View.VISIBLE : View.GONE);
        if (!ready) settingsDialog.dismiss();
        editor.setVisibility(ready ? View.VISIBLE : View.GONE);
        for (View v : new View[]{input, sourceButton, targetButton, clear, paste, add, download, replace, stream, settings})
            v.setEnabled(idle);
        swap.setEnabled(idle && from != Language.AUTO);
        start.setVisibility(ready && idle ? View.VISIBLE : View.GONE);
        updateCount();
        styleSource();
        cancel.setVisibility(idle ? View.GONE : View.VISIBLE);
        cancel.setEnabled(!idle && !current.get());
        updateResult();
        updateFooter();
    }

    private void hideKeyboard() {
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(input.getWindowToken(), 0);
        root.requestFocus();
    }

    private void pickModel() {
        if (current != null) return;
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
        try { startActivityForResult(picker, PICK_MODEL); }
        catch (android.content.ActivityNotFoundException ex) {
            showStatus("ファイル選択を開けません。端末のファイルアプリを有効にしてください。", true, -1);
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != PICK_MODEL || result != RESULT_OK || data == null || data.getData() == null) return;
        final var uri = data.getData();
        launch("取り込み中", false, 0, token -> {
            translator.close();
            Model.install(this, uri, token, percent -> update(token, () -> showStatus(
                    percent == 100 ? "ファイルを照合中" : "取り込み中 " + percent + "%", false, percent)));
            return () -> {
                clearResult();
                setStats(null);
                showStatus("モデルを取り込みました。", false, -1);
                scroll.scrollTo(0, 0);
            };
        });
    }

    private void startTranslation() {
        if (!foreground || current != null || !Model.ready(this)) return;
        long started = System.nanoTime();
        String source = input.getText().toString();
        if (source.isBlank()) { showStatus("原文を入力してください。", true, -1); input.requestFocus(); return; }
        hideKeyboard();
        clearResult();
        revealPending = true;
        Language sourceLanguage = from, targetLanguage = to;
        Translator.Form selectedForm = form;
        boolean streaming = stream.isChecked();
        boolean measuring = debug.isChecked();
        setStats(null);
        launch("", true, -1, token -> {
            var stats = new TranslationStats(started, measuring ? values -> main.post(() -> {
                if (!isDestroyed() && current == token) setStats(values);
            }) : null);
            Consumer<String> display = streaming ? partial -> update(token, () -> {
                output.setText(partial);
                updateResult();
                revealResult();
            }) : null;
            Translator.Result result;
            try {
                result = translator.translate(this, sourceLanguage, targetLanguage, selectedForm, source, token, display,
                        message -> update(token, () -> showStatus(message, false, -1)), stats);
            } catch (Exception | LinkageError ex) {
                stats.publish(token.get() ? "中断" : "エラー");
                throw ex;
            }
            return () -> {
                completed = true;
                output.setText(result.text);
                if (scroll.getScrollY() == 0) revealPending = true;
                truncated = result.truncated();
                if (truncated) showLimit();
                else showStatus("", false, -1);
                updateResult();
                revealResult();
            };
        });
    }

    private void showLimit() {
        showStatus("訳文が上限に達しました。原文を分けて翻訳してください。", false, -1);
    }

    private interface Task { Runnable run(AtomicBoolean cancelled) throws Exception; }

    private void update(AtomicBoolean token, Runnable action) {
        main.post(() -> {
            if (foreground && !isDestroyed() && current == token && !token.get()) action.run();
        });
    }

    private void launch(String message, boolean translation, int bar, Task task) {
        if (current != null) return;
        AtomicBoolean token = new AtomicBoolean();
        current = token;
        currentIsTranslation = translation;
        showStatus(message, false, bar);
        refresh();
        worker.submit(() -> {
            Runnable result;
            try { result = task.run(token); }
            catch (Exception | LinkageError ex) {
                String msg = ex.getMessage();
                String problem;
                if (!translation) {
                    if (ex instanceof Model.InstallIssue) {
                        problem = msg.startsWith("空き容量") ? msg : msg + "\n端末に保存した指定のGGUFを選び直してください。";
                    } else {
                        problem = "ファイルを読み込めません。端末に保存した指定のGGUFを選び直してください。";
                    }
                } else if (msg != null && msg.startsWith("input exceeds")) {
                    problem = "翻訳できる長さを超えました。原文を分けて翻訳してください。";
                } else if (msg != null && (msg.contains("model load") || msg.startsWith("モデルがありません"))) {
                    problem = "モデルを読み込めません。設定からGGUFを取り込み直してください。";
                } else {
                    problem = "翻訳できませんでした。もう一度お試しください。";
                }
                result = () -> {
                    if (translation) clearResult();
                    showStatus(problem, true, -1);
                };
            }
            Runnable done = result;
            main.post(() -> {
                if (isDestroyed() || current != token) return;
                current = null;
                currentIsTranslation = false;
                if (token.get()) {
                    if (translation) clearResult();
                    showStatus("中断しました。", false, -1);
                } else done.run();
                refresh();
            });
        });
    }

    private boolean largeDraft() {
        return input.length() + output.length() > 64000;
    }

    @Override public Object onRetainNonConfigurationInstance() {
        return largeDraft() ? new String[]{input.getText().toString(), completed ? output.getText().toString() : ""} : null;
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("from", from.code);
        out.putString("to", to.code);
        out.putBoolean("truncated", truncated);
        if (!largeDraft()) {
            out.putString("draft", input.getText().toString());
            if (completed) out.putString("result", output.getText().toString());
        }
        if (completed) out.putStringArray("stats", latestStats);
        out.putBoolean("settings_open", settingsDialog.isShowing());
    }
    @Override protected void onStart() { super.onStart(); foreground = true; }
    @Override protected void onStop() {
        foreground = false;
        if (current != null) current.set(true);
        worker.submit(translator::close); // release behind any active JNI call, never in parallel with it
        super.onStop();
    }
    @Override protected void onDestroy() {
        if (picker != null) picker.dismiss();
        settingsDialog.dismiss();
        statsDialog.dismiss();
        if (current != null) current.set(true);
        worker.submit(translator::close);
        super.onDestroy();
    }
}
