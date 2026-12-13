package com.github.nrfr.pro.core;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.UserManager;
import com.github.nrfr.pro.model.SimAuditInfo;
import com.github.nrfr.pro.priv.PrivMode;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 持久化保存：
 * 1) 每张 SIM 卡首次掩埋前的真实原始信息（用于 100% 无损还原，并自动修复旧版被伪装态污染的备份）；
 * 2) 每张 SIM 卡当前已启用的掩埋目标配置（供重启 / Shizuku 重连自动静默恢复）；
 * 3) 用户偏好设置（深度模式、重启自动恢复开关、UI 风格模式）。
 */
public final class OriginBackupStore {
    private static final String PREF = "nrfr_pro_stealth_store";

    public static final class OriginSnapshot {
        public final String origSimOp;       // e.g. "46001"
        public final String origSimIso;      // e.g. "cn"
        public final String origSimName;     // e.g. "China Unicom"
        public final String origDisplayName; // e.g. "聯通"

        public OriginSnapshot(String origSimOp, String origSimName, String origDisplayName) {
            this(origSimOp, "", origSimName, origDisplayName);
        }

        public OriginSnapshot(String origSimOp, String origSimIso, String origSimName, String origDisplayName) {
            this.origSimOp = origSimOp == null ? "" : origSimOp.trim();
            this.origSimIso = origSimIso == null ? "" : origSimIso.trim().toLowerCase(Locale.ROOT);
            this.origSimName = origSimName == null ? "" : origSimName.trim();
            this.origDisplayName = origDisplayName == null ? "" : origDisplayName.trim();
        }
    }

    public static final class ActiveProfile {
        public final int subId;
        public final int slotIndex;
        public final String iso;        // uppercase e.g. "JP"
        public final String carrier;    // e.g. "NTT docomo"
        public final String shortName;  // e.g. "docomo"
        public final String mccMnc;     // e.g. "44010"
        public final boolean deepMode;

        public ActiveProfile(int subId, int slotIndex, String iso, String carrier, String shortName, String mccMnc, boolean deepMode) {
            this.subId = subId;
            this.slotIndex = slotIndex;
            this.iso = iso == null ? "" : iso.trim().toUpperCase(Locale.ROOT);
            this.carrier = carrier == null ? "" : carrier.trim();
            this.shortName = (shortName == null || shortName.trim().isEmpty()) ? this.carrier : shortName.trim();
            this.mccMnc = mccMnc == null ? "" : mccMnc.trim();
            this.deepMode = deepMode;
        }

        public boolean isValid() {
            return subId > 0 && iso.length() == 2;
        }

        public String shortLabel() {
            int slotNum = slotIndex >= 0 ? (slotIndex + 1) : 1;
            return "SIM" + slotNum + "(" + iso + ")";
        }

        public String fullLabel() {
            int slotNum = slotIndex >= 0 ? (slotIndex + 1) : 1;
            return "SIM" + slotNum + " " + iso + (carrier.isEmpty() ? "" : (" · " + carrier));
        }
    }

    private OriginBackupStore() {}

