package dev.rodin.mt;

import java.util.HashSet;
import java.util.Set;

public final class LanguageCheck {
    public static void main(String[] args) {
        // https://huggingface.co/pfnet/plamo-3-translate-0.8b-GGUF#supported-languages
        var expected = new HashSet<>(Set.of(("ja en zh-hans zh-hant ko ar az be bg bn ca ceb de es et eu fa fr gu he hi hr "
                + "hu hy id it jv ka kk km lt lv ml mr ms my ne nl pa pl ru si sk sl sr sw ta te th tl ur uz vi").split(" ")));
        for (Language item : Language.values()) {
            if (item == Language.AUTO) continue;
            if (!expected.remove(item.code) || Language.find(item.code, null) != item
                    || !item.matches(item.label) || !item.matches(item.code) || !item.matches(item.localName)) {
                throw new AssertionError(item);
            }
        }
        if (!expected.isEmpty() || Language.find("unknown", Language.JA) != Language.JA
                || !Language.FR.matches(" French ") || !Language.KO.matches("한국어")
                || !Language.HANT.matches("繁体") || Language.HANS.matches("繁体")) {
            throw new AssertionError("language search or coverage: " + expected);
        }
        System.out.println("PASS: 53 PFML3 languages, lookup and search");
    }
}
