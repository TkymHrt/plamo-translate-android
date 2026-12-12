package dev.rodin.mt;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

final class StreamingText {
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}\\p{M}]+(?:['’\\-][\\p{L}\\p{N}\\p{M}]+)*(?=\\s|\\p{P})");
    private StreamingText() {}

    static String decodePrefix(byte[] bytes) {
        var decoded = CharBuffer.allocate(bytes.length);
        // endOfInput=false: a final 1–3 byte incomplete scalar is not an error.
        var state = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes), decoded, false);
        return state.isError() ? "" : decoded.flip().toString();
    }

    static boolean readable(String text) {
        // Scripts without regular word separators should not wait for three spaces.
        if (text.codePoints().filter(cp -> {
            switch (Character.UnicodeScript.of(cp)) {
                case HAN: case HIRAGANA: case KATAKANA: case THAI: case KHMER: case MYANMAR:
                    return Character.isLetter(cp);
                default: return false;
            }
        }).limit(6).count() >= 6) return true;
        var words = WORD.matcher(text);
        return words.find() && words.find() && words.find();
    }
}
