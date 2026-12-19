package com.simair.app.priv;

import com.simair.app.i18n.L;

/**
 * Privilege channel modes:
 * - AUTO: smart automatic selection between Shizuku and native Root,
 *   based on the device environment and grant state;
 * - SHIZUKU: force the Shizuku no-Root channel;
 * - ROOT: force the native Root channel (su + a separate UID 0 privileged
 *   process), with no need to install or start Shizuku.
 *
 * The public title/desc fields hold the English base text; use
 * localizedTitle()/localizedDesc() for display so the text follows the
 * active language (enum constants must not call L.t at class-load time).
 */
public enum PrivMode {
    AUTO("Smart automatic",
            "التلقائي الذكي",
            "Automatically detects the Shizuku and native Root channels",
            "يكتشف تلقائياً قناتي Shizuku وRoot الأصلية"),
    ROOT("Native Root mode",
            "وضع Root الأصلي",
            "Direct su + separate UID 0 process, no Shizuku needed",
            "اتصال مباشر عبر su وعملية منفصلة بصلاحية UID 0، دون الحاجة إلى Shizuku"),
    SHIZUKU("Shizuku mode",
            "وضع Shizuku",
            "No-Root wireless debugging / ADB privilege channel",
            "قناة صلاحيات عبر التصحيح اللاسلكي / ADB دون Root");

    /** English base title. Prefer localizedTitle() for display. */
    public final String title;
    public final String titleAr;
    /** English base description. Prefer localizedDesc() for display. */
    public final String desc;
    public final String descAr;

    PrivMode(String title, String titleAr, String desc, String descAr) {
        this.title = title;
        this.titleAr = titleAr;
        this.desc = desc;
        this.descAr = descAr;
    }

    public String localizedTitle() {
        return L.t(title, titleAr);
    }

    public String localizedDesc() {
        return L.t(desc, descAr);
    }

    public static PrivMode parse(String raw) {
        if (raw == null || raw.trim().isEmpty()) return AUTO;
        for (PrivMode m : values()) {
            if (m.name().equalsIgnoreCase(raw.trim())) {
                return m;
            }
        }
        return AUTO;
    }
}
