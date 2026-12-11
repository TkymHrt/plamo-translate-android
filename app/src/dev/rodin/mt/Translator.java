package dev.rodin.mt;

import android.content.Context;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/** A resident session owned exclusively by the Activity's serial worker. */
final class Translator implements AutoCloseable {
    static final int MAX_CHARS = 2500;
    private long handle;

    static final class Result {
        final String text;
        private final boolean truncated;
        Result(String text, boolean truncated) { this.text = text; this.truncated = truncated; }
        boolean truncated() { return truncated; }
    }

    Result translate(Context context, boolean toJapanese, String source, AtomicBoolean cancelled,
                     Consumer<String> progress, Consumer<Boolean> preparing) {
        source = source.strip();
        if (source.isEmpty()) throw new IllegalArgumentException("原文を入力してください。");
        if (source.length() > MAX_CHARS) throw new IllegalArgumentException("原文を分けて翻訳してください。");
        if (!Model.ready(context)) throw new IllegalStateException("モデルがありません。");
        if (cancelled.get()) throw new IllegalStateException("cancelled");
        if (handle == 0) {
            preparing.accept(true);
            handle = Native.open(Model.file(context).getAbsolutePath().getBytes(StandardCharsets.UTF_8));
        }
        if (cancelled.get()) throw new IllegalStateException("cancelled");
        preparing.accept(false);
        Native.Prefix sink = progress == null ? null : prefix -> {
            if (cancelled.get()) return;
            String text = StreamingText.decodePrefix(prefix);
            if (StreamingText.readable(text, toJapanese)) progress.accept(text.strip());
        };
        boolean[] truncated = new boolean[1];
        byte[] raw = Native.translate(handle, toJapanese, source.getBytes(StandardCharsets.UTF_8), cancelled, truncated, sink);
        String text = new String(raw, StandardCharsets.UTF_8).strip();
        if (text.isEmpty()) throw new IllegalStateException("翻訳結果が空です。");
        return new Result(text, truncated[0]);
    }

    @Override public void close() {
        if (handle != 0) Native.close(handle);
        handle = 0;
    }
}
