package dev.rodin.mt;

import java.util.Locale;
import java.util.function.Consumer;

/** Worker-owned counters. The UI receives only independent, formatted snapshots. */
final class TranslationStats {
    static final int LIMIT = 4;
    // Values match native/engine.cpp. Only a sampled EOT is reported as a turn end.
    private static final String[] STOPS = {"生成中", "生成終了", "終了タグ", "文頭トークン", "出力上限", "ターン終了"};
    static final String[] LABELS = {"翻訳区間", "入力トークン", "プロンプト評価", "プロンプト速度",
            "生成トークン", "生成時間", "生成速度", "最初のトークンまで", "キャッシュヒット",
            "出力チャンク", "合計時間", "停止理由"};

    private final Consumer<String[]> listener;
    private final long started;
    private long first, lastUpdate;
    private int index, parts, chunks, stop;
    private long totalPrompt, totalGenerated, totalEval, totalGen;
    private int prompt, generated;
    private long eval, gen;

    TranslationStats(long started, Consumer<String[]> listener) {
        this.started = started;
        this.listener = listener;
    }

    boolean enabled() { return listener != null; }
    boolean limited() { return stop == LIMIT; }

    void begin(int index, int parts) {
        this.index = index;
        this.parts = parts;
        totalPrompt += prompt;
        totalGenerated += generated;
        totalEval += eval;
        totalGen += gen;
        prompt = generated = stop = 0;
        eval = gen = 0;
        publish("入力を処理中");
    }

    void sample(int prompt, int generated, long eval, long gen, int reason) {
        stop = reason;
        if (!enabled()) return;
        long now = System.nanoTime();
        if (generated > this.generated) {
            if (chunks == 0) first = now - started;
            chunks++;
        }
        this.prompt = prompt;
        this.generated = generated;
        this.eval = eval;
        this.gen = gen;
        if (now - lastUpdate >= 250_000_000L || reason != 0) {
            publish(generated == 0 ? "入力を処理中" : "生成中");
            lastUpdate = now;
        }
    }

    void finish() { publish(STOPS[stop]); }

    void publish(String state) {
        if (!enabled()) return;
        long input = totalPrompt + prompt, output = totalGenerated + generated;
        long evaluation = totalEval + eval, generation = totalGen + gen;
        listener.accept(new String[] {
                parts == 0 ? "—" : index + " / " + parts,
                number(input), seconds(evaluation), speed(input, evaluation),
                number(output), seconds(generation), speed(output, generation),
                seconds(first), "0（再利用なし）", number(chunks),
                seconds(System.nanoTime() - started), state
        });
    }

    private static String number(long count) { return String.format(Locale.JAPAN, "%,d", count); }
    private static String seconds(long nanos) {
        return nanos == 0 ? "—" : String.format(Locale.JAPAN, "%.2f s", nanos / 1e9);
    }
    private static String speed(long tokens, long nanos) {
        return nanos < 1_000_000 || tokens == 0 ? "—" : String.format(Locale.JAPAN, "%.1f tok/s", tokens * 1e9 / nanos);
    }
}
