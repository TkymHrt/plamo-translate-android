package dev.rodin.mt;

import android.content.Context;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/** The activity and bound service share a single serial queue, including imports and close. */
final class Translator implements AutoCloseable {
    static final java.util.concurrent.ExecutorService WORKER = java.util.concurrent.Executors.newSingleThreadExecutor();
    static final Translator SHARED = new Translator();
    enum Form {
        DEFAULT("", "指定なし"), POLITE("polite", "敬体（です・ます）"), PLAIN("plain", "常体（だ・である）");

        final String code, label;
        Form(String code, String label) { this.code = code; this.label = label; }

        static Form find(String code) {
            for (Form form : values()) if (form.code.equals(code)) return form;
            return DEFAULT;
        }
    }

    private long handle;

    static final class Result {
        final String text;
        private final boolean truncated;
        Result(String text, boolean truncated) { this.text = text; this.truncated = truncated; }
        boolean truncated() { return truncated; }
    }

    Result translate(Context context, Language from, Language to, Form form, String source, AtomicBoolean cancelled,
                     Consumer<String> progress, Consumer<String> status, TranslationStats stats) {
        if (to == Language.AUTO || from == to) throw new IllegalArgumentException("invalid language pair");
        source = source.strip();
        if (source.isEmpty()) throw new IllegalArgumentException("原文を入力してください。");
        if (!Model.ready(context)) throw new IllegalStateException("モデルがありません。");
        if (cancelled.get()) throw new IllegalStateException("cancelled");
        if (handle == 0) {
            status.accept("モデルを準備中");
            stats.publish("モデルを準備中");
            handle = Native.open(Model.file(context).getAbsolutePath().getBytes(StandardCharsets.UTF_8));
        }
        if (cancelled.get()) throw new IllegalStateException("cancelled");
        status.accept("原文を確認中");
        stats.publish("原文を確認中");
        var parts = TextParts.plan(source, text -> {
            if (cancelled.get()) throw new IllegalStateException("cancelled");
            return Native.count(handle, text.getBytes(StandardCharsets.UTF_8));
        });
        var translated = new StringBuilder();
        for (int i = 0; i < parts.size();) {
            if (cancelled.get()) throw new IllegalStateException("cancelled");
            var part = parts.get(i);
            String gap = part.gapAfter(translated);
            status.accept(parts.size() == 1 ? "翻訳中" : "翻訳中　" + (i + 1) + " / " + parts.size());
            stats.begin(i + 1, parts.size());
            byte[] raw = Native.translate(handle, from.code.getBytes(StandardCharsets.US_ASCII),
                    to.code.getBytes(StandardCharsets.US_ASCII), form.code.getBytes(StandardCharsets.US_ASCII),
                    part.text.getBytes(StandardCharsets.UTF_8), cancelled, progress != null, stats.enabled(),
                    (prefix, prompt, generated, eval, gen, reason) -> {
                        stats.sample(prompt, generated, eval, gen, reason);
                        if (prefix == null || cancelled.get()) return;
                        String text = StreamingText.decodePrefix(prefix);
                        if (StreamingText.readable(text)) progress.accept(translated.toString() + gap + text.strip());
                    });
            if (stats.limited() && TextParts.retrySmaller(parts, i)) {
                if (progress != null) progress.accept(translated.toString());
                continue;
            }
            String text = StreamingText.decodePrefix(raw).strip();
            if (text.isEmpty()) throw new IllegalStateException("翻訳結果が空です。");
            translated.append(gap).append(text);
            if (stats.limited()) break;
            ++i;
            if (progress != null && i < parts.size()) progress.accept(translated.toString());
        }
        stats.finish();
        return new Result(translated.toString(), stats.limited());
    }

    @Override public void close() {
        if (handle != 0) Native.close(handle);
        handle = 0;
    }
}
