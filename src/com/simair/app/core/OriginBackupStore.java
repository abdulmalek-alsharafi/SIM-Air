package com.simair.app.core;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.UserManager;
import com.simair.app.i18n.L;
import com.simair.app.model.SimAuditInfo;
import com.simair.app.priv.PrivMode;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Persistent storage for:
 * 1) each SIM's real original values from before its first stealth apply
 *    (for a lossless restore; polluted legacy backups are auto-repaired);
 * 2) each SIM's currently enabled stealth target profile (for silent
 *    auto-restore after reboot / Shizuku reconnect);
 * 3) user preferences (deep mode, auto-restore switch, UI style mode).
 *
 * Preference keys and stored values are a compatibility format: they are
 * never localized. Only log/display strings go through L.t(...).
 */
public final class OriginBackupStore {
    private static final String PREF = "simair_stealth_store";

    public static final class OriginSnapshot {
        public final String origSimOp;          // e.g. "46001"
        public final String origSimIso;         // e.g. "cn"
        public final String origSimName;        // original carrier name as reported by the system
        public final String origDisplayName;    // original slot display name (may be user-customized)
        public final String origSubCarrier;     // SubscriptionInfo.getCarrierName()
        public final String origNetName;        // TelephonyManager.getNetworkOperatorName()
        public final String origCarrierIdName;  // TelephonyManager.getSimCarrierIdName()

        public OriginSnapshot(String origSimOp, String origSimName, String origDisplayName) {
            this(origSimOp, "", origSimName, origDisplayName, "", "", "");
        }

        public OriginSnapshot(String origSimOp, String origSimIso, String origSimName, String origDisplayName) {
            this(origSimOp, origSimIso, origSimName, origDisplayName, "", "", "");
        }

        public OriginSnapshot(
                String origSimOp,
                String origSimIso,
                String origSimName,
                String origDisplayName,
                String origSubCarrier,
                String origNetName,
                String origCarrierIdName
        ) {
            this.origSimOp = origSimOp == null ? "" : origSimOp.trim();
            this.origSimIso = origSimIso == null ? "" : origSimIso.trim().toLowerCase(Locale.ROOT);
            this.origSimName = origSimName == null ? "" : origSimName.trim();
            this.origDisplayName = origDisplayName == null ? "" : origDisplayName.trim();
            this.origSubCarrier = origSubCarrier == null ? "" : origSubCarrier.trim();
            this.origNetName = origNetName == null ? "" : origNetName.trim();
            this.origCarrierIdName = origCarrierIdName == null ? "" : origCarrierIdName.trim();
        }

        /** Most accurate original carrier/slot name recorded on entry (prefers non-big-four / MVNO / custom names). */
        public String getBestOriginalName() {
            String[] priority = {origDisplayName, origSubCarrier, origSimName, origNetName, origCarrierIdName};
            for (String s : priority) {
                if (!s.isEmpty() && !SimOriginResolver.isGenericEnglishCarrierName(s)) {
                    return s;
                }
            }
            for (String s : priority) {
                if (!s.isEmpty()) return s;
            }
            return "";
        }

        public boolean isChinaBroadnet() {
            return SimAuditInfo.isBroadnetMccMnc(origSimOp)
                    || SimAuditInfo.isBroadnetName(origSimName)
                    || SimAuditInfo.isBroadnetName(origDisplayName)
                    || SimAuditInfo.isBroadnetName(origSubCarrier)
                    || SimAuditInfo.isBroadnetName(origNetName)
                    || SimAuditInfo.isBroadnetName(origCarrierIdName);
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
            return L.f("SIM%1$d (%2$s)", "الشريحة %1$d (%2$s)", slotNum, iso);
        }

