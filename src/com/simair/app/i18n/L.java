package com.simair.app.i18n;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.View;
import java.util.Locale;

/**
 * Two-language localization for this fork: English is the base language
 * (it replaced the original Chinese), Arabic is the added localization.
 *
 * Language resolution:
 *   - Preference "system" (default): follow the device language.
 *     An Arabic device gets Arabic; every other device language gets English.
 *   - Preference "ar" / "en": explicit user choice from the in-app switcher.
 *
 * Usage: L.t("English text", "النص العربي") at the point of display.
 * Never call L.t(...) from a static initializer, enum constant or static
 * final field: the value would be frozen in whichever language was active
 * when the class loaded and would not follow a language switch. Store the
 * English/Arabic pair instead and resolve it in a method.
 */
public final class L {

    public static final String PREFS_NAME = "simair_language";
    public static final String KEY_LANGUAGE = "language";
    public static final String LANG_SYSTEM = "system";
    public static final String LANG_ARABIC = "ar";
    public static final String LANG_ENGLISH = "en";

    private static volatile boolean initialized;
    private static volatile boolean arabic;

    private L() {}

    /** Reads the persisted preference and resolves the active language. Safe to call repeatedly. */
    public static void init(Context context) {
        if (context == null) return;
        String pref = getLanguagePref(context);
        if (LANG_ARABIC.equals(pref)) {
            arabic = true;
        } else if (LANG_ENGLISH.equals(pref)) {
            arabic = false;
        } else {
            arabic = deviceIsArabic();
        }
        initialized = true;
    }

    private static boolean deviceIsArabic() {
        String lang = Locale.getDefault().getLanguage();
        return lang != null && lang.toLowerCase(Locale.ROOT).startsWith("ar");
    }

    public static String getLanguagePref(Context context) {
        if (context == null) return LANG_SYSTEM;
        SharedPreferences sp = context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        String pref = sp.getString(KEY_LANGUAGE, LANG_SYSTEM);
        if (LANG_ARABIC.equals(pref) || LANG_ENGLISH.equals(pref)) return pref;
        return LANG_SYSTEM;
    }

    /** Persists the choice ("system" / "ar" / "en") and applies it immediately. */
    public static void setLanguage(Context context, String pref) {
        if (context == null) return;
        String value = (LANG_ARABIC.equals(pref) || LANG_ENGLISH.equals(pref))
                ? pref : LANG_SYSTEM;
        context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putString(KEY_LANGUAGE, value).apply();
        init(context);
    }

    public static boolean isArabic() {
        if (!initialized) return deviceIsArabic();
        return arabic;
    }

    public static boolean isRtl() {
        return isArabic();
    }

    /** Returns the Arabic text when Arabic is active, otherwise the English base text. */
    public static String t(String en, String ar) {
        return isArabic() ? ar : en;
    }

    /**
     * Formatted variant. Use positional placeholders (%1$s, %2$d, ...) in both
     * strings so Arabic word order can differ from English. Western digits are
     * kept in both languages so MCC/MNC, versions and counts stay readable.
     */
    public static String f(String en, String ar, Object... args) {
        return String.format(Locale.ROOT, t(en, ar), args);
    }

    /** Applies the active layout direction to a root view (activity, dialog or sheet). */
    public static void applyDirection(View root) {
        if (root == null) return;
        root.setLayoutDirection(isRtl()
                ? View.LAYOUT_DIRECTION_RTL
                : View.LAYOUT_DIRECTION_LTR);
    }
}
