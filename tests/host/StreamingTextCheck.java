package dev.rodin.mt;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** Host-side unit checks. Run with StreamingText.java, no Android SDK needed. */
public final class StreamingTextCheck {
    public static void main(String[] args) {
        for (String text : new String[] {"春の風が吹く🌸。", "Café résumé — 🗺️", "翻訳ができました", "𠮷野へ行く",
                "안녕하세요", "下週一開會", "مرحبًا بالعالم", "สวัสดีครับ"}) {
            var bytes = text.getBytes(StandardCharsets.UTF_8);
            String previous = "";
            for (int length = 0; length <= bytes.length; ++length) {
                String prefix = StreamingText.decodePrefix(Arrays.copyOf(bytes, length));
                if (!text.startsWith(prefix) || !prefix.startsWith(previous) || prefix.indexOf('\uFFFD') >= 0
                    || prefix.codePoints().anyMatch(cp -> cp >= 0xD800 && cp <= 0xDFFF)) {
                    throw new AssertionError("broken UTF-8 prefix at " + length + ": " + text);
                }
                previous = prefix;
            }
            if (!previous.equals(text)) throw new AssertionError("final text differs");
        }
        if (!StreamingText.decodePrefix(new byte[]{'a', (byte)0xFF}).isEmpty()) throw new AssertionError("invalid UTF-8 accepted");
        if (StreamingText.readable("One unfinished") || !StreamingText.readable("One small step.")
            || StreamingText.readable("訳文") || !StreamingText.readable("日本語の訳文です。")
            || !StreamingText.readable("明天上午十点开会") || !StreamingText.readable("สวัสดีครับ")
            || !StreamingText.readable("आप कैसे हैं।")) {
            throw new AssertionError("unexpected initial-display threshold");
        }
        System.out.println("PASS: every UTF-8 boundary, malformed input and multilingual display thresholds");
    }
}
