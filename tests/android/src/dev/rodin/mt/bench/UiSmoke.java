package dev.rodin.mt.bench;

import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.provider.DocumentsContract;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.TextView;
import dev.rodin.mt.MainActivity;
import dev.rodin.mt.Model;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import org.json.JSONObject;

/** Device UI, real SAF selection and cross-package clipboard tests. No production test intents. */
public final class UiSmoke extends Instrumentation {
    private MainActivity activity;
    private Bundle args;
    private UiAutomation automation;
    private final List<String> statusChanges = new ArrayList<>(); // main thread only
    // Original test text, long enough to observe incremental output and pause mid-request.
    private static final String LONG_SOURCE = "The library is moving its Saturday reading group to the smaller room upstairs. "
            + "Please arrive ten minutes early so the volunteers can show you where to leave your coats and bags. "
            + "The lift is beside the information desk, and the stairs are across from the entrance. "
            + "Bring a short story you would like to share. You do not need to bring extra copies because the librarian can print a few at the desk. "
            + "We will take a short break at noon and finish by one o’clock. If you cannot attend, let the library know on Friday so another reader can join.";

    @Override public Activity newActivity(ClassLoader cl, String className, Intent intent)
            throws InstantiationException, IllegalAccessException, ClassNotFoundException {
        Activity instance = super.newActivity(cl, className, intent);
        // Test only this Activity's resources; do not change the owner's device-wide settings.
        if (instance instanceof MainActivity && "layout".equals(args.getString("mode"))) {
            var config = new Configuration();
            config.fontScale = Float.parseFloat(args.getString("font_scale", "2.0"));
            int base = getTargetContext().getResources().getConfiguration().uiMode;
            config.uiMode = (base & ~Configuration.UI_MODE_NIGHT_MASK) | ("yes".equals(args.getString("theme"))
                    ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO);
            instance.applyOverrideConfiguration(config);
        }
        return instance;
    }

