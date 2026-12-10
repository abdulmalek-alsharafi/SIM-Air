package com.github.nrfr.pro.core;

import android.content.Context;
import android.content.SharedPreferences;
import com.github.nrfr.pro.model.SimAuditInfo;

/**
 * 持久化保存每张 SIM 卡首次掩埋前的真实原始信息（用于 100% 无损还原），以及用户偏好设置。
 */
public final class OriginBackupStore {
    private static final String PREF = "nrfr_pro_stealth_store";

    public static final class OriginSnapshot {
        public final String origSimOp;       // e.g. "46001"
        public final String origSimName;     // e.g. "China Unicom"
        public final String origDisplayName; // e.g. "聯通"

        public OriginSnapshot(String origSimOp, String origSimName, String origDisplayName) {
            this.origSimOp = origSimOp == null ? "" : origSimOp;
            this.origSimName = origSimName == null ? "" : origSimName;
            this.origDisplayName = origDisplayName == null ? "" : origDisplayName;
        }
    }

    private OriginBackupStore() {}

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    /**
     * 仅在该 subId 尚未备份、且当前未处于深度 MCC/MNC 覆写态时记录原始值。
     */
    public static void backupIfAbsent(Context ctx, SimAuditInfo info) {
        if (ctx == null || info == null || info.subId <= 0) return;
        SharedPreferences sp = prefs(ctx);
        String keyOp = "orig_op_" + info.subId;
        String keyName = "orig_name_" + info.subId;
        String keyDisp = "orig_disp_" + info.subId;
        SharedPreferences.Editor ed = sp.edit();
        boolean changed = false;

        if (!sp.contains(keyOp) && info.simOperator != null && info.simOperator.length() >= 5) {
            ed.putString(keyOp, info.simOperator);
            changed = true;
        }
        if (!sp.contains(keyName) && !info.hasOverride()) {
            String bestName = !info.simOperatorName.isEmpty() ? info.simOperatorName : info.networkOperatorName;
            if (!bestName.isEmpty()) {
                ed.putString(keyName, bestName);
                changed = true;
            }
        }
        if (!sp.contains(keyDisp) && !info.subDisplayName.isEmpty()) {
            ed.putString(keyDisp, info.subDisplayName);
            changed = true;
        }
        if (changed) {
            ed.apply();
            LogStore.info("已备份 SIM 原始参数 sub=" + info.subId
                    + " op=" + sp.getString(keyOp, info.simOperator)
                    + " disp=" + sp.getString(keyDisp, info.subDisplayName));
        }
    }

    public static OriginSnapshot getBackup(Context ctx, int subId) {
        if (ctx == null || subId <= 0) return new OriginSnapshot("", "", "");
        SharedPreferences sp = prefs(ctx);
        return new OriginSnapshot(
                sp.getString("orig_op_" + subId, ""),
                sp.getString("orig_name_" + subId, ""),
                sp.getString("orig_disp_" + subId, "")
        );
    }

    public static boolean isDeepStealthEnabled(Context ctx) {
        return prefs(ctx).getBoolean("deep_stealth_mode", true);
    }

    public static void setDeepStealthEnabled(Context ctx, boolean enabled) {
        prefs(ctx).edit().putBoolean("deep_stealth_mode", enabled).apply();
    }

    public static void saveLastChoice(Context ctx, int subId, String iso, String carrier, String shortName, String mccMnc) {
        prefs(ctx).edit()
                .putString("last_iso_" + subId, iso == null ? "" : iso)
                .putString("last_carrier_" + subId, carrier == null ? "" : carrier)
                .putString("last_short_" + subId, shortName == null ? "" : shortName)
                .putString("last_mccmnc_" + subId, mccMnc == null ? "" : mccMnc)
                .apply();
    }

    public static String getLastIso(Context ctx, int subId) {
        return prefs(ctx).getString("last_iso_" + subId, "");
    }

    public static String getLastCarrier(Context ctx, int subId) {
        return prefs(ctx).getString("last_carrier_" + subId, "");
    }

    public static String getLastShort(Context ctx, int subId) {
        return prefs(ctx).getString("last_short_" + subId, "");
    }

    public static String getLastMccMnc(Context ctx, int subId) {
        return prefs(ctx).getString("last_mccmnc_" + subId, "");
    }

    /** UI 风格模式：AUTO（默认自动按系统名称适配）或具体风格枚举名 */
    public static String getUiStyleMode(Context ctx) {
        return prefs(ctx).getString("ui_style_mode", "AUTO");
    }

    public static void setUiStyleMode(Context ctx, String modeName) {
        prefs(ctx).edit().putString("ui_style_mode", modeName == null ? "AUTO" : modeName).apply();
    }
}
