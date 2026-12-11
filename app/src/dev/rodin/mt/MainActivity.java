package dev.rodin.mt;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import static dev.rodin.mt.AppUi.Emphasis.OUTLINED;
import static dev.rodin.mt.AppUi.Emphasis.PRIMARY;
import static dev.rodin.mt.AppUi.Emphasis.QUIET;

public final class MainActivity extends Activity {
    private static final int PICK_MODEL = 100;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Translator translator = new Translator();
    // These fields are owned by the Activity/main thread; native state stays on worker.
    private boolean foreground, toJapanese, completed, revealPending, imeVisible;
    private AtomicBoolean current;
    private boolean currentIsTranslation;

    private AppUi ui;
    private LinearLayout root, setup, editor, resultSection, details, statusPanel, footer, actions;
    private ScrollView scroll;
    private CheckBox stream;
    private EditText input;
    private TextView count, status, output, outputTitle;
    private ProgressBar progress;
    private Button start, cancel, add, replace, copy, swap, settings;

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        ui = new AppUi(this);
        toJapanese = saved != null && saved.getBoolean("to_ja");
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
            return insets;
        });
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        var body = ui.column();
        body.setPadding(ui.dp(20), ui.dp(8), ui.dp(20), ui.dp(20));
        scroll.addView(centered(body));

        var header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(ui.heading("端末翻訳", 21), new LinearLayout.LayoutParams(0, -2, 1));
        settings = ui.button("設定", QUIET);
        header.addView(settings, new LinearLayout.LayoutParams(-2, -2));
        ui.append(body, header, 0);
        buildSettings(body);
        buildSetup(body);
        buildEditor(body);
        buildFooter();
        setContentView(root);
        root.requestFocus();
        root.requestApplyInsets();
        if (saved != null) {
            input.setText(saved.getString("draft", ""));
            String previous = saved.getString("result", "");
            if (!previous.isEmpty()) {
                completed = true;
                output.setText(previous);
            }
            showSettings(saved.getBoolean("settings_open"));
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
        ui.append(body, setup, 12);
        ui.append(setup, ui.heading("モデルを取り込む", 20), 0);
        ui.append(setup, ui.text("端末に保存した次のファイルを選んでください（約573 MB）。", 15, ui.muted), 8);
        var filename = ui.text(Model.DOWNLOAD_NAME, 14, ui.ink);
        filename.setTextIsSelectable(true);
        ui.append(setup, filename, 8);
        add = ui.button("GGUFファイルを選ぶ", PRIMARY);
        add.setOnClickListener(v -> pickModel());
        ui.append(setup, add, 16);
    }

    private void buildEditor(LinearLayout body) {
        editor = ui.column();
        ui.append(body, editor, 8);
        swap = ui.button("", OUTLINED);
        swap.setOnClickListener(v -> {
            toJapanese = !toJapanese;
            updateDirection();
            clearResult();
            showStatus("", false, -1);
            refresh();
        });
        ui.append(editor, swap, 0);
        var labelRow = new LinearLayout(this);
        labelRow.setGravity(Gravity.CENTER_VERTICAL);
        var inputTitle = ui.heading("原文", 16);
        labelRow.addView(inputTitle, new LinearLayout.LayoutParams(0, -2, 1));
        count = ui.text("", 13, ui.muted);
        labelRow.addView(count, new LinearLayout.LayoutParams(-2, -2));
        ui.append(editor, labelRow, 14);
        input = new EditText(this);
        input.setId(View.generateViewId());
        inputTitle.setLabelFor(input.getId());
        input.setHint("入力または貼り付け");
        input.setTextSize(17);
        input.setTextColor(ui.ink);
        input.setHintTextColor(ui.muted);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        input.setGravity(Gravity.TOP | Gravity.START);
        input.setMinLines(3);
        input.setMaxLines(7);
        input.setLineSpacing(ui.dp(3), 1.12f);
        input.setBackground(ui.shape(ui.field, 12, ui.outline));
        ui.pad(input, 12, 10);
        input.setOnFocusChangeListener((v, focused) -> input.setBackground(ui.shape(ui.field, 12, focused ? ui.accent : ui.outline)));
        ui.append(editor, input, 6);
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int added) { updateCount(); }
            @Override public void afterTextChanged(Editable e) {}
        });
        updateCount();

        resultSection = ui.column();
        ui.append(editor, resultSection, 17);
        ui.rule(resultSection);
        var resultHeader = new LinearLayout(this);
        resultHeader.setGravity(Gravity.CENTER_VERTICAL);
        resultHeader.setMinimumHeight(ui.dp(52));
        outputTitle = ui.heading("訳文", 16);
        resultHeader.addView(outputTitle, new LinearLayout.LayoutParams(0, -2, 1));
        copy = ui.button("コピー", QUIET);
        copy.setContentDescription("訳文をコピー");
        copy.setOnClickListener(v -> {
            if (!completed || output.length() == 0) return;
            getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("訳文", output.getText().toString()));
        });
        resultHeader.addView(copy, new LinearLayout.LayoutParams(-2, -2));
        ui.append(resultSection, resultHeader, 0);
        output = ui.text("", 18, ui.ink);
        output.setLineSpacing(ui.dp(4), 1.13f);
        output.setTextIsSelectable(true);
        output.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_NONE);
        ui.append(resultSection, output, 0);
    }

    private void buildSettings(LinearLayout body) {
        details = ui.column();
        ui.append(body, details, 0);
        ui.rule(details);
        stream = new CheckBox(this);
        stream.setText("訳文を途中から表示");
        stream.setTextSize(15);
        stream.setTextColor(ui.ink);
        stream.setMinHeight(ui.dp(52));
        stream.setChecked(getPreferences(MODE_PRIVATE).getBoolean("stream", false));
        stream.setOnCheckedChangeListener((v, enabled) -> getPreferences(MODE_PRIVATE).edit().putBoolean("stream", enabled).apply());
        ui.append(details, stream, 0);
        ui.append(details, ui.heading("モデル", 14), 10);
        ui.append(details, ui.text("PLaMo 3 Translate 0.8B · Q4_K_M\n翻訳はオフラインで動作します。", 14, ui.muted), 4);
        replace = ui.button("GGUFを再取り込み", OUTLINED);
        replace.setOnClickListener(v -> pickModel());
        ui.append(details, replace, 8);
        details.setPadding(0, 0, 0, ui.dp(12));
        settings.setOnClickListener(v -> showSettings(details.getVisibility() != View.VISIBLE));
        showSettings(false);
    }

    private void buildFooter() {
        footer = ui.column();
        footer.setPadding(ui.dp(20), ui.dp(7), ui.dp(20), ui.dp(8));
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
        actions = new LinearLayout(this);
        ui.append(footer, actions, 6);
        start = ui.button("翻訳", PRIMARY);
        cancel = ui.button("中断", OUTLINED);
        actions.addView(start, new LinearLayout.LayoutParams(0, -2, 2));
        actions.addView(cancel, new LinearLayout.LayoutParams(0, -2, 1));
        start.setOnClickListener(v -> startTranslation());
        cancel.setOnClickListener(v -> {
            if (current == null) return;
            current.set(true);
            if (currentIsTranslation) clearResult();
            cancel.setEnabled(false);
            showStatus("中断中", false, -1);
        });
        showStatus("", false, -1);
    }

    private void showSettings(boolean open) {
        details.setVisibility(open ? View.VISIBLE : View.GONE);
        settings.setText(open ? "閉じる" : "設定");
        settings.setContentDescription(open ? "設定を閉じる" : "設定を開く");
    }

    private void updateDirection() {
        String from = toJapanese ? "英語" : "日本語";
        String to = toJapanese ? "日本語" : "英語";
        swap.setText(from + " → " + to + "   ⇄");
        swap.setContentDescription(from + "から" + to + "。押すと翻訳方向を切り替え");
    }

    private void updateCount() {
        int n = input.length();
        count.setVisibility(n >= Translator.MAX_CHARS * 9 / 10 ? View.VISIBLE : View.GONE);
        count.setText(String.format(Locale.JAPAN, "%,d / %,d", n, Translator.MAX_CHARS));
        count.setContentDescription("入力 " + n + "、上限 " + Translator.MAX_CHARS);
        count.setTextColor(n > Translator.MAX_CHARS ? ui.danger : ui.muted);
    }

    private void clearResult() {
        completed = false;
        output.setText("");
        updateResult();
    }

    private void updateResult() {
        boolean present = output.length() != 0;
        resultSection.setVisibility(present ? View.VISIBLE : View.GONE);
        resultSection.setAccessibilityPaneTitle(present && completed ? "訳文" : null);
        outputTitle.setText(completed ? "訳文" : "途中訳");
        copy.setVisibility(present && completed ? View.VISIBLE : View.GONE);
        copy.setEnabled(present && completed && current == null);
    }

    private void revealResult() {
        if (!revealPending) return;
        revealPending = false;
        // Wait for the initially hidden result section to be laid out before scrolling.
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
        setup.setVisibility(ready ? View.GONE : View.VISIBLE);
        settings.setVisibility(ready ? View.VISIBLE : View.GONE);
        if (!ready) showSettings(false);
        editor.setVisibility(ready ? View.VISIBLE : View.GONE);
        for (View v : new View[]{input, swap, add, replace, stream, settings}) v.setEnabled(idle);
        start.setVisibility(ready ? View.VISIBLE : View.GONE);
        start.setEnabled(idle && ready);
        var cancelParams = (LinearLayout.LayoutParams)cancel.getLayoutParams();
        int gap = ready && !idle ? ui.dp(8) : 0;
        if (cancelParams.getMarginStart() != gap) {
            cancelParams.setMarginStart(gap);
            cancel.setLayoutParams(cancelParams);
        }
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
                showSettings(false);
                showStatus("モデルを取り込みました。", false, -1);
                scroll.scrollTo(0, 0);
            };
        });
    }

    private void startTranslation() {
        if (!foreground || current != null || !Model.ready(this)) return;
        String source = input.getText().toString();
        if (source.isBlank()) { showStatus("原文を入力してください。", true, -1); input.requestFocus(); return; }
        if (source.strip().length() > Translator.MAX_CHARS) { showStatus("原文が長すぎます。分けて翻訳してください。", true, -1); return; }
        hideKeyboard();
        clearResult();
        revealPending = true;
        boolean japanese = toJapanese;
        boolean streaming = stream.isChecked();
        launch("", true, -1, token -> {
            Consumer<String> display = streaming ? partial -> update(token, () -> {
                output.setText(partial);
                updateResult();
                revealResult();
            }) : null;
            Translator.Result result = translator.translate(this, japanese, source, token, display,
                    preparing -> update(token, () -> showStatus(preparing ? "モデルを準備中" : "翻訳中", false, -1)));
            return () -> {
                completed = true;
                output.setText(result.text);
                showStatus(result.truncated() ? "出力上限に達しました。原文を分けて翻訳してください。" : "", false, -1);
                updateResult();
                revealResult();
            };
        });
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
                    problem = "原文が長すぎます。分けて翻訳してください。";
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

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putBoolean("to_ja", toJapanese);
        if (input.length() <= Translator.MAX_CHARS + 4096) out.putString("draft", input.getText().toString());
        if (completed) out.putString("result", output.getText().toString());
        out.putBoolean("settings_open", details.getVisibility() == View.VISIBLE);
    }
    @Override protected void onStart() { super.onStart(); foreground = true; }
    @Override protected void onStop() {
        foreground = false;
        if (current != null) current.set(true);
        worker.submit(translator::close); // release behind any active JNI call, never in parallel with it
        super.onStop();
    }
    @Override protected void onDestroy() {
        if (current != null) current.set(true);
        worker.submit(translator::close);
        worker.shutdown();
        super.onDestroy();
    }
}
