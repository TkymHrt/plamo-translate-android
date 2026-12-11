package dev.rodin.mt;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

final class StreamingText {
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}]+(?:['’\\-][\\p{L}\\p{N}]+)*(?=\\s|[,.!?;:…])");
    private StreamingText() {}

    static String decodePrefix(byte[] bytes) {
        var decoded = CharBuffer.allocate(bytes.length);
        // endOfInput=false: a final 1–3 byte incomplete scalar is not an error.
        var state = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes), decoded, false);
        return state.isError() ? "" : decoded.flip().toString();
    }

    static boolean readable(String text, boolean toJapanese) {
        if (toJapanese) {
            return text.codePoints().filter(cp -> {
                var script = Character.UnicodeScript.of(cp);
                return script == Character.UnicodeScript.HAN || script == Character.UnicodeScript.HIRAGANA
                        || script == Character.UnicodeScript.KATAKANA;
            }).limit(6).count() >= 6;
        }
        var words = WORD.matcher(text);
        return words.find() && words.find() && words.find();
    }
}