    public static boolean isStorageUnlocked(Context ctx) {
        if (ctx == null) return false;
        try {
            UserManager um = (UserManager) ctx.getSystemService(Context.USER_SERVICE);
            return um == null || um.isUserUnlocked();
        } catch (Throwable t) {
            return true;
        }
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    /**
     * 仅在该 subId 未处于伪装覆盖态时记录真实原始值；
     * 若旧版本曾在伪装态下误将伪装 MCC/MNC 当成原始值保存，则在检测到真实回退态（如重启后）时自动修正。
     */
    public static void backupIfAbsent(Context ctx, SimAuditInfo info) {
        if (ctx == null || info == null || info.subId <= 0 || !isStorageUnlocked(ctx)) return;
        if (info.hasOverride()) {
            // 当前已有 CarrierConfig 覆写，不写入原始快照以免污染
            return;
        }

        SharedPreferences sp = prefs(ctx);
        String keyOp = "orig_op_" + info.subId;
        String keyIso = "orig_iso_" + info.subId;
        String keyName = "orig_name_" + info.subId;
        String keyDisp = "orig_disp_" + info.subId;
        String lastMcc = sp.getString("last_mccmnc_" + info.subId, "");
        String lastIso = sp.getString("last_iso_" + info.subId, "");
        String lastCar = sp.getString("last_carrier_" + info.subId, "");

        String curOrigOp = sp.getString(keyOp, "");
        String curOrigIso = sp.getString(keyIso, "");
        String curOrigName = sp.getString(keyName, "");
        String curOrigDisp = sp.getString(keyDisp, "");

        String infoOp = info.simOperator != null ? info.simOperator.trim() : "";
        String infoIso = info.simCountryIso != null ? info.simCountryIso.trim().toLowerCase(Locale.ROOT) : "";
        String mccDerivedIso = SimOriginResolver.mccToIso(infoOp);

        // 防止旧版还原残留（simCountryIso 卡在伪装国码而 overrideIso 已空）污染原始备份
        boolean infoOpLooksSpoofed = !lastMcc.isEmpty() && infoOp.equals(lastMcc)
                && !info.networkOperator.isEmpty() && !infoOp.equals(info.networkOperator);
        boolean infoIsoLooksSpoofed = (!lastIso.isEmpty() && infoIso.equalsIgnoreCase(lastIso)
                && !mccDerivedIso.isEmpty() && !infoIso.equalsIgnoreCase(mccDerivedIso))
                || (!mccDerivedIso.isEmpty() && !infoIso.isEmpty() && !infoIso.equalsIgnoreCase(mccDerivedIso));

        boolean infoLooksAuthentic = !infoOpLooksSpoofed && !infoIsoLooksSpoofed
                && SimOriginResolver.isValidPlmn(infoOp)
                && SimOriginResolver.isValidIso(infoIso)
                && infoIso.equalsIgnoreCase(mccDerivedIso)
                && (lastMcc.isEmpty() || !infoOp.equals(lastMcc));
        boolean origMccMismatched = infoLooksAuthentic && !curOrigOp.isEmpty()
                && curOrigOp.length() >= 3 && infoOp.length() >= 3
                && !curOrigOp.substring(0, 3).equals(infoOp.substring(0, 3));

        boolean opPolluted = origMccMismatched
                || (!curOrigOp.isEmpty() && !lastMcc.isEmpty()
                && curOrigOp.equals(lastMcc)
                && !infoOp.isEmpty()
                && !infoOp.equals(lastMcc));
        boolean isoPolluted = origMccMismatched
                || (!curOrigIso.isEmpty() && !lastIso.isEmpty()
                && curOrigIso.equalsIgnoreCase(lastIso)
                && !infoIso.isEmpty()
                && !infoIso.equalsIgnoreCase(lastIso));
        boolean namePolluted = origMccMismatched
                || ("cn".equalsIgnoreCase(mccDerivedIso) && SimOriginResolver.looksLikeForeignCarrierForCn(curOrigName))
                || (!curOrigName.isEmpty() && !lastCar.isEmpty()
                && curOrigName.equalsIgnoreCase(lastCar)
                && !info.simOperatorName.isEmpty()
                && !info.simOperatorName.equalsIgnoreCase(lastCar));
        boolean dispPolluted = origMccMismatched
                || ("cn".equalsIgnoreCase(mccDerivedIso) && SimOriginResolver.looksLikeForeignCarrierForCn(curOrigDisp))
                || (!curOrigDisp.isEmpty() && !lastCar.isEmpty()
                && curOrigDisp.equalsIgnoreCase(lastCar)
                && !info.subDisplayName.isEmpty()
                && !info.subDisplayName.equalsIgnoreCase(lastCar));

        SharedPreferences.Editor ed = sp.edit();
        boolean changed = false;

        if ((!sp.contains(keyOp) || opPolluted) && SimOriginResolver.isValidPlmn(infoOp) && !infoOpLooksSpoofed) {
            if (lastMcc.isEmpty() || !infoOp.equals(lastMcc)) {
                ed.putString(keyOp, infoOp);
                changed = true;
            }
        }
        String candidateIso = !infoIsoLooksSpoofed && SimOriginResolver.isValidIso(infoIso)
                ? infoIso
                : (SimOriginResolver.isValidIso(mccDerivedIso) && !infoOpLooksSpoofed ? mccDerivedIso : "");
        if ((!sp.contains(keyIso) || isoPolluted) && SimOriginResolver.isValidIso(candidateIso)) {
            if (lastIso.isEmpty() || !candidateIso.equalsIgnoreCase(lastIso) || candidateIso.equalsIgnoreCase(mccDerivedIso)) {
                ed.putString(keyIso, candidateIso.toLowerCase(Locale.ROOT));
                changed = true;
            }
        }
        if (!sp.contains(keyName) || namePolluted) {
            String bestName = !info.simOperatorName.isEmpty() ? info.simOperatorName : info.networkOperatorName;
            if (!bestName.isEmpty()
                    && !("cn".equalsIgnoreCase(candidateIso) && SimOriginResolver.looksLikeForeignCarrierForCn(bestName))
                    && (lastCar.isEmpty() || !bestName.equalsIgnoreCase(lastCar))) {
                ed.putString(keyName, bestName);
                changed = true;
            } else if (namePolluted) {
                ed.remove(keyName);
                changed = true;
            }
        }
        if ((!sp.contains(keyDisp) || dispPolluted) && !info.subDisplayName.isEmpty()) {
            if (!("cn".equalsIgnoreCase(candidateIso) && SimOriginResolver.looksLikeForeignCarrierForCn(info.subDisplayName))
                    && (lastCar.isEmpty() || !info.subDisplayName.equalsIgnoreCase(lastCar))) {
                ed.putString(keyDisp, info.subDisplayName);
                changed = true;
            } else if (dispPolluted) {
                ed.remove(keyDisp);
                changed = true;
            }
        } else if (dispPolluted) {
            ed.remove(keyDisp);
            changed = true;
        }
        if (changed) {
            ed.apply();
            LogStore.info((opPolluted || isoPolluted || namePolluted || dispPolluted ? "已自动修正 SIM 原始参数 sub=" : "已备份 SIM 原始参数 sub=")
                    + info.subId
                    + " op=" + infoOp
                    + " iso=" + candidateIso
                    + " name=" + info.simOperatorName
                    + " disp=" + info.subDisplayName);
        }
    }

    /**
     * 在一次完整的「还原」执行成功且实值核验通过后调用：
     * 无条件用已验证的真实物理卡参数覆盖旧快照，彻底清除旧版本遗留的 44010/JP/NTT docomo 等脏备份。
     */
    public static void saveVerifiedOrigin(
            Context ctx, int subId, String op, String iso, String name, String displayName
    ) {
        if (ctx == null || subId <= 0 || !isStorageUnlocked(ctx)) return;
        String cleanOp = op == null ? "" : op.trim();
        String cleanIso = iso == null ? "" : iso.trim().toLowerCase(Locale.ROOT);
        String cleanName = name == null ? "" : name.trim();
        String cleanDisp = displayName == null ? "" : displayName.trim();
        if (!SimOriginResolver.isValidPlmn(cleanOp) && !SimOriginResolver.isValidIso(cleanIso)) return;

        SharedPreferences sp = prefs(ctx);
        SharedPreferences.Editor ed = sp.edit();
        if (SimOriginResolver.isValidPlmn(cleanOp)) {
            ed.putString("orig_op_" + subId, cleanOp);
        }
        if (SimOriginResolver.isValidIso(cleanIso)) {
            ed.putString("orig_iso_" + subId, cleanIso);
        }
        if (!cleanName.isEmpty() && !("cn".equals(cleanIso) && SimOriginResolver.looksLikeForeignCarrierForCn(cleanName))) {
            ed.putString("orig_name_" + subId, cleanName);
        } else {
            ed.remove("orig_name_" + subId);
        }
        if (!cleanDisp.isEmpty() && !("cn".equals(cleanIso) && SimOriginResolver.looksLikeForeignCarrierForCn(cleanDisp))) {
            ed.putString("orig_disp_" + subId, cleanDisp);
        } else {
            ed.remove("orig_disp_" + subId);
        }
        ed.apply();
        LogStore.info("已锁定真实 SIM 原始快照 sub=" + subId + " op=" + cleanOp + " iso=" + cleanIso
                + " name=" + cleanName + " disp=" + cleanDisp);
    }

    public static OriginSnapshot getBackup(Context ctx, int subId) {
        if (ctx == null || subId <= 0 || !isStorageUnlocked(ctx)) return new OriginSnapshot("", "", "", "");
        SharedPreferences sp = prefs(ctx);
        return new OriginSnapshot(
                sp.getString("orig_op_" + subId, ""),
                sp.getString("orig_iso_" + subId, ""),
                sp.getString("orig_name_" + subId, ""),
                sp.getString("orig_disp_" + subId, "")
        );
    }

    public static boolean isDeepStealthEnabled(Context ctx) {
        if (!isStorageUnlocked(ctx)) return true;
        return prefs(ctx).getBoolean("deep_stealth_mode", true);
    }

    public static void setDeepStealthEnabled(Context ctx, boolean enabled) {
        if (!isStorageUnlocked(ctx)) return;
        prefs(ctx).edit().putBoolean("deep_stealth_mode", enabled).apply();
    }

    /** 重启 / Shizuku 就绪自动恢复总开关（默认开启） */
    public static boolean isAutoRestoreEnabled(Context ctx) {
        if (!isStorageUnlocked(ctx)) return true;
        return prefs(ctx).getBoolean("auto_restore_enabled", true);
    }

    public static void setAutoRestoreEnabled(Context ctx, boolean enabled) {
        if (!isStorageUnlocked(ctx)) return;
        prefs(ctx).edit().putBoolean("auto_restore_enabled", enabled).apply();
    }

    public static void saveLastChoice(Context ctx, int subId, String iso, String carrier, String shortName, String mccMnc) {
        if (!isStorageUnlocked(ctx) || subId <= 0) return;
        prefs(ctx).edit()
                .putString("last_iso_" + subId, iso == null ? "" : iso)
                .putString("last_carrier_" + subId, carrier == null ? "" : carrier)
                .putString("last_short_" + subId, shortName == null ? "" : shortName)
                .putString("last_mccmnc_" + subId, mccMnc == null ? "" : mccMnc)
                .apply();
    }

    /** 保存某张 SIM 卡的已激活掩埋档案（供重启后自动恢复） */
    public static void saveActiveProfile(
            Context ctx, int subId, int slotIndex,
            String iso, String carrier, String shortName, String mccMnc, boolean deepMode
    ) {
        if (!isStorageUnlocked(ctx) || subId <= 0) return;
        SharedPreferences sp = prefs(ctx);
        Set<String> ids = readSubIdSet(sp);
        ids.add(String.valueOf(subId));
        String upperIso = iso == null ? "" : iso.trim().toUpperCase(Locale.ROOT);
        sp.edit()
                .putBoolean("active_enabled_" + subId, true)
                .putInt("active_slot_" + subId, slotIndex)
                .putString("active_iso_" + subId, upperIso)
                .putString("active_carrier_" + subId, carrier == null ? "" : carrier.trim())
                .putString("active_short_" + subId, shortName == null ? "" : shortName.trim())
                .putString("active_mccmnc_" + subId, mccMnc == null ? "" : mccMnc.trim())
                .putBoolean("active_deep_" + subId, deepMode)
                .putString("active_sub_ids", joinSet(ids))
                .apply();
    }

    /** 清除某张 SIM 卡的自动恢复档案（用户主动点击还原时调用，同步落盘杜绝后台竞态） */
    public static void clearActiveProfile(Context ctx, int subId) {
        if (!isStorageUnlocked(ctx) || subId <= 0) return;
        SharedPreferences sp = prefs(ctx);
        Set<String> ids = readSubIdSet(sp);
        ids.remove(String.valueOf(subId));
        sp.edit()
                .putBoolean("active_enabled_" + subId, false)
                .putString("active_sub_ids", joinSet(ids))
                .commit();
        if (ids.isEmpty()) {
            AutoRestoreManager.cancelScheduledJobs(ctx);
            AutoRestoreManager.dismissNotification(ctx);
        }
    }

    /** 查询指定 subId 当前是否处于自动恢复守护中；兼容从 v2.2.0 升级（自动迁移最近应用过的选择） */
    public static ActiveProfile getActiveProfile(Context ctx, int subId) {
        if (!isStorageUnlocked(ctx) || subId <= 0) return null;
        SharedPreferences sp = prefs(ctx);
        if (sp.getBoolean("active_enabled_" + subId, false)) {
            ActiveProfile p = new ActiveProfile(
                    subId,
                    sp.getInt("active_slot_" + subId, 0),
                    sp.getString("active_iso_" + subId, ""),
                    sp.getString("active_carrier_" + subId, ""),
                    sp.getString("active_short_" + subId, ""),
                    sp.getString("active_mccmnc_" + subId, ""),
                    sp.getBoolean("active_deep_" + subId, isDeepStealthEnabled(ctx))
            );
            return p.isValid() ? p : null;
        }
        return null;
    }

    /**
     * 兼容从 v2.2.0 升级的用户：若 v2.2.0 存过 last_iso_<subId> 但还没有 active_enabled_<subId> 记录，
     * 则一次性平滑迁移为已守护档案（前提是未主动清空过）。
     */
    public static void migrateLegacyChoicesIfNeeded(Context ctx, List<SimAuditInfo> sims) {
        if (!isStorageUnlocked(ctx) || sims == null || sims.isEmpty()) return;
        SharedPreferences sp = prefs(ctx);
        if (sp.getBoolean("v23_migrated_profiles", false)) return;
        boolean deep = isDeepStealthEnabled(ctx);
        for (SimAuditInfo s : sims) {
            if (s == null || s.subId <= 0) continue;
            if (sp.contains("active_enabled_" + s.subId)) continue;
            String lastIso = sp.getString("last_iso_" + s.subId, "");
            if (lastIso != null && lastIso.trim().length() == 2) {
                saveActiveProfile(
                        ctx,
                        s.subId,
                        s.slotIndex,
                        lastIso,
                        sp.getString("last_carrier_" + s.subId, ""),
                        sp.getString("last_short_" + s.subId, ""),
                        sp.getString("last_mccmnc_" + s.subId, ""),
                        deep
                );
                LogStore.info("已自动迁移旧版掩埋配置至重启守护: SIM" + s.getSlotNumber() + " -> " + lastIso);
            }
        }
        sp.edit().putBoolean("v23_migrated_profiles", true).apply();
    }

    public static List<ActiveProfile> getAllActiveProfiles(Context ctx) {
        List<ActiveProfile> list = new ArrayList<>();
        if (!isStorageUnlocked(ctx)) return list;
        SharedPreferences sp = prefs(ctx);
        Set<String> ids = readSubIdSet(sp);
        for (String idStr : ids) {
            try {
                int subId = Integer.parseInt(idStr);
                ActiveProfile p = getActiveProfile(ctx, subId);
                if (p != null) {
                    list.add(p);
                }
            } catch (NumberFormatException ignored) {}
        }
        return list;
    }

    public static boolean hasAnyActiveProfile(Context ctx) {
        return !getAllActiveProfiles(ctx).isEmpty();
    }

    public static long getLastAutoRestoreTime(Context ctx) {
        if (!isStorageUnlocked(ctx)) return 0L;
        return prefs(ctx).getLong("last_auto_restore_ms", 0L);
    }

    public static String getLastAutoRestoreSummary(Context ctx) {
        if (!isStorageUnlocked(ctx)) return "";
        return prefs(ctx).getString("last_auto_restore_summary", "");
    }

    public static void recordAutoRestoreResult(Context ctx, String summary) {
        if (!isStorageUnlocked(ctx)) return;
        prefs(ctx).edit()
                .putLong("last_auto_restore_ms", System.currentTimeMillis())
                .putString("last_auto_restore_summary", summary == null ? "" : summary)
                .apply();
    }

    public static String getLastIso(Context ctx, int subId) {
        if (!isStorageUnlocked(ctx)) return "";
        return prefs(ctx).getString("last_iso_" + subId, "");
    }

    public static String getLastCarrier(Context ctx, int subId) {
        if (!isStorageUnlocked(ctx)) return "";
        return prefs(ctx).getString("last_carrier_" + subId, "");
    }

    public static String getLastShort(Context ctx, int subId) {
        if (!isStorageUnlocked(ctx)) return "";
        return prefs(ctx).getString("last_short_" + subId, "");
    }

    public static String getLastMccMnc(Context ctx, int subId) {
        if (!isStorageUnlocked(ctx)) return "";
        return prefs(ctx).getString("last_mccmnc_" + subId, "");
    }

    /** UI 风格模式：AUTO（默认自动按系统名称适配）或具体风格枚举名 */
    public static String getUiStyleMode(Context ctx) {
        if (!isStorageUnlocked(ctx)) return "AUTO";
        return prefs(ctx).getString("ui_style_mode", "AUTO");
    }

    public static void setUiStyleMode(Context ctx, String modeName) {
        if (!isStorageUnlocked(ctx)) return;
        prefs(ctx).edit().putString("ui_style_mode", modeName == null ? "AUTO" : modeName).apply();
    }

    /** 提权工作模式：AUTO / ROOT / SHIZUKU */
    public static PrivMode getPrivMode(Context ctx) {
        if (!isStorageUnlocked(ctx)) return PrivMode.AUTO;
        return PrivMode.parse(prefs(ctx).getString("priv_mode", PrivMode.AUTO.name()));
    }

    public static void setPrivMode(Context ctx, PrivMode mode) {
        if (!isStorageUnlocked(ctx)) return;
        prefs(ctx).edit().putString("priv_mode", (mode == null ? PrivMode.AUTO : mode).name()).apply();
    }

    /** 记录设备是否曾成功通过 Root 授权（用于 AUTO 模式下决定是否静默探测 Root，避免无故弹 su 框） */
    public static boolean wasRootEverGranted(Context ctx) {
        if (!isStorageUnlocked(ctx)) return false;
        return prefs(ctx).getBoolean("root_ever_granted", false);
    }

    public static void setRootEverGranted(Context ctx, boolean granted) {
        if (!isStorageUnlocked(ctx)) return;
        prefs(ctx).edit().putBoolean("root_ever_granted", granted).apply();
    }

    /** 启动时自动检查更新开关（默认开启） */
    public static boolean isAutoCheckUpdateEnabled(Context ctx) {
        if (!isStorageUnlocked(ctx)) return true;
        return prefs(ctx).getBoolean("auto_check_update_enabled", true);
    }

    public static void setAutoCheckUpdateEnabled(Context ctx, boolean enabled) {
        if (!isStorageUnlocked(ctx)) return;
        prefs(ctx).edit().putBoolean("auto_check_update_enabled", enabled).apply();
    }

    public static long getLastUpdateCheckTime(Context ctx) {
        if (!isStorageUnlocked(ctx)) return 0L;
        return prefs(ctx).getLong("last_update_check_ms", 0L);
    }

    public static void setLastUpdateCheckTime(Context ctx, long timeMs) {
        if (!isStorageUnlocked(ctx)) return;
        prefs(ctx).edit().putLong("last_update_check_ms", timeMs).apply();
    }

    public static String getIgnoredUpdateVersion(Context ctx) {
        if (!isStorageUnlocked(ctx)) return "";
        return prefs(ctx).getString("ignored_update_version", "");
    }

    public static void setIgnoredUpdateVersion(Context ctx, String version) {
        if (!isStorageUnlocked(ctx)) return;
        prefs(ctx).edit().putString("ignored_update_version", version == null ? "" : version.trim()).apply();
    }

    /** 记录上次已向用户自动弹出过“更新后首次更新日志弹窗”的 versionCode */
    public static int getLastSeenChangelogVersionCode(Context ctx) {
        if (!isStorageUnlocked(ctx)) return 0;
        return prefs(ctx).getInt("last_seen_changelog_ver_code", 0);
    }

    public static void setLastSeenChangelogVersionCode(Context ctx, int versionCode) {
        if (!isStorageUnlocked(ctx)) return;
        prefs(ctx).edit().putInt("last_seen_changelog_ver_code", versionCode).apply();
    }

    private static Set<String> readSubIdSet(SharedPreferences sp) {
        Set<String> out = new LinkedHashSet<>();
        String raw = sp.getString("active_sub_ids", "");
        if (raw != null && !raw.isEmpty()) {
            for (String part : raw.split(",")) {
                String t = part.trim();
                if (!t.isEmpty()) out.add(t);
            }
        }
        return out;
    }

    private static String joinSet(Set<String> set) {
        StringBuilder sb = new StringBuilder();
        for (String s : set) {
            if (sb.length() > 0) sb.append(',');
            sb.append(s);
        }
        return sb.toString();
    }
}