    @Override public void onCreate(Bundle arguments) { super.onCreate(arguments); args = arguments; start(); }
    @Override public void onStart() {
        Bundle result = new Bundle();
        var prefs = getTargetContext().getSharedPreferences("MainActivity", 0);
        var original = prefs.getAll();
        String[] keys = {"from", "to", "recent", "form"};
        try {
            var defaults = prefs.edit();
            for (String key : keys) defaults.remove(key);
            defaults.commit();
            String mode = args.getString("mode", "ready");
            var launch = new Intent(getTargetContext(), MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            if (mode.equals("share")) launch.setAction(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, "会議は来週の月曜日に変更されました。");
            activity = (MainActivity)startActivitySync(launch);
            onUi(() -> {
                activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                ((TextView)field("status")).addTextChangedListener(new TextWatcher() {
                    @Override public void beforeTextChanged(CharSequence s,int start,int count,int after) {}
                    @Override public void afterTextChanged(Editable e) {}
                    @Override public void onTextChanged(CharSequence s,int start,int before,int count) {
                        if (s.length() != 0) statusChanges.add(s.toString());
                    }
                });
            });
            automation = getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
            if (mode.equals("layout")) {
                layout();
            } else if (mode.equals("review")) {
                review();
            } else if (mode.equals("resume")) {
                resume();
            } else if (mode.equals("stream")) {
                streamAndCancel();
            } else if (mode.equals("settings")) {
                settings();
            } else if (mode.equals("long")) {
                longTranslation();
            } else if (mode.equals("languages")) {
                languages();
            } else if (mode.equals("share")) {
                sharedText();
            } else if (mode.equals("all")) {
                allTargets();
            } else if (mode.equals("saf")) {
                boolean missing = !Model.ready(activity);
                if (missing) {
                    checkSetup();
                    capture("setup-ui.png");
                }
                saf(missing);
                translate("会議は来週の月曜日に変更されました。", "next Monday", false);
            } else if (mode.equals("invalid")) {
                invalid();
            } else if (mode.equals("ready")) {
                checkReady();
                translate("会議は来週の月曜日に変更されました。", "next Monday", false);
                String translated = translate("The meeting has been moved to next Monday.", "月曜", true);
                capture("ready-ui.png");
                if (args.getString("paste", "yes").equals("yes")) paste(translated);
            } else if (mode.equals("missing")) {
                checkSetup();
                capture("setup-ui.png");
            } else {
                throw new AssertionError("unknown mode: " + mode);
            }
            result.putString("pass", "PASS");
        } catch (Throwable failure) {
            result.putString("error", android.util.Log.getStackTraceString(failure));
        } finally {
            var restore = prefs.edit();
            for (String key : keys) restore.putString(key, (String)original.get(key));
            restore.commit();
        }
        finish(result.containsKey("pass") ? Activity.RESULT_OK : Activity.RESULT_CANCELED, result);
    }

    private void checkReady() {
        if (!Model.ready(activity) || !shown("editor") || shown("setup") || !shown("start")) {
            throw new AssertionError("ready model not reflected on screen");
        }
        emit("ready", "existing PLaMo open; setup hidden");
    }
    private void checkSetup() {
        if (Model.ready(activity) || !shown("setup") || shown("editor") || shown("start")) {
            throw new AssertionError("missing model setup not reflected on screen");
        }
        if (!button("add").getText().toString().contains("GGUF")) throw new AssertionError("missing import guidance");
        emit("onboarding", "missing model; setup and file selection visible; editor hidden");
    }
    private void invalid() throws Exception {
        boolean wasReady = Model.ready(activity);
        String before = wasReady ? sha(Model.file(activity)) : "missing";
        File wrong = new File(activity.getCacheDir(), "invalid-test.gguf");
        try (var stream = new FileOutputStream(wrong)) { stream.write(new byte[]{1,2,3,4}); }
        IntentFilter filter = new IntentFilter(Intent.ACTION_OPEN_DOCUMENT);
        filter.addCategory(Intent.CATEGORY_OPENABLE);
        filter.addDataType("*/*");
        var monitor = addMonitor(filter, new ActivityResult(Activity.RESULT_OK, new Intent().setData(Uri.fromFile(wrong))), true);
        try {
            clickImport(!wasReady);
            waitFor(() -> text("status").contains("SHA-256"), 12_000, "rejected file");
            if (!text("status").contains("選び直してください") || !checkMonitorHit(monitor, 1)) {
                throw new AssertionError("invalid fixture rejection lacked a next step");
            }
            if (!before.equals(Model.ready(activity) ? sha(Model.file(activity)) : "missing")) {
                throw new AssertionError("active model changed after invalid import");
            }
            emit("invalid", text("status"));
        } finally { removeMonitor(monitor); if (wrong.exists()) wrong.delete(); }
    }

    private void saf(boolean missing) throws Exception {
        var monitor = new ActivityMonitor() {
            @Override public ActivityResult onStartActivity(Intent intent) {
                if (Intent.ACTION_OPEN_DOCUMENT.equals(intent.getAction())) {
                    // Navigation convenience only. DocumentsUI still selects and grants the actual URI.
                    intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI,
                            DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Download/RodinMT"));
                }
                return null;
            }
        };
        addMonitor(monitor);
        try {
            clickImport(missing);
            long end = SystemClock.uptimeMillis() + 22_000;
            boolean selected = false, enteredFolder = false;
            while (SystemClock.uptimeMillis() < end && !selected) {
                var root = automation.getRootInActiveWindow();
                if (root != null && String.valueOf(root.getPackageName()).contains("documentsui")) {
                    for (var node : candidates(root, Model.DOWNLOAD_NAME)) {
                        if (press(node)) {
                            emit("picker", root.getPackageName() + " ACTION_CLICK selected the public fixture");
                            selected = true;
                            break;
                        }
                    }
                    if (!selected && !enteredFolder) {
                        for (var node : candidates(root, "RodinMT")) {
                            if ("RodinMT".contentEquals(node.getText() == null ? "" : node.getText()) && press(node)) {
                                enteredFolder = true;
                                break;
                            }
                        }
                    }
                }
                if (!selected) SystemClock.sleep(150);
            }
            if (!selected) {
                var root = automation.getRootInActiveWindow();
                throw new AssertionError("DocumentsUI file was not selected; active package=" + (root == null ? "none" : root.getPackageName()));
            }
            waitFor(() -> text("status").contains("モデルを取り込みました。"), 65_000, "real SAF import: " + text("status"));
            if (!sha(Model.file(activity)).equals("70891ec70dc7ab4205745a38307867c2881b99239f20327927633abfe4bc9ec6")) {
                throw new AssertionError("private copy hash differs");
            }
            emit("import", "verified actual picker-granted URI and persisted SHA-256");
            checkReady();
        } finally { removeMonitor(monitor); }
    }

    private String translate(String source, String expected, boolean toJapanese) throws Exception {
        var begin = new long[1];
        onUi(() -> {
            if (textOnUi("targetButton").equals("日本語") != toJapanese) clickButton("swap");
            ((EditText)field("input")).setText(source);
            statusChanges.clear();
            begin[0] = SystemClock.elapsedRealtimeNanos();
            clickButton("start");
        });
        waitForTranslation();
        String output = text("output");
        if (!output.contains(expected)) throw new AssertionError("unexpected output " + output);
        if (output.indexOf('\uFFFD') >= 0) throw new AssertionError("malformed output");
        var states = new AtomicReference<List<String>>();
        onUi(() -> states.set(new ArrayList<>(statusChanges)));
        if (states.get().stream().noneMatch(s -> s.startsWith("翻訳中"))) throw new AssertionError("missing inference status");
        emit("translate", new JSONObject().put("target", toJapanese ? "ja" : "en").put("output", output)
                .put("states", new org.json.JSONArray(states.get())).put("observed_ms", (SystemClock.elapsedRealtimeNanos()-begin[0])/1e6).toString());
        return output;
    }

    private void waitForTranslation() {
        waitFor(() -> shown("copy") && enabled("copy"), 45_000, "completed translation and copy action");
    }

    private static AccessibilityNodeInfo searchBox(AccessibilityNodeInfo node) {
        if (node == null) return null;
        if (node.isEditable() && String.valueOf(node.getHintText()).contains("言語コード")) return node;
        for (int i = 0; i < node.getChildCount(); ++i) {
            var field = searchBox(node.getChild(i));
            if (field != null) return field;
        }
        return null;
    }

    private void pick(String button, String query, String name) throws Exception {
        onUi(() -> clickButton(button));
        waitFor(() -> {
            var node = searchBox(automation.getRootInActiveWindow());
            if (node == null) return false;
            if (query.isEmpty()) return true;
            Bundle value = new Bundle();
            value.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, query);
            return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, value);
        }, 5000, "search for " + query);
        capture("languages-" + name + ".png");
        waitFor(() -> {
            var root = automation.getRootInActiveWindow();
            if (root == null) return false;
            for (var node : candidates(root, name)) {
                if (name.equals(String.valueOf(node.getText())) && press(node)) return true;
            }
            return false;
        }, 5000, "pick " + name);
        waitFor(() -> text(button).equals(name), 5000, "updated " + button);
    }

    private String translateCurrentPair(String input, Character.UnicodeScript script) {
        onUi(() -> {
            ((EditText)field("input")).setText(input);
            clickButton("start");
        });
        waitForTranslation();
        String result = text("output");
        if (result.indexOf('\uFFFD') >= 0 || result.codePoints().noneMatch(c -> Character.UnicodeScript.of(c) == script)) {
            throw new AssertionError("unexpected translation: " + result);
        }
        emit("languages", text("sourceButton") + " → " + text("targetButton") + " " + result);
        return result;
    }

    private void languages() throws Exception {
        checkReady();
        if (enabled("start")) throw new AssertionError("empty input enabled");
        onUi(() -> ((EditText)field("input")).setText("a".repeat(2501)));
        if (!enabled("start") || !text("status").isEmpty()) throw new AssertionError("unexpected input limit");
        onUi(() -> clickButton("clear"));
        if (!text("status").isEmpty()) throw new AssertionError("stale input limit");
        pick("targetButton", "", "韓国語");
        String source = "図書館は明日の朝に開きます。";
        String korean = translateCurrentPair(source, Character.UnicodeScript.HANGUL);
        capture("ko.png");
        onUi(() -> clickButton("swap"));
        if (!korean.equals(text("input")) || shown("copy") || !text("output").isEmpty()) {
            throw new AssertionError("reverse translation did not use the completed result");
        }
        translateCurrentPair(korean, Character.UnicodeScript.HAN);
        onUi(() -> ((EditText)field("input")).append("!"));
        if (shown("copy") || shown("share") || !text("output").isEmpty()) throw new AssertionError("stale result");
        pick("sourceButton", "", "自動判別");
        if (enabled("swap")) throw new AssertionError("auto cannot be a target");
        translateCurrentPair("La bibliothèque ouvre demain matin.", Character.UnicodeScript.HAN);
        pick("targetButton", "zh-hant", "繁体字中国語");
        if (shown("copy") || !text("output").isEmpty()) throw new AssertionError("stale language");
        translateCurrentPair(source, Character.UnicodeScript.HAN);
        capture("zh.png");
        pick("targetButton", "簡体", "簡体字中国語");
        translateCurrentPair(source, Character.UnicodeScript.HAN);
        pick("targetButton", "Arabic", "アラビア語");
        String arabic = translateCurrentPair("The library opens tomorrow morning.", Character.UnicodeScript.ARABIC);
        capture("ar.png");
        onUi(() -> {
            clickButton("copy");
            clickButton("clear");
            clickButton("paste");
        });
        if (!arabic.equals(text("input")) || shown("copy")) throw new AssertionError("clear or paste failed");
        var prefs = activity.getPreferences(0);
        if (!"ar".equals(prefs.getString("to", null)) || !"".equals(prefs.getString("from", null))) {
            throw new AssertionError("pair not saved");
        }
    }

    private void sharedText() throws Exception {
        checkReady();
        if (!"会議は来週の月曜日に変更されました。".equals(text("input")) || !enabled("start")) {
            throw new AssertionError("shared text was not ready for editing");
        }
        onUi(() -> clickButton("start"));
        waitForTranslation();
        if (!text("output").contains("next Monday")) throw new AssertionError(text("output"));
        var monitor = addMonitor(new IntentFilter(Intent.ACTION_CHOOSER), new ActivityResult(Activity.RESULT_CANCELED, null), true);
        try {
            onUi(() -> clickButton("share"));
            if (!checkMonitorHit(monitor, 1)) throw new AssertionError("missing Android chooser");
        } finally { removeMonitor(monitor); }
        onUi(() -> clickButton("start"));
        waitFor(() -> imeVisible(true), 5000, "keyboard for new translation");
        if (!text("input").isEmpty() || !text("output").isEmpty() || enabled("start")) {
            throw new AssertionError("new translation did not reset editor");
        }
        emit("share", "received plain text, translated, intercepted chooser, reset editor");
    }

    private void allTargets() throws Exception {
        checkReady();
        pick("sourceButton", "", "自動判別");
        Class<?> type = Class.forName("dev.rodin.mt.Language");
        var code = type.getDeclaredField("code");
        var label = type.getDeclaredField("label");
        code.setAccessible(true);
        label.setAccessible(true);
        int count = 0;
        for (Object item : type.getEnumConstants()) {
            String target = (String)code.get(item);
            if (target.isEmpty()) continue;
            pick("targetButton", target, (String)label.get(item));
            onUi(() -> {
                ((EditText)field("input")).setText(target.equals("en") ? "おはようございます。" : "Good morning.");
                clickButton("start");
            });
            waitForTranslation();
            String out = text("output");
            if (out.isBlank() || out.contains("\uFFFD")) throw new AssertionError(target + " invalid output");
            emit("target", target + " " + out);
            count++;
        }
        if (count != 53) throw new AssertionError("expected 53 targets, got " + count);
    }

    private void paste(String expected) throws Exception {
        onUi(() -> clickButton("copy"));
        onUi(() -> {
            var clip = activity.getSystemService(ClipboardManager.class).getPrimaryClip();
            if (clip == null || !expected.contentEquals(clip.getItemAt(0).getText())) throw new AssertionError("clipboard differs");
        });
        if (getContext().getApplicationInfo().uid == getTargetContext().getApplicationInfo().uid) {
            throw new AssertionError("paste test is not a separate UID");
        }
        String launch = shell("am start -W -n dev.rodin.mt.bench/.PasteProbe");
        if (launch.contains("Error")) throw new AssertionError(launch);
        waitFor(() -> pasteField() != null, 8_000, "focus in separate UID");
        var field = pasteField();
        if (field == null || !field.performAction(AccessibilityNodeInfo.ACTION_PASTE)) {
            throw new AssertionError("paste action unavailable");
        }
        waitFor(() -> {
            var pasted = pasteField();
            return pasted != null && expected.contentEquals(String.valueOf(pasted.getText()));
        }, 8_000, "match pasted text in separate UID");
        emit("clipboard", "exact result pasted into EditText of separate bench APK/UID");
        automation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK);
    }

    private AccessibilityNodeInfo pasteField() {
        var root = automation.getRootInActiveWindow();
        if (root == null || !"dev.rodin.mt.bench".contentEquals(root.getPackageName())) return null;
        var focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        return focused != null && focused.isEditable() ? focused : null;
    }

    private void resume() throws Exception {
        checkReady();
        start(LONG_SOURCE, true, false);
        waitFor(() -> text("status").equals("翻訳中"), 30_000, "inference before backgrounding");
        onUi(() -> { if (!activity.moveTaskToBack(true)) throw new AssertionError("moveTaskToBack failed"); });
        waitFor(() -> !flag("foreground"), 8_000, "Activity stopped");
        var worker = (ExecutorService)field("worker");
        long handle = worker.submit(() -> {
            Object translator = field("translator");
            var f = translator.getClass().getDeclaredField("handle");
            f.setAccessible(true);
            return f.getLong(translator);
        }).get(35, TimeUnit.SECONDS);
        if (handle != 0) throw new AssertionError("stopped Activity retained its native session");
        emit("resume", "native session closed after backgrounding");
        shell("am start -W -n dev.rodin.mt/.MainActivity --activity-single-top");
        waitFor(() -> flag("foreground") && enabled("start"), 12_000, "Activity resumed");
        translate("会議は来週の月曜日に変更されました。", "next Monday", false);
    }

    private void chooseForm(String label, String code) throws Exception {
        onUi(() -> clickButton("settings"));
        waitFor(() -> {
            var root = automation.getRootInActiveWindow();
            if (root == null) return false;
            for (var node : candidates(root, label)) if (press(node)) return true;
            return false;
        }, 5000, "choose " + label);
        waitFor(() -> code.equals(activity.getPreferences(0).getString("form", null)), 5000, "save form");
        capture("settings-" + code + ".png");
        automation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK);
        waitFor(() -> activity.hasWindowFocus(), 5000, "back to editor");
    }

    private void settings() throws Exception {
        checkReady();
        String draft = "This system is convenient.";
        onUi(() -> {
            clickButton("swap");
            ((EditText)field("input")).setText(draft);
        });
        chooseForm("敬体", "polite");
        if (!draft.equals(text("input"))) throw new AssertionError("lost draft");
        translate(draft, "便利です", true);
        chooseForm("常体", "plain");
        if (!draft.equals(text("input")) || shown("copy")) throw new AssertionError("stale form");
        translate(draft, "便利だ", true);
        String english = translate("会議は来週の月曜日に変更されました。", "next Monday", false);
        chooseForm("指定なし", "");
        if (!english.equals(text("output"))) throw new AssertionError("Japanese form affected English");
        emit("settings", "Japanese style, preserved draft and English result");
    }

    private void debug(boolean enabled) {
        onUi(() -> {
            var debug = (CheckBox)field("debug");
            debug.setOnCheckedChangeListener(null);
            debug.setChecked(enabled);
        });
    }

    private String[] stats() {
        var result = new AtomicReference<String[]>();
        onUi(() -> result.set((String[])field("latestStats")));
        return result.get();
    }

    private void longTranslation() throws Exception {
        checkReady();
        debug(true);
        var source = new StringBuilder("The first event is in room 3812.\n\n");
        for (int i = 1; i <= 16; i++) {
            source.append("Notice ").append(i).append(". ").append(LONG_SOURCE.replace("Saturday",
                    i % 2 == 0 ? "Monday" : "Sunday")).append("\n\n");
        }
        source.append("For the final event please use room 9247.");
        start(source.toString(), true, true);
        waitFor(() -> shown("statsButton") && text("status").contains(" / "), 30000, "split progress");
        emit("parts", text("status") + " chars=" + source.length());
        onUi(() -> clickButton("statsButton"));
        waitFor(() -> stats() != null && !stats()[7].equals("—"), 90000, "first token");
        capture("stats-live.png");
        automation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK);
        waitFor(() -> activity.hasWindowFocus(), 5000, "return to long translation");
        capture("long-live.png");
        waitFor(() -> shown("copy") || enabled("start"), 300000, "long result");
        String output = text("output");
        String[] values = stats();
        emit("metrics", java.util.Arrays.toString(values));
        emit("result", "chars=" + output.length() + " status=" + text("status"));
        if (!output.contains("3812") || !output.contains("9247") || output.contains("\uFFFD")
                || flag("truncated") || !shown("copy") || !output.contains("\n\n")
                || Integer.parseInt(values[4].replace(",", "")) <= 512) {
            throw new AssertionError("incomplete result: " + output.substring(Math.max(0, output.length() - 100)));
        }
        onUi(() -> clickButton("statsButton"));
        capture("stats-final.png");
        automation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK);
        waitFor(() -> activity.hasWindowFocus(), 5000, "return to result");
        onUi(() -> clickButton("clear"));
        if (shown("statsButton") || stats() != null) throw new AssertionError("stale stats");
    }

    private void streamAndCancel() throws Exception {
        checkReady();
        debug(true);
        start(LONG_SOURCE, true, true);
        waitFor(() -> "途中訳".equals(text("outputTitle")) && !text("output").isEmpty(), 30_000, "visible partial result");
        if (shown("copy") || text("output").indexOf('\uFFFD') != -1) throw new AssertionError("invalid partial result UI");
        onUi(() -> clickButton("cancel"));
        waitFor(() -> "中断しました。".equals(text("status")), 12_000, "cancelled stream");
        if (!text("output").isEmpty() || shown("copy")) throw new AssertionError("stale output after cancel");
        if (stats() == null || !"中断".equals(stats()[11])) throw new AssertionError("missing cancellation metrics");
        start("This is a short test.", true, false);
        waitForTranslation();
        if (stats() == null || stats()[7].equals("—") || stats()[4].equals("0")) {
            throw new AssertionError("missing stats without live text");
        }
        debug(false);
        emit("stream", "valid partial output, no copy action, cleared after cancellation");
        translate("会議は来週の月曜日に変更されました。", "next Monday", false);
        if (shown("statsButton")) throw new AssertionError("debug display not disabled");
    }

    private void start(String source, boolean japanese, boolean partial) {
        onUi(() -> {
            var stream = (CheckBox)field("stream");
            stream.setOnCheckedChangeListener(null); // no mutation of the owner's preference
            stream.setChecked(partial);
            if (textOnUi("targetButton").equals("日本語") != japanese) clickButton("swap");
            ((EditText)field("input")).setText(source);
            clickButton("start");
        });
    }

    private boolean flag(String name) {
        var value = new AtomicReference<Boolean>(); onUi(() -> value.set((Boolean)field(name))); return value.get();
    }

    private void review() throws Exception {
        checkReady();
        // Compare completed-output layouts under identical settings without touching preferences.
        onUi(() -> {
            var stream = (android.widget.CheckBox)field("stream");
            stream.setOnCheckedChangeListener(null);
            stream.setChecked(false);
        });
        String source = "会議は来週の月曜日に変更されました。";
        if (!text("input").isEmpty() || !text("output").isEmpty()) throw new AssertionError("new screen is not empty");
        reviewGeometry("empty");
        capture("review-empty.png");
        onUi(() -> button("paste").setPressed(true));
        capture("review-paste.png");
        onUi(() -> button("paste").setPressed(false));
        onUi(() -> {
            var input = (EditText)field("input");
            input.setText(source);
            input.setSelection(input.length());
            input.requestFocus();
            activity.getSystemService(InputMethodManager.class).showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
        });
        waitFor(() -> imeVisible(true), 12_000, "IME shown");
        SystemClock.sleep(350);
        reviewGeometry("ime");
        capture("review-ime.png");
        translate(source, "next Monday", false);
        waitFor(() -> imeVisible(false), 4_000, "IME dismissed on translate");
        reviewGeometry("result");
        capture("review-result.png");
    }

    private boolean imeVisible(boolean expected) {
        var value = new AtomicReference<Boolean>();
        onUi(() -> value.set(((View)field("root")).getRootWindowInsets().isVisible(WindowInsets.Type.ime()) == expected));
        return value.get();
    }

    private void reviewGeometry(String stage) {
        var line = new AtomicReference<String>();
        onUi(() -> {
            Rect editor = new Rect(), action = new Rect();
            boolean editorVisible = ((View)field("input")).getGlobalVisibleRect(editor);
            if ((!editorVisible && !stage.equals("result")) || !button("start").getGlobalVisibleRect(action)) {
                throw new AssertionError("missing visible editor/action in " + stage);
            }
            if (!editorVisible) editor.setEmpty();
            float density = activity.getResources().getDisplayMetrics().density;
            var config = activity.getResources().getConfiguration();
            boolean dark = (config.uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
            line.set(String.format(java.util.Locale.ROOT, "%s; dark=%s font_scale=%.1f input_top_dp=%.1f input_visible_dp=%.1f translate_height_dp=%.1f",
                    stage, dark, config.fontScale, editor.top/density, editor.height()/density, action.height()/density));
        });
        emit("review", line.get());
    }

    private void layout() throws Exception {
        checkReady();
        var config = activity.getResources().getConfiguration();
        boolean dark = (config.uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        if (dark != "yes".equals(args.getString("theme")) || config.fontScale != Float.parseFloat(args.getString("font_scale", "2.0"))) {
            throw new AssertionError("requested per-Activity theme/fontScale not applied");
        }
        onUi(() -> {
            EditText input = (EditText)field("input");
            input.setText("これは入力欄と翻訳ボタンの表示を確認するための文章です。");
            input.requestFocus();
            activity.getSystemService(InputMethodManager.class).showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
        });
        waitFor(() -> {
            var value = new AtomicReference<Boolean>();
            onUi(() -> value.set(((View)field("root")).getRootWindowInsets().isVisible(WindowInsets.Type.ime())));
            return value.get();
        }, 12_000, "visible IME");
        // Let the Activity's layout and one-shot focus scroll settle before checking rectangles.
        SystemClock.sleep(360);
        var row = new JSONObject();
        onUi(() -> {
            View action = button("start");
            View root = (View)field("root");
            Rect visible = new Rect();
            int ime = root.getRootWindowInsets().getInsets(WindowInsets.Type.ime()).bottom;
            float density = activity.getResources().getDisplayMetrics().density;
            if (!action.getGlobalVisibleRect(visible) || visible.height() < 48 * density - 1
                    || visible.bottom > root.getRootView().getHeight() - ime + 3) {
                throw new AssertionError("translate button clipped or behind keyboard: " + visible + ", IME=" + ime);
            }
            Rect editor = new Rect();
            if (!((View)field("input")).getGlobalVisibleRect(editor) || editor.height() < 80 * density) {
                throw new AssertionError("insufficient visible editor above keyboard: " + editor);
            }
            try { row.put("font_scale", config.fontScale).put("dark", dark).put("ime_px", ime)
                    .put("visible_action_dp", visible.height()/density).put("visible_input_dp", editor.height()/density)
                    .put("button_above_ime", true); }
            catch (Exception e) { throw new AssertionError(e); }
        });
        emit("layout", row.toString());
        capture(dark ? "dark-ime.png" : "light-ime.png");
        translate("会議は来週の月曜日に変更されました。", "next Monday", false);
        capture(dark ? "dark-result.png" : "light-result.png");
    }

    private void capture(String name) throws Exception {
        String suite = args.getString("capture", "no");
        if (!suite.equals("yes")) return;
        waitForIdleSync();
        SystemClock.sleep(240);
        var root = automation.getRootInActiveWindow();
        if (root == null || !"dev.rodin.mt".contentEquals(root.getPackageName())) throw new AssertionError("screenshot not on own app");
        Bitmap bmp = automation.takeScreenshot();
        if (bmp == null) throw new AssertionError("own app screenshot unavailable");
        Bitmap resized = Bitmap.createScaledBitmap(bmp, 500, Math.round(bmp.getHeight() * 500f / bmp.getWidth()), true);
        try (var out = new FileOutputStream(new File(activity.getCacheDir(), name))) {
            if (!resized.compress(Bitmap.CompressFormat.PNG, 100, out)) throw new AssertionError("screenshot compression failed");
        } finally { if (resized != bmp) resized.recycle(); bmp.recycle(); }
        emit("capture", name);
    }

    private void clickImport(boolean missing) {
        onUi(() -> {
            if (missing) clickButton("add");
            else {
                clickButton("settings");
                clickButton("replace");
            }
        });
    }
    private static List<AccessibilityNodeInfo> candidates(AccessibilityNodeInfo root, String name) {
        var out = new ArrayList<AccessibilityNodeInfo>();
        for (var node : root.findAccessibilityNodeInfosByText(name)) {
            if (String.valueOf(node.getText()).contains(name) || String.valueOf(node.getContentDescription()).contains(name)) out.add(node);
        }
        return out;
    }
    private static boolean press(AccessibilityNodeInfo node) {
        for (int depth=0; node!=null && depth<5; depth++,node=node.getParent()) {
            if (node.isClickable() && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true;
        }
        return false;
    }
    private String shell(String cmd) throws Exception {
        try (var fd = automation.executeShellCommand(cmd); var s = new ParcelFileDescriptor.AutoCloseInputStream(fd)) {
            return new String(s.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
    }
    private static String sha(File file) throws Exception {
        var sum = java.security.MessageDigest.getInstance("SHA-256");
        try (var in = new java.io.FileInputStream(file)) {
            byte[] b = new byte[262144];
            for (int n; (n=in.read(b))!=-1;) sum.update(b,0,n);
        }
        var hex = new StringBuilder(64);
        for (byte b : sum.digest()) hex.append(Character.forDigit((b >>> 4)&15,16)).append(Character.forDigit(b&15,16));
        return hex.toString();
    }
    private void emit(String phase, String value) { var b = new Bundle(); b.putString(phase,value); sendStatus(1,b); }
    private Object field(String name) {
        try { var f = MainActivity.class.getDeclaredField(name); f.setAccessible(true); return f.get(activity); }
        catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }
    private Button button(String name) { return (Button)field(name); }
    private String textOnUi(String name) { return button(name).getText().toString(); }
    private void clickButton(String name) {
        Button view = button(name);
        if (!view.isEnabled() || view.getVisibility() != View.VISIBLE || !view.performClick()) throw new AssertionError("cannot click " + name);
    }
    private String text(String name) {
        var value = new AtomicReference<String>();
        onUi(() -> value.set(((TextView)field(name)).getText().toString()));
        return value.get();
    }
    private boolean shown(String name) {
        var value = new AtomicReference<Boolean>(); onUi(() -> value.set(((View)field(name)).isShown())); return value.get();
    }
    private boolean enabled(String name) {
        var value = new AtomicReference<Boolean>(); onUi(() -> value.set(((View)field(name)).isEnabled())); return value.get();
    }
    private void onUi(Runnable task) {
        var error = new AtomicReference<Throwable>();
        runOnMainSync(() -> { try { task.run(); } catch (Throwable e) { error.set(e); } });
        if (error.get() != null) throw new AssertionError("UI operation failed", error.get());
    }
    private static void waitFor(BooleanSupplier check, long timeout, String message) {
        long end = SystemClock.uptimeMillis()+timeout;
        while (SystemClock.uptimeMillis()<end) { if (check.getAsBoolean()) return; SystemClock.sleep(30); }
        throw new AssertionError("timeout: " + message);
    }
}
