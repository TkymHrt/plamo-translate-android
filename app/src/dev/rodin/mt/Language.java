package dev.rodin.mt;

import java.util.Locale;

/** PFML3 codes, including the two distinct Chinese writing systems. */
enum Language {
    AUTO("", "自動判別"), JA("ja", "日本語"), EN("en", "英語"),
    KO("ko", "韓国語"), HANS("zh-hans", "簡体字中国語"), HANT("zh-hant", "繁体字中国語"),
    AZ("az", "アゼルバイジャン語"), AR("ar", "アラビア語"), HY("hy", "アルメニア語"),
    IT("it", "イタリア語"), ID("id", "インドネシア語"), UZ("uz", "ウズベク語"),
    UR("ur", "ウルドゥー語"), ET("et", "エストニア語"), NL("nl", "オランダ語"),
    KK("kk", "カザフ語"), CA("ca", "カタルーニャ語"), KM("km", "クメール語"),
    HR("hr", "クロアチア語"), GU("gu", "グジャラート語"), JV("jv", "ジャワ語"),
    KA("ka", "ジョージア語"), SI("si", "シンハラ語"), SW("sw", "スワヒリ語"),
    ES("es", "スペイン語"), SK("sk", "スロバキア語"), SL("sl", "スロベニア語"),
    CEB("ceb", "セブアノ語"), SR("sr", "セルビア語"), TH("th", "タイ語"),
    TL("tl", "タガログ語"), TA("ta", "タミル語"), TE("te", "テルグ語"),
    DE("de", "ドイツ語"), NE("ne", "ネパール語"), HU("hu", "ハンガリー語"),
    EU("eu", "バスク語"), PA("pa", "パンジャブ語"), HI("hi", "ヒンディー語"),
    FR("fr", "フランス語"), BG("bg", "ブルガリア語"), VI("vi", "ベトナム語"),
    BE("be", "ベラルーシ語"), BN("bn", "ベンガル語"), HE("he", "ヘブライ語"),
    FA("fa", "ペルシャ語"), PL("pl", "ポーランド語"), MR("mr", "マラーティー語"),
    ML("ml", "マラヤーラム語"), MS("ms", "マレー語"), MY("my", "ミャンマー語"),
    LV("lv", "ラトビア語"), LT("lt", "リトアニア語"), RU("ru", "ロシア語");

    final String code, label, localName;
    private final String search;

    Language(String code, String label) {
        this.code = code;
        this.label = label;
        Locale locale = Locale.forLanguageTag(code);
        localName = locale.getDisplayName(locale);
        search = (label + " " + localName + " " + locale.getDisplayName(Locale.ENGLISH)).toLowerCase(Locale.ROOT);
    }

    boolean matches(String query) {
        String key = query.strip().toLowerCase(Locale.ROOT);
        return code.startsWith(key) || search.contains(key);
    }

    static Language find(String code, Language fallback) {
        for (Language language : values()) if (language.code.equals(code)) return language;
        return fallback;
    }
}
