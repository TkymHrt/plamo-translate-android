package dev.rodin.mt;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

public final class TextPartsCheck {
    private static String join(List<TextParts.Part> parts) {
        StringBuilder out = new StringBuilder();
        for (var part : parts) {
            if (part.text.isBlank() || Character.isLowSurrogate(part.text.charAt(0))
                    || Character.isHighSurrogate(part.text.charAt(part.text.length() - 1))) {
                throw new AssertionError("empty or broken span");
            }
            out.append(part.separator).append(part.text);
        }
        return out.toString();
    }

    public static void main(String[] args) {
        int budget = TextParts.SOURCE_BUDGET;
        if (TextParts.plan("a".repeat(budget), String::length).size() != 1) throw new AssertionError("exact fit");
        if (TextParts.plan("a".repeat(5000), s -> 500).size() != 1) throw new AssertionError("character cutoff");
        for (String source : new String[] {
                "𠮷".repeat(4099), "日英の文章。次の文です。".repeat(500),
                ("Bonjour! Hello!\r\n\r\nこんにちは。\t  שלום ").repeat(3000),
                "a" + " ".repeat(6000) + "b", "Z".repeat(90000), "e\u0301".repeat(1281) }) {
            var parts = TextParts.plan(source, String::length);
            if (!join(parts).equals(source.strip()) || parts.stream().anyMatch(p -> p.text.length() > budget)) {
                throw new AssertionError("content or budget");
            }
        }
        String source = "a".repeat(800) + "\n\n" + "b".repeat(750);
        var parts = TextParts.plan(source, String::length);
        if (parts.size() != 2 || !parts.get(1).separator.equals("\n\n")) throw new AssertionError("paragraph");
        if (!parts.get(1).gapAfter(new StringBuilder("Hello.")).equals("\n\n")
                || !parts.get(0).gapAfter(new StringBuilder("Hello.")).equals(" ")) throw new AssertionError("sentence gap");
        if (!TextParts.retrySmaller(parts, 1) || !TextParts.retrySmaller(parts, 1)
                || TextParts.retrySmaller(parts, 1) || !join(parts).equals(source)) throw new AssertionError("retry");
        var values = new AtomicReference<String[]>();
        var stats = new TranslationStats(System.nanoTime(), values::set);
        stats.begin(1, 2);
        stats.sample(300, 0, 2_000_000_000L, 0, 0);
        stats.sample(300, 30, 2_000_000_000L, 1_000_000_000L, 0);
        stats.sample(300, 30, 2_000_000_000L, 1_000_000_000L, 1);
        stats.begin(2, 2);
        stats.sample(100, 10, 2_000_000_000L, 1_000_000_000L, 5);
        stats.finish();
        var result = values.get();
        if (!result[1].equals("400") || !result[4].equals("40") || !result[3].equals("100.0 tok/s")
                || !result[6].equals("20.0 tok/s") || !result[9].equals("2") || !result[11].equals("ターン終了")) {
            throw new AssertionError(java.util.Arrays.toString(result));
        }
        System.out.println("PASS: text boundaries, separators, retries and cumulative measurements");
    }
}