        public String fullLabel() {
            int slotNum = slotIndex >= 0 ? (slotIndex + 1) : 1;
            String base = L.f("SIM%1$d %2$s", "الشريحة %1$d %2$s", slotNum, iso);
            return carrier.isEmpty() ? base : (base + " · " + carrier);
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
     * Records the real original values only while this subId is not under a
     * stealth override. If an old version saved spoofed MCC/MNC as the
     * original, it is auto-corrected once the real state is seen again
     * (e.g. after a reboot).
     */
    public static void backupIfAbsent(Context ctx, SimAuditInfo info) {
        if (ctx == null || info == null || info.subId <= 0 || !isStorageUnlocked(ctx)) return;
        if (info.hasOverride()) {
            // A CarrierConfig override is active: do not write the origin snapshot (pollution)
            return;
        }

        SharedPreferences sp = prefs(ctx);
        String keyOp = "orig_op_" + info.subId;
        String keyIso = "orig_iso_" + info.subId;
        String keyName = "orig_name_" + info.subId;
        String keyDisp = "orig_disp_" + info.subId;
        String keySubCar = "orig_sub_carrier_" + info.subId;
        String keyNetName = "orig_net_name_" + info.subId;
        String keyCidName = "orig_cid_name_" + info.subId;
        String lastMcc = sp.getString("last_mccmnc_" + info.subId, "");
        String lastIso = sp.getString("last_iso_" + info.subId, "");
        String lastCar = sp.getString("last_carrier_" + info.subId, "");

        String curOrigOp = sp.getString(keyOp, "");
        String curOrigIso = sp.getString(keyIso, "");
        String curOrigName = sp.getString(keyName, "");
        String curOrigDisp = sp.getString(keyDisp, "");
        String curOrigSubCar = sp.getString(keySubCar, "");
        String curOrigNetName = sp.getString(keyNetName, "");
        String curOrigCidName = sp.getString(keyCidName, "");

        String infoOp = info.simOperator != null ? info.simOperator.trim() : "";
        String infoIso = info.simCountryIso != null ? info.simCountryIso.trim().toLowerCase(Locale.ROOT) : "";
        String mccDerivedIso = SimOriginResolver.mccToIso(infoOp);

        // Guard against legacy restore residue (simCountryIso stuck on the spoofed
        // country code while overrideIso is already empty) polluting the backup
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
        boolean subCarPolluted = origMccMismatched
                || ("cn".equalsIgnoreCase(mccDerivedIso) && SimOriginResolver.looksLikeForeignCarrierForCn(curOrigSubCar))
                || (!curOrigSubCar.isEmpty() && !lastCar.isEmpty() && curOrigSubCar.equalsIgnoreCase(lastCar));
        boolean netNamePolluted = origMccMismatched
                || ("cn".equalsIgnoreCase(mccDerivedIso) && SimOriginResolver.looksLikeForeignCarrierForCn(curOrigNetName))
                || (!curOrigNetName.isEmpty() && !lastCar.isEmpty() && curOrigNetName.equalsIgnoreCase(lastCar));
        boolean cidNamePolluted = origMccMismatched
                || ("cn".equalsIgnoreCase(mccDerivedIso) && SimOriginResolver.looksLikeForeignCarrierForCn(curOrigCidName))
                || (!curOrigCidName.isEmpty() && !lastCar.isEmpty() && curOrigCidName.equalsIgnoreCase(lastCar));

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

        // Record the real original names seen on entry (non-big-four / MVNO /
        // custom slot names kept in full). If only a generic English name
        // (e.g. China Unicom) was recorded before permission was granted,
        // upgrade it once a more accurate native name is readable.
        boolean shouldUpgradeGenericName = !curOrigName.isEmpty()
                && SimOriginResolver.isGenericEnglishCarrierName(curOrigName)
                && !info.simOperatorName.isEmpty()
                && !SimOriginResolver.isGenericEnglishCarrierName(info.simOperatorName);
        if (!sp.contains(keyName) || curOrigName.isEmpty() || namePolluted || shouldUpgradeGenericName) {
            String bestName = !info.simOperatorName.isEmpty()
                    ? info.simOperatorName
                    : (!info.subCarrierName.isEmpty() ? info.subCarrierName : info.networkOperatorName);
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

        boolean shouldUpgradeGenericDisp = !curOrigDisp.isEmpty()
                && SimOriginResolver.isGenericEnglishCarrierName(curOrigDisp)
                && !info.subDisplayName.isEmpty()
                && !SimOriginResolver.isGenericEnglishCarrierName(info.subDisplayName);
        if ((!sp.contains(keyDisp) || curOrigDisp.isEmpty() || dispPolluted || shouldUpgradeGenericDisp)
                && !info.subDisplayName.isEmpty()) {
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

        if ((!sp.contains(keySubCar) || curOrigSubCar.isEmpty() || subCarPolluted) && !info.subCarrierName.isEmpty()) {
            if (!("cn".equalsIgnoreCase(candidateIso) && SimOriginResolver.looksLikeForeignCarrierForCn(info.subCarrierName))
                    && (lastCar.isEmpty() || !info.subCarrierName.equalsIgnoreCase(lastCar))) {
                ed.putString(keySubCar, info.subCarrierName);
                changed = true;
            } else if (subCarPolluted) {
                ed.remove(keySubCar);
                changed = true;
            }
        } else if (subCarPolluted) {
            ed.remove(keySubCar);
            changed = true;
        }

        if ((!sp.contains(keyNetName) || curOrigNetName.isEmpty() || netNamePolluted) && !info.networkOperatorName.isEmpty()) {
            if (!("cn".equalsIgnoreCase(candidateIso) && SimOriginResolver.looksLikeForeignCarrierForCn(info.networkOperatorName))
                    && (lastCar.isEmpty() || !info.networkOperatorName.equalsIgnoreCase(lastCar))) {
                ed.putString(keyNetName, info.networkOperatorName);
                changed = true;
            } else if (netNamePolluted) {
                ed.remove(keyNetName);
                changed = true;
            }
        } else if (netNamePolluted) {
            ed.remove(keyNetName);
            changed = true;
        }

        if ((!sp.contains(keyCidName) || curOrigCidName.isEmpty() || cidNamePolluted) && !info.simCarrierIdName.isEmpty()) {
            if (!("cn".equalsIgnoreCase(candidateIso) && SimOriginResolver.looksLikeForeignCarrierForCn(info.simCarrierIdName))
                    && (lastCar.isEmpty() || !info.simCarrierIdName.equalsIgnoreCase(lastCar))) {
                ed.putString(keyCidName, info.simCarrierIdName);
                changed = true;
            } else if (cidNamePolluted) {
                ed.remove(keyCidName);
                changed = true;
            }
        } else if (cidNamePolluted) {
            ed.remove(keyCidName);
            changed = true;
        }

        if (changed) {
            ed.apply();
            LogStore.info(((opPolluted || isoPolluted || namePolluted || dispPolluted)
                    ? L.t("Auto-corrected original SIM values, sub=", "تم تصحيح قيم الشريحة الأصلية تلقائيًا، sub=")
                    : L.t("Backed up original SIM values, sub=", "تم حفظ نسخة من قيم الشريحة الأصلية، sub="))
                    + info.subId
                    + " op=" + infoOp
                    + " iso=" + candidateIso
                    + " name=" + info.simOperatorName
                    + " disp=" + info.subDisplayName
                    + " net=" + info.networkOperatorName
                    + " subCar=" + info.subCarrierName);
        }
    }

    /**
     * Called after a full restore succeeded and its values were verified:
     * locks in the real physical MCC/MNC and country code. Name fields are
     * protected: a clean original name recorded on entry (non-big-four /
     * MVNO / custom) is never overwritten by the generic name the system
     * falls back to after restore (e.g. China Unicom).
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
        String existingOp = sp.getString("orig_op_" + subId, "");
        String existingName = sp.getString("orig_name_" + subId, "");
        String existingDisp = sp.getString("orig_disp_" + subId, "");
        String lastCar = sp.getString("last_carrier_" + subId, "");

        boolean mccChanged = !existingOp.isEmpty() && cleanOp.length() >= 3 && existingOp.length() >= 3
                && !existingOp.substring(0, 3).equals(cleanOp.substring(0, 3));
        boolean existingNamePolluted = mccChanged
                || (!existingName.isEmpty() && "cn".equals(cleanIso) && SimOriginResolver.looksLikeForeignCarrierForCn(existingName))
                || (!existingName.isEmpty() && !lastCar.isEmpty() && existingName.equalsIgnoreCase(lastCar));
        boolean existingDispPolluted = mccChanged
                || (!existingDisp.isEmpty() && "cn".equals(cleanIso) && SimOriginResolver.looksLikeForeignCarrierForCn(existingDisp))
                || (!existingDisp.isEmpty() && !lastCar.isEmpty() && existingDisp.equalsIgnoreCase(lastCar));

        SharedPreferences.Editor ed = sp.edit();
        if (SimOriginResolver.isValidPlmn(cleanOp)) {
            ed.putString("orig_op_" + subId, cleanOp);
        }
        if (SimOriginResolver.isValidIso(cleanIso)) {
            ed.putString("orig_iso_" + subId, cleanIso);
        }
        // Write only when the backup is empty or polluted, so a recorded real
        // non-big-four original name is never overwritten by "China Unicom"
        if (existingName.isEmpty() || existingNamePolluted) {
            if (!cleanName.isEmpty() && !("cn".equals(cleanIso) && SimOriginResolver.looksLikeForeignCarrierForCn(cleanName))) {
                ed.putString("orig_name_" + subId, cleanName);
            } else if (existingNamePolluted) {
                ed.remove("orig_name_" + subId);
            }
        }
        if (existingDisp.isEmpty() || existingDispPolluted) {
            if (!cleanDisp.isEmpty() && !("cn".equals(cleanIso) && SimOriginResolver.looksLikeForeignCarrierForCn(cleanDisp))) {
                ed.putString("orig_disp_" + subId, cleanDisp);
            } else if (existingDispPolluted) {
                ed.remove("orig_disp_" + subId);
            }
        }
        ed.apply();
        LogStore.info(L.t("Locked in real original SIM snapshot, sub=", "تم تثبيت لقطة قيم الشريحة الأصلية الحقيقية، sub=") + subId + " op=" + cleanOp + " iso=" + cleanIso
                + " name=" + (existingName.isEmpty() || existingNamePolluted ? cleanName : existingName)
                + " disp=" + (existingDisp.isEmpty() || existingDispPolluted ? cleanDisp : existingDisp));
    }

    public static OriginSnapshot getBackup(Context ctx, int subId) {
        if (ctx == null || subId <= 0 || !isStorageUnlocked(ctx)) {
            return new OriginSnapshot("", "", "", "", "", "", "");
        }
        SharedPreferences sp = prefs(ctx);
        return new OriginSnapshot(
                sp.getString("orig_op_" + subId, ""),
                sp.getString("orig_iso_" + subId, ""),
                sp.getString("orig_name_" + subId, ""),
                sp.getString("orig_disp_" + subId, ""),
                sp.getString("orig_sub_carrier_" + subId, ""),
                sp.getString("orig_net_name_" + subId, ""),
                sp.getString("orig_cid_name_" + subId, "")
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

    /** Master switch for auto-restore on reboot / Shizuku ready (default on). */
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

    /** Clears the slot's last stealth draft/custom choice (after a successful restore). */
    public static void clearLastChoice(Context ctx, int subId) {
        if (!isStorageUnlocked(ctx) || subId <= 0) return;
        prefs(ctx).edit()
                .remove("last_iso_" + subId)
                .remove("last_carrier_" + subId)
                .remove("last_short_" + subId)
                .remove("last_mccmnc_" + subId)
                .apply();
    }

    /** Saves a SIM's active stealth profile (for auto-restore after reboot). */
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

    /** Clears a SIM's auto-restore profile (user-initiated restore; committed synchronously). */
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

    /** Whether this subId is under auto-restore guard; v2.2.0 upgrades migrate in migrateLegacyChoicesIfNeeded. */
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
     * v2.2.0 upgrade compatibility: if last_iso_<subId> was saved but no
     * active_enabled_<subId> record exists yet, migrate it once into a
     * guarded profile (unless it was explicitly cleared).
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
                LogStore.info(L.f("Migrated legacy stealth profile to reboot guard: SIM%1$d -> %2$s",
                            "تم ترحيل ملف التخفّي القديم إلى حماية إعادة التشغيل: الشريحة %1$d -> %2$s",
                            s.getSlotNumber(), lastIso));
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

    /**
     * Persists the auto-restore summary exactly as supplied (already localized
     * by the caller). It is display-only and never compared, but it stays in
     * the language active when it was recorded until the next auto-restore.
     */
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

    /** UI style mode: AUTO (adapt to the system name) or a style enum name. Stored value is never localized. */
    public static String getUiStyleMode(Context ctx) {
        if (!isStorageUnlocked(ctx)) return "AUTO";
        return prefs(ctx).getString("ui_style_mode", "AUTO");
    }

    public static void setUiStyleMode(Context ctx, String modeName) {
        if (!isStorageUnlocked(ctx)) return;
        prefs(ctx).edit().putString("ui_style_mode", modeName == null ? "AUTO" : modeName).apply();
    }

    /** Privilege mode: AUTO / ROOT / SHIZUKU. Stored enum name is never localized. */
    public static PrivMode getPrivMode(Context ctx) {
        if (!isStorageUnlocked(ctx)) return PrivMode.AUTO;
        return PrivMode.parse(prefs(ctx).getString("priv_mode", PrivMode.AUTO.name()));
    }

    public static void setPrivMode(Context ctx, PrivMode mode) {
        if (!isStorageUnlocked(ctx)) return;
        prefs(ctx).edit().putString("priv_mode", (mode == null ? PrivMode.AUTO : mode).name()).apply();
    }

    /** Whether Root was ever granted (AUTO mode uses it to probe Root silently, no stray su prompt). */
    public static boolean wasRootEverGranted(Context ctx) {
        if (!isStorageUnlocked(ctx)) return false;
        return prefs(ctx).getBoolean("root_ever_granted", false);
    }

    public static void setRootEverGranted(Context ctx, boolean granted) {
        if (!isStorageUnlocked(ctx)) return;
        prefs(ctx).edit().putBoolean("root_ever_granted", granted).apply();
    }

    /** Auto-check for updates on launch (default on). */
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

    /** versionCode of the last post-update "What's New" changelog popup shown. */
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
