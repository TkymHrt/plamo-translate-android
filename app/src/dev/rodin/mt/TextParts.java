package dev.rodin.mt;

import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.ToIntFunction;

/** Keep the original separators between independently translated spans. */
final class TextParts {
    static final int SOURCE_BUDGET = 1280; // leave space for PFML3 and an expanding translation
    private static final int MAX_PROBE = 16384; // bound tokenizer work even for a very large paste

    static final class Part {
        final String separator, text;
        final int retries;
        Part(String separator, String text, int retries) {
            this.separator = separator;
            this.text = text;
            this.retries = retries;
        }

        String gapAfter(StringBuilder previous) {
            // A Japanese sentence boundary may become an English full stop without a space.
            if (separator.isEmpty() && previous.length() > 0
                    && ".!?".indexOf(previous.charAt(previous.length() - 1)) >= 0) return " ";
            return separator;
        }
    }

    private TextParts() {}

    static List<Part> plan(String source, ToIntFunction<String> tokens) {
        var parts = new ArrayList<Part>();
        divide(parts, "", source.strip(), tokens);
        return parts;
    }

    private static void divide(List<Part> parts, String separator, String text, ToIntFunction<String> tokens) {
        if (text.length() <= MAX_PROBE && tokens.applyAsInt(text) <= SOURCE_BUDGET) {
            parts.add(new Part(separator, text, 0));
            return;
        }
        Part[] pair = split(new Part(separator, text, 0));
        if (pair == null) throw new IllegalArgumentException("cannot split input");
        divide(parts, separator, pair[0].text, tokens);
        divide(parts, pair[1].separator, pair[1].text, tokens);
    }

    // A decoder that fills its context may have a much longer translation than the original.
    static boolean retrySmaller(List<Part> parts, int position) {
        Part part = parts.get(position);
        if (part.retries >= 2) return false;
        Part[] pair = split(part);
        if (pair == null) return false;
        parts.set(position, pair[0]);
        parts.add(position + 1, pair[1]);
        return true;
    }

    private static Part[] split(Part part) {
        String text = part.text;
        if (text.codePointCount(0, text.length()) < 2) return null;
        int middle = text.length() / 2;
        int cut = middle, best = 0;
        // Prefer paragraphs, then sentences, then spaces near the middle.
        for (int i = Math.max(1, middle / 2); i <= middle + middle / 2 && i < text.length(); i++) {
            char previous = text.charAt(i - 1);
            int rank = previous == '\n' || previous == '\r' ? 4
                    : "。！？!?।؟".indexOf(previous) >= 0 || (previous == '.' && Character.isWhitespace(text.charAt(i))) ? 3
                    : Character.isWhitespace(previous) ? 2 : 0;
            if (rank > best || (rank == best && Math.abs(i - middle) < Math.abs(cut - middle))) {
                cut = i;
                best = rank;
            }
        }
        if (best == 0) {
            BreakIterator clusters = BreakIterator.getCharacterInstance(Locale.ROOT);
            clusters.setText(text);
            cut = clusters.following(middle - 1);
            if (cut <= 0 || cut >= text.length()) cut = clusters.preceding(text.length());
            if (cut <= 0) return null;
        }
        String left = text.substring(0, cut).stripTrailing();
        String right = text.substring(cut).stripLeading();
        String gap = text.substring(left.length(), text.length() - right.length());
        return new Part[] {new Part(part.separator, left, part.retries + 1),
                new Part(gap, right, part.retries + 1)};
    }
}
