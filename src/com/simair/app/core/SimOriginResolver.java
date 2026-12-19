package com.simair.app.core;

import android.os.IBinder;
import android.os.PersistableBundle;
import android.telephony.SubscriptionInfo;
import com.simair.app.i18n.L;
import com.simair.app.model.SimAuditInfo;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Pollution-proof resolver of original SIM values and builder of the
 * two-step restore configs (plain dependencies only, shared by the host
 * process and the RootMain UID 0 process).
 *
 * Works around two AOSP 10-17 (incl. HyperOS / ColorOS / OriginOS) restore
 * traps: 1) UiccProfile.handleSimCountryIsoOverride() skips entirely when
 * sim_country_iso_override_string is empty, so merely clearing
 * CarrierConfig(null) leaves simCountryIso stuck on the spoofed country;
 * 2) UiccProfile.handleCarrierNameOverride() does not write simOperatorName
 * back for SIMs carrying EF_SPN after a clear.
 */
public final class SimOriginResolver {

    public static final class ResetTarget {
        public final String restoreOp;          // e.g. "46001"
        public final String restoreIso;         // lowercase 2-letter e.g. "cn"
        public final String restoreName;        // original carrier name to write back
        public final String restorePnnName;     // e.g. original network / PNN display name
        public final String restoreDisplayName; // exact original SIM display name (avoids AOSP reverting to "China Unicom")
        public final String iccid;              // optional physical ICCID (for Root orphan XML cleanup)
        public final String sourceHint;         // diagnostic hint of where origin came from

        public ResetTarget(
                String restoreOp,
                String restoreIso,
                String restoreName,
                String restoreDisplayName,
                String iccid,
                String sourceHint
        ) {
            this(restoreOp, restoreIso, restoreName, restoreName, restoreDisplayName, iccid, sourceHint);
        }

        public ResetTarget(
                String restoreOp,
                String restoreIso,
                String restoreName,
                String restorePnnName,
                String restoreDisplayName,
                String iccid,
                String sourceHint
        ) {
            this.restoreOp = safe(restoreOp);
            this.restoreIso = safe(restoreIso).toLowerCase(Locale.ROOT);
            this.restoreName = safe(restoreName);
            this.restorePnnName = safe(restorePnnName).isEmpty() ? this.restoreName : safe(restorePnnName);
            this.restoreDisplayName = safe(restoreDisplayName);
            this.iccid = safe(iccid);
            this.sourceHint = safe(sourceHint);
        }
    }

    private static final Map<String, String> MCC_TO_ISO = new HashMap<>();
    static {
        // Asia-Pacific / popular
        MCC_TO_ISO.put("460", "cn");
        MCC_TO_ISO.put("461", "cn");
        MCC_TO_ISO.put("454", "hk");
        MCC_TO_ISO.put("455", "mo");
        MCC_TO_ISO.put("466", "tw");
        MCC_TO_ISO.put("440", "jp");
        MCC_TO_ISO.put("441", "jp");
        MCC_TO_ISO.put("450", "kr");
        MCC_TO_ISO.put("525", "sg");
        MCC_TO_ISO.put("502", "my");
        MCC_TO_ISO.put("520", "th");
        MCC_TO_ISO.put("452", "vn");
        MCC_TO_ISO.put("510", "id");
        MCC_TO_ISO.put("515", "ph");
        MCC_TO_ISO.put("404", "in");
        MCC_TO_ISO.put("405", "in");
        MCC_TO_ISO.put("406", "in");
        MCC_TO_ISO.put("424", "ae");
        MCC_TO_ISO.put("420", "sa");
        MCC_TO_ISO.put("286", "tr");
        // North America / Oceania / Latin America / Africa
        MCC_TO_ISO.put("310", "us");
        MCC_TO_ISO.put("311", "us");
        MCC_TO_ISO.put("312", "us");
        MCC_TO_ISO.put("313", "us");
        MCC_TO_ISO.put("314", "us");
        MCC_TO_ISO.put("315", "us");
        MCC_TO_ISO.put("316", "us");
        MCC_TO_ISO.put("302", "ca");
        MCC_TO_ISO.put("505", "au");
        MCC_TO_ISO.put("530", "nz");
        MCC_TO_ISO.put("724", "br");
        MCC_TO_ISO.put("334", "mx");
        MCC_TO_ISO.put("722", "ar");
        MCC_TO_ISO.put("655", "za");
        // Europe
        MCC_TO_ISO.put("234", "gb");
        MCC_TO_ISO.put("235", "gb");
        MCC_TO_ISO.put("262", "de");
        MCC_TO_ISO.put("208", "fr");
        MCC_TO_ISO.put("204", "nl");
        MCC_TO_ISO.put("222", "it");
        MCC_TO_ISO.put("214", "es");
        MCC_TO_ISO.put("228", "ch");
        MCC_TO_ISO.put("240", "se");
        MCC_TO_ISO.put("260", "pl");
        MCC_TO_ISO.put("268", "pt");
        MCC_TO_ISO.put("272", "ie");
        MCC_TO_ISO.put("250", "ru");
        MCC_TO_ISO.put("232", "at");
        MCC_TO_ISO.put("206", "be");
        MCC_TO_ISO.put("238", "dk");
        MCC_TO_ISO.put("244", "fi");
        MCC_TO_ISO.put("242", "no");
        MCC_TO_ISO.put("230", "cz");
        MCC_TO_ISO.put("216", "hu");
        MCC_TO_ISO.put("202", "gr");
    }

    private SimOriginResolver() {}

    /**
     * Converts an MCC (3 digits) or MCC+MNC (5-6 digits) to a lowercase
     * 2-letter ISO country code. Prefers AOSP MccTable.countryCodeForMcc
     * via reflection, falls back to the built-in table.
     */
    public static String mccToIso(String mccOrPlmn) {
        String s = safe(mccOrPlmn);
        if (s.length() < 3) return "";
        String mcc = s.substring(0, 3);
        if (!mcc.matches("\\d{3}")) return "";

        try {
            Class<?> mccTable = Class.forName("com.android.internal.telephony.MccTable");
            try {
                Method mStr = mccTable.getMethod("countryCodeForMcc", String.class);
                Object r = mStr.invoke(null, mcc);
                if (r instanceof String && ((String) r).trim().length() == 2) {
                    return ((String) r).trim().toLowerCase(Locale.ROOT);
                }
            } catch (NoSuchMethodException ignored) {
                Method mInt = mccTable.getMethod("countryCodeForMcc", int.class);
                Object r = mInt.invoke(null, Integer.parseInt(mcc));
                if (r instanceof String && ((String) r).trim().length() == 2) {
                    return ((String) r).trim().toLowerCase(Locale.ROOT);
                }
            }
        } catch (Throwable ignored) {}

        String mapped = MCC_TO_ISO.get(mcc);
        return mapped != null ? mapped : "";
    }

    /** Standard MNC length for an MCC (3 for North America/Mexico etc., else 2). */
    public static int mncLengthForMcc(String mcc) {
        String s = safe(mcc);
        if (s.length() < 3) return 2;
        String m = s.substring(0, 3);
        if (!m.matches("\\d{3}")) return 2;
        try {
            Class<?> mccTable = Class.forName("com.android.internal.telephony.MccTable");
            Method fn = mccTable.getMethod("smallestDigitsMccForMnc", int.class);
            Object r = fn.invoke(null, Integer.parseInt(m));
            if (r instanceof Integer) {
                int v = (Integer) r;
                if (v == 2 || v == 3) return v;
            }
        } catch (Throwable ignored) {}
        if (m.equals("302") || m.equals("310") || m.equals("311") || m.equals("312")
                || m.equals("313") || m.equals("314") || m.equals("315") || m.equals("316")
                || m.equals("334") || m.equals("338") || m.equals("342") || m.equals("344")
                || m.equals("346") || m.equals("348") || m.equals("350") || m.equals("352")
                || m.equals("354") || m.equals("356") || m.equals("358") || m.equals("360")
                || m.equals("365") || m.equals("366") || m.equals("376") || m.equals("708")
                || m.equals("732")) {
            return 3;
        }
        return 2;
    }

    /** Fallback carrier name for common PLMNs (only when no backup/original name is readable).
     * The CN names below are the carriers' real original SPN values: they are
     * written back to the system as the restored original value and compared
     * against recorded names, so they must stay byte-identical (kept as
     * unicode escapes) and must NOT be localized. */
    public static String fallbackCarrierNameForPlmn(String plmn) {
        String p = safe(plmn);
        if (p.equals("46000") || p.equals("46002") || p.equals("46004") || p.equals("46007") || p.equals("46008")) {
            return "\u4e2d\u56fd\u79fb\u52a8"; // China Mobile (original SPN value)
        }
        if (p.equals("46001") || p.equals("46006") || p.equals("46009")) {
            return "\u4e2d\u56fd\u8054\u901a"; // China Unicom (original SPN value)
        }
        if (p.equals("46003") || p.equals("46005") || p.equals("46011")) {
            return "\u4e2d\u56fd\u7535\u4fe1"; // China Telecom (original SPN value)
        }
        if (p.equals("46015")) {
            return "\u4e2d\u56fd\u5e7f\u7535"; // China Broadnet (original SPN value)
        }
        if (p.equals("46020")) {
            return "\u4e2d\u56fd\u94c1\u901a"; // China Tietong (original SPN value)
        }
        if (p.equals("310260") || p.equals("310240")) return "T-Mobile";
        if (p.equals("310410")) return "AT&T";
        if (p.equals("311480")) return "Verizon";
        if (p.equals("44010")) return "NTT docomo";
        if (p.equals("44020")) return "SoftBank";
        if (p.equals("44051")) return "au";
        if (p.equals("44011")) return "Rakuten";
        if (p.equals("45400")) return "csl.";
        if (p.equals("45406")) return "SmarTone";
        if (p.equals("45412")) return "CMHK";
        if (p.equals("46692")) return "Chunghwa Telecom";
        if (p.equals("46697")) return "Taiwan Mobile";
        if (p.equals("46601")) return "FarEasTone";
        if (p.equals("52501")) return "Singtel";
        if (p.equals("45005")) return "SKTelecom";
        if (p.equals("23430")) return "EE";
        if (p.equals("23415")) return "Vodafone UK";
        return "";
    }

    /** Whether a carrier/slot name clearly conflicts with a physical CN SIM (blocks legacy spoof residue). */
    public static boolean looksLikeForeignCarrierForCn(String name) {
        String low = safe(name).toLowerCase(Locale.ROOT);
        if (low.isEmpty()) return false;
        return low.contains("docomo") || low.contains("ntt") || low.contains("softbank")
                || low.contains("kddi") || low.contains("rakuten") || low.equals("au")
                || low.contains("t-mobile") || low.contains("at&t") || low.contains("verizon")
                || low.contains("vodafone") || low.contains("singtel") || low.contains("starhub")
                || low.contains("sktelecom") || low.contains("chunghwa") || low.contains("fareastone");
    }

    /**
     * Whether this is an AOSP / CarrierId generic English big-four fallback
     * name (e.g. China Unicom). For MVNO or custom slot names, the real
     * original name recorded on entry outranks such generic names.
     */
    public static boolean isGenericEnglishCarrierName(String name) {
        String low = safe(name).toLowerCase(Locale.ROOT);
        if (low.isEmpty()) return false;
        return low.equals("china unicom") || low.equals("chn-unicom") || low.equals("cucc")
                || low.equals("china mobile") || low.equals("cmcc")
                || low.equals("china telecom") || low.equals("ctcc")
                || low.equals("china broadnet") || low.equals("cbn");
    }

    /**
     * Reads the physical SIM's original MCC+MNC from SubscriptionInfo
     * (written at SIM_STATE_LOADED; never polluted by
     * CarrierConfig.overrideConfig or setCarrierTestOverride).
     */
    public static String extractMccMncFromSubInfo(SubscriptionInfo subInfo) {
        if (subInfo == null) return "";
        try {
            String mcc = null;
            String mnc = null;
            try {
                Method gmcc = SubscriptionInfo.class.getMethod("getMccString");
                Method gmnc = SubscriptionInfo.class.getMethod("getMncString");
                Object rmcc = gmcc.invoke(subInfo);
                Object rmnc = gmnc.invoke(subInfo);
                if (rmcc instanceof String) mcc = ((String) rmcc).trim();
                if (rmnc instanceof String) mnc = ((String) rmnc).trim();
            } catch (Throwable ignored) {}
            if (mcc != null && mnc != null && mcc.matches("\\d{3}") && mnc.matches("\\d{2,3}")) {
                return mcc + mnc;
            }
            // Android 8-9 (API 26-28) fallback: int getMcc()/getMnc(), zero-padded per MCC rules
            int iMcc = subInfo.getMcc();
            int iMnc = subInfo.getMnc();
            if (iMcc >= 100 && iMcc <= 999 && iMnc >= 0 && iMnc <= 999) {
                String mccStr = String.format(Locale.US, "%03d", iMcc);
                int mncLen = mncLengthForMcc(mccStr);
                String mncStr = mncLen == 3
                        ? String.format(Locale.US, "%03d", iMnc)
                        : String.format(Locale.US, "%02d", iMnc);
                return mccStr + mncStr;
            }
        } catch (Throwable ignored) {}
        return "";
    }

    public static String extractIccIdFromSubInfo(SubscriptionInfo subInfo) {
        if (subInfo == null) return "";
        try {
            String icc = subInfo.getIccId();
            return icc == null ? "" : icc.trim();
        } catch (Throwable ignored) {
            return "";
        }
    }

    /**
     * Normalizes an ICCID (trims space and trailing F/f padding), covering
     * both the 19-digit and 20-digit-with-F readings.
     */
    public static String normalizeIccid(String iccid) {
        String s = safe(iccid);
        if (s.isEmpty()) return "";
        int end = s.length();
        while (end > 0) {
            char c = s.charAt(end - 1);
            if (c == 'F' || c == 'f') {
                end--;
            } else {
                break;
            }
        }
        return s.substring(0, end);
    }

    /**
     * Reads the physical SIM's real ICCID via IPhoneSubInfo (on Android
     * 11-15 / ColorOS 15, SubscriptionInfo.getIccId() returns empty, which
     * used to skip the persisted-XML cleanup).
     */
    public static String queryRealIccid(int subId, IBinder rawIsubInfoBinder, String[] callingPackages) {
        if (subId <= 0 || rawIsubInfoBinder == null) return "";
        try {
            Class<?> stub = Class.forName("com.android.internal.telephony.IPhoneSubInfo$Stub");
            Object subInfoSvc = stub.getMethod("asInterface", IBinder.class).invoke(null, rawIsubInfoBinder);
            if (subInfoSvc == null) return "";

            String[] pkgs = (callingPackages != null && callingPackages.length > 0)
                    ? callingPackages
                    : new String[]{"com.android.shell", "root", "android", null};

            for (String pkg : pkgs) {
                try {
                    Method m = subInfoSvc.getClass().getMethod(
                            "getIccSerialNumberForSubscriber", int.class, String.class, String.class);
                    Object r = m.invoke(subInfoSvc, subId, pkg, null);
                    if (r instanceof String && ((String) r).trim().length() >= 10) {
                        return ((String) r).trim();
                    }
                } catch (Throwable ignored) {}
                try {
                    Method m = subInfoSvc.getClass().getMethod(
                            "getIccSerialNumberForSubscriber", int.class, String.class);
                    Object r = m.invoke(subInfoSvc, subId, pkg);
                    if (r instanceof String && ((String) r).trim().length() >= 10) {
                        return ((String) r).trim();
                    }
                } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}
        return "";
    }

    /**
     * Tries to read the physical SIM's real IMSI via IPhoneSubInfo (stealth
     * always passes imsi=null, so IccRecords.getIMSI() always returns the
     * real hardware IMSI, from which the original MCC/MNC and country code
     * can be derived exactly even without a backup).
     */
    public static String queryRealImsi(int subId, IBinder rawIsubInfoBinder, String[] callingPackages) {
        if (subId <= 0 || rawIsubInfoBinder == null) return "";
        try {
            Class<?> stub = Class.forName("com.android.internal.telephony.IPhoneSubInfo$Stub");
            Object subInfoSvc = stub.getMethod("asInterface", IBinder.class).invoke(null, rawIsubInfoBinder);
            if (subInfoSvc == null) return "";

            String[] pkgs = (callingPackages != null && callingPackages.length > 0)
                    ? callingPackages
                    : new String[]{"com.android.shell", "root", "android", null};

            for (String pkg : pkgs) {
                try {
                    Method m = subInfoSvc.getClass().getMethod(
                            "getSubscriberIdForSubscriber", int.class, String.class, String.class);
                    Object r = m.invoke(subInfoSvc, subId, pkg, null);
                    if (r instanceof String && ((String) r).trim().length() >= 5) {
                        return ((String) r).trim();
                    }
                } catch (Throwable ignored) {}
                try {
                    Method m = subInfoSvc.getClass().getMethod(
                            "getSubscriberIdForSubscriber", int.class, String.class);
                    Object r = m.invoke(subInfoSvc, subId, pkg);
                    if (r instanceof String && ((String) r).trim().length() >= 5) {
                        return ((String) r).trim();
                    }
                } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}
        return "";
    }

    /**
     * Resolves clean, unpolluted restore-target values from the real
     * physical IMSI, SubscriptionInfo MCC/MNC, the local origin snapshot
     * and current network info.
     *
     * Authority order: 1) the real physical IMSI (stealth always passes
     * imsi=null, so IccRecords.getIMSI() is always the hardware IMSI and
     * can never be polluted by spoofing or a dirty legacy backup);
     * 2) only when a ROM blocks IMSI reads, fall back to SubscriptionInfo /
     * clean local backup / cell info, strictly filtering dirty backups.
     */
    public static ResetTarget resolveForReset(
            String backupOp,
            String backupIso,
            String backupName,
            String backupDisplayName,
            String lastIso,
            String lastCarrier,
            String lastMccMnc,
            SubscriptionInfo subInfo,
            String realImsi,
            SimAuditInfo before
    ) {
        return resolveForReset(
                backupOp, backupIso, backupName, backupDisplayName,
                "", "", "",
                lastIso, lastCarrier, lastMccMnc,
                subInfo, realImsi, before
        );
    }

    public static ResetTarget resolveForReset(
            String backupOp,
            String backupIso,
            String backupName,
            String backupDisplayName,
            String backupSubCarrier,
            String backupNetName,
            String backupCidName,
            String lastIso,
            String lastCarrier,
            String lastMccMnc,
            SubscriptionInfo subInfo,
            String realImsi,
            SimAuditInfo before
    ) {
        String bOp = safe(backupOp);
        String bIso = safe(backupIso).toLowerCase(Locale.ROOT);
        String bName = safe(backupName);
        String bDisp = safe(backupDisplayName);
        String bSubCar = safe(backupSubCarrier);
        String bNetName = safe(backupNetName);
        String bCidName = safe(backupCidName);
        String lIso = safe(lastIso).toLowerCase(Locale.ROOT);
        String lCar = safe(lastCarrier);
        String lMcc = safe(lastMccMnc);

        String subMccMnc = extractMccMncFromSubInfo(subInfo);
        String iccid = extractIccIdFromSubInfo(subInfo);
        String imsi = safe(realImsi);
        String beforeSimOp = before != null ? safe(before.simOperator) : "";
        String beforeSimIso = before != null ? safe(before.simCountryIso).toLowerCase(Locale.ROOT) : "";
        String beforeNetOp = before != null ? safe(before.networkOperator) : "";
        String beforeNetIso = before != null ? safe(before.networkCountryIso).toLowerCase(Locale.ROOT) : "";
        String beforeNetName = before != null ? safe(before.networkOperatorName) : "";
        String beforeOverrideCar = before != null ? safe(before.overrideCarrier) : "";

        boolean hasRealImsi = imsi.length() >= 5 && imsi.substring(0, 5).matches("\\d{5}");

        // 1. Resolve the real original MCC/MNC (physical IMSI is the top authority;
        //    a legacy backup polluted with 44010/JP must never pull the SIM to Japan)
        String restoreOp = "";
        String opSrc = "";

        if (hasRealImsi) {
            String imsiMcc = imsi.substring(0, 3);
            if (isValidPlmn(subMccMnc) && imsi.startsWith(subMccMnc)) {
                restoreOp = subMccMnc;
                opSrc = "IMSI+SubInfo";
            } else if (isValidPlmn(bOp) && imsi.startsWith(bOp)) {
                restoreOp = bOp;
                opSrc = "IMSI+Backup";
            } else if (isValidPlmn(beforeNetOp) && imsi.startsWith(beforeNetOp)) {
                restoreOp = beforeNetOp;
                opSrc = "IMSI+Net";
            } else if (isValidPlmn(beforeSimOp) && imsi.startsWith(beforeSimOp)) {
                restoreOp = beforeSimOp;
                opSrc = "IMSI+CurSim";
            } else {
                int mncLen = mncLengthForMcc(imsiMcc);
                if (mncLen == 3 && imsi.length() >= 6 && imsi.substring(0, 6).matches("\\d{6}")) {
                    restoreOp = imsi.substring(0, 6);
                } else {
                    restoreOp = imsi.substring(0, 5);
                }
                opSrc = "IMSI";
            }
        } else {
            // Fallback path (no IMSI): subMccMnc.equals(bOp) no longer waves through a doubly-polluted 44010
            if (isValidPlmn(subMccMnc) && (lMcc.isEmpty() || !subMccMnc.equals(lMcc))) {
                restoreOp = subMccMnc;
                opSrc = "SubscriptionInfo";
            } else if (isValidPlmn(beforeSimOp)
                    && (lMcc.isEmpty() || !beforeSimOp.equals(lMcc))
                    && beforeSimOp.equals(beforeNetOp)) {
                restoreOp = beforeSimOp;
                opSrc = "CurrentSim+Net";
            } else if (isValidPlmn(bOp) && (lMcc.isEmpty() || !bOp.equals(lMcc))) {
                restoreOp = bOp;
                opSrc = "Backup";
            } else if (isValidPlmn(beforeSimOp) && (lMcc.isEmpty() || !beforeSimOp.equals(lMcc))) {
                restoreOp = beforeSimOp;
                opSrc = "CurrentSim";
            } else if (isValidPlmn(beforeNetOp)) {
                restoreOp = beforeNetOp;
                opSrc = "NetworkFallback";
            } else if (isValidPlmn(subMccMnc)) {
                restoreOp = subMccMnc;
                opSrc = "SubInfoFallback";
            } else if (isValidPlmn(bOp)) {
                restoreOp = bOp;
                opSrc = "BackupFallback";
            }
        }

        // 2. Resolve the real original lowercase 2-letter country code (e.g. "cn" / "us")
        String mccDerivedIso = mccToIso(restoreOp);
        if (mccDerivedIso.isEmpty() && hasRealImsi) {
            mccDerivedIso = mccToIso(imsi.substring(0, 3));
        }

        String restoreIso = "";
        String isoSrc = "";
        boolean backupIsoClean = isValidIso(bIso)
                && (mccDerivedIso.isEmpty() || bIso.equals(mccDerivedIso))
                && (lIso.isEmpty() || !bIso.equals(lIso) || bIso.equals(mccDerivedIso));

        if (isValidIso(mccDerivedIso)) {
            restoreIso = mccDerivedIso;
            String mccTag = restoreOp.length() >= 3 ? restoreOp.substring(0, 3) : imsi.substring(0, 3);
            isoSrc = (hasRealImsi ? "IMSI-MCC(" : "MCC(") + mccTag + ")";
        } else if (backupIsoClean) {
            restoreIso = bIso;
            isoSrc = "Backup";
        } else if (isValidIso(beforeNetIso) && (!lIso.isEmpty() && lIso.equals(beforeSimIso))) {
            restoreIso = beforeNetIso;
            isoSrc = "NetworkFallback";
        } else if (isValidIso(beforeNetIso)) {
            restoreIso = beforeNetIso;
            isoSrc = "NetworkIso";
        } else if (isValidIso(bIso)) {
            restoreIso = bIso;
            isoSrc = "BackupRaw";
        }

        // Is the legacy backup consistent with the physical SIM? (If it was polluted
        // with 44010/JP, its name/disp must be discarded too.)
        boolean backupOpConsistent = bOp.isEmpty() || restoreOp.isEmpty()
                || (bOp.length() >= 3 && restoreOp.length() >= 3
                && bOp.substring(0, 3).equals(restoreOp.substring(0, 3)));
        boolean backupIsoConsistent = bIso.isEmpty() || restoreIso.isEmpty()
                || bIso.equalsIgnoreCase(restoreIso);
        boolean backupTrusted = backupOpConsistent && backupIsoConsistent;
        boolean sameMccAsNet = restoreOp.length() >= 3 && beforeNetOp.length() >= 3
                && restoreOp.substring(0, 3).equals(beforeNetOp.substring(0, 3));
        // 3. Resolve the real original SIM carrier name (strictly prefer the recorded
        //    non-big-four / MVNO / custom original; never degrade to China Unicom lightly)
        String plmnFallbackName = fallbackCarrierNameForPlmn(restoreOp);
        String cleanBName = isCleanOrigName(bName, backupTrusted, restoreIso, lCar, plmnFallbackName, hasRealImsi, bOp, imsi) ? bName : "";
        String cleanBDisp = isCleanOrigName(bDisp, backupTrusted, restoreIso, lCar, plmnFallbackName, hasRealImsi, bOp, imsi) ? bDisp : "";
        String cleanBSubCar = isCleanOrigName(bSubCar, backupTrusted, restoreIso, lCar, plmnFallbackName, hasRealImsi, bOp, imsi) ? bSubCar : "";
        String cleanBNet = isCleanOrigName(bNetName, backupTrusted, restoreIso, lCar, plmnFallbackName, hasRealImsi, bOp, imsi) ? bNetName : "";
        String cleanBCid = isCleanOrigName(bCidName, backupTrusted, restoreIso, lCar, plmnFallbackName, hasRealImsi, bOp, imsi) ? bCidName : "";

        // Prefer the most specific real original name (if one field is the generic
        // "China Unicom" but slot/network/Subscription recorded a real name, use that)
        String restoreName = pickBestRecordedName(cleanBName, cleanBSubCar, cleanBNet, cleanBDisp, cleanBCid);
        if (restoreName.isEmpty()) {
            if (sameMccAsNet && !beforeNetName.isEmpty()
                    && !("cn".equals(restoreIso) && looksLikeForeignCarrierForCn(beforeNetName))
                    && (lCar.isEmpty() || !beforeNetName.equalsIgnoreCase(lCar))
                    && (beforeOverrideCar.isEmpty() || !beforeNetName.equalsIgnoreCase(beforeOverrideCar))) {
                restoreName = beforeNetName;
            } else {
                restoreName = plmnFallbackName;
            }
        }

        // PNN original network display name: recorded network name first, else restoreName
        String restorePnnName = !cleanBNet.isEmpty() ? cleanBNet : restoreName;

        // 4. Resolve the real slot display name: recorded original slot/carrier name first;
        //    if every original name is missing, fall back to restoreName instead of an
        //    empty string, which would make the system revert to "China Unicom"
        String restoreDisplayName = pickBestRecordedName(cleanBDisp, cleanBSubCar, cleanBName, cleanBNet, cleanBCid);
        if (restoreDisplayName.isEmpty()) {
            restoreDisplayName = restoreName;
        }

        String hint = "op=" + (restoreOp.isEmpty() ? "—" : restoreOp + "[" + opSrc + "]")
                + " iso=" + (restoreIso.isEmpty() ? "—" : restoreIso + "[" + isoSrc + "]")
                + (backupTrusted ? "" : L.t(" (blocked a dirty legacy backup)", " (تم حظر نسخة احتياطية قديمة ملوثة)"));
        return new ResetTarget(restoreOp, restoreIso, restoreName, restorePnnName, restoreDisplayName, iccid, hint);
    }

    private static boolean isCleanOrigName(
            String candidate,
            boolean backupTrusted,
            String restoreIso,
            String lastCar,
            String plmnFallbackName,
            boolean hasRealImsi,
            String bOp,
            String imsi
    ) {
        if (!backupTrusted || candidate == null || candidate.isEmpty()) return false;
        if ("cn".equals(restoreIso) && looksLikeForeignCarrierForCn(candidate)) return false;
        if (!lastCar.isEmpty() && candidate.equalsIgnoreCase(lastCar)) {
            // Allow only when the name is this physical SIM's known/confirmed carrier; else spoof residue
            boolean matchesPlmn = !plmnFallbackName.isEmpty() && candidate.equalsIgnoreCase(plmnFallbackName);
            boolean matchesImsi = hasRealImsi && isValidPlmn(bOp) && imsi.startsWith(bOp);
            return matchesPlmn || matchesImsi;
        }
        return true;
    }

    private static String pickBestRecordedName(String... candidates) {
        if (candidates == null) return "";
        // First pass: prefer non-generic-English names (native names, MVNO names, custom slot names)
        for (String c : candidates) {
            if (c != null && !c.isEmpty() && !isGenericEnglishCarrierName(c)) {
                return c;
            }
        }
        // Second pass: if every recorded field is empty or generic-English only, take the first non-empty
        for (String c : candidates) {
            if (c != null && !c.isEmpty()) {
                return c;
            }
        }
        return "";
    }

    /**
     * Builds the step-3A "short original-value write-back pulse" Bundle
     * (always sent with persistent=false, never persisted): drives
     * UiccProfile.handleSimCountryIsoOverride() and
     * handleCarrierNameOverride() in com.android.phone to write
     * gsm.sim.operator.iso-country / gsm.sim.operator.alpha and
     * SubscriptionManagerService.countryIso back to the real originals.
     */
    public static PersistableBundle buildRestorePulseConfig(String restoreIso, String restoreName) {
        PersistableBundle pb = new PersistableBundle();
        if (isValidIso(restoreIso)) {
            pb.putString("sim_country_iso_override_string", restoreIso.toLowerCase(Locale.ROOT));
        }
        if (restoreName != null && !restoreName.trim().isEmpty()) {
            pb.putBoolean("carrier_name_override_bool", true);
            pb.putString("carrier_name_string", restoreName.trim());
        }
        return pb;
    }

    /**
     * Two-stage runtime neutralization, stage 1 (write-back driver bundle):
     * when the system blocks persistent=true and mPersistentOverrideConfigs
     * lingers in memory, first force-clear every spoof key via the
     * higher-priority mOverrideConfigs (persistent=false) while driving
     * UiccProfile to write gsm.sim.operator.iso-country and
     * gsm.sim.operator.alpha back to the real original values.
     */
    public static PersistableBundle buildNeutralizeWritebackConfig(String restoreIso, String restoreName) {
        PersistableBundle pb = buildCleanNeutralizeConfig();
        if (isValidIso(restoreIso)) {
            pb.putString("sim_country_iso_override_string", restoreIso.toLowerCase(Locale.ROOT));
        }
        String name = safe(restoreName);
        if (!name.isEmpty()) {
            pb.putBoolean("carrier_name_override_bool", true);
            pb.putString("carrier_name_string", name);
        }
        return pb;
    }

    /**
     * Two-stage runtime neutralization, stage 2 (clean-defaults bundle):
     * after stage 1 wrote the system properties back, override the lingering
     * mPersistentOverrideConfigs with AOSP default empty values
     * (sim_country_iso_override_string="", carrier_name_override_bool=false)
     * so CarrierConfigManager.getConfigForSubId() and UiccProfile both
     * return to a clean, un-overridden state.
     */
    public static PersistableBundle buildCleanNeutralizeConfig() {
        PersistableBundle pb = new PersistableBundle();
        pb.putString("sim_country_iso_override_string", "");
        pb.putBoolean("carrier_name_override_bool", false);
        pb.putString("carrier_name_string", "");
        pb.putBoolean("carrier_name_plmn_override_bool", false);
        pb.putBoolean("enable_carrier_display_name_resolver_bool", false);
        pb.putInt("spn_display_condition_override_int", -1);
        pb.putBoolean("wfc_spn_override_bool", false);
        pb.putBoolean("wfc_carrier_name_override_by_pnn_bool", false);
        pb.putBoolean("cdma_home_registered_plmn_name_override_bool", false);
        pb.putString("cdma_home_registered_plmn_name_string", "");
        pb.putBoolean("force_home_network_bool", false);
        pb.putBoolean("show_roaming_indicator_bool", true);
        pb.putStringArray("pnn_override_string_array", new String[0]);
        pb.putStringArray("opl_override_opl_string_array", new String[0]);
        pb.putStringArray("spdi_override_string_array", new String[0]);
        pb.putStringArray("ehplmn_override_string_array", new String[0]);
        pb.putStringArray("non_roaming_operator_string_array", new String[0]);
        pb.putStringArray("gsm_nonroaming_networks_string_array", new String[0]);
        return pb;
    }

    /**
     * Legacy entry point: neutralization bundle carrying the original ISO
     * (fallback when a clean empty value rebounds on some OEM builds).
     */
    public static PersistableBundle buildNeutralizePersistentConfig(String restoreIso, String restoreName) {
        PersistableBundle pb = buildCleanNeutralizeConfig();
        pb.putString("sim_country_iso_override_string", isValidIso(restoreIso) ? restoreIso.toLowerCase(Locale.ROOT) : "");
        pb.putString("carrier_name_string", safe(restoreName));
        return pb;
    }

    /**
     * Whether CarrierConfig still holds spoof keys (ISO, carrier name,
     * PLMN/PNN overrides, anti-roaming keys).
     */
    public static boolean hasSpoofedCarrierConfig(PersistableBundle cfg, String restoreIso, String restoreName) {
        if (cfg == null) return false;
        String ovIso = safe(cfg.getString("sim_country_iso_override_string"));
        if (!ovIso.isEmpty() && (restoreIso == null || restoreIso.isEmpty() || !ovIso.equalsIgnoreCase(restoreIso))) {
            return true;
        }
        if (cfg.getBoolean("carrier_name_override_bool", false)) {
            String ovCar = safe(cfg.getString("carrier_name_string"));
            if (!ovCar.isEmpty() && (restoreName == null || restoreName.isEmpty() || !ovCar.equalsIgnoreCase(restoreName))) {
                return true;
            }
        }
        if (cfg.getBoolean("carrier_name_plmn_override_bool", false)) {
            return true;
        }
        String[] pnn = cfg.getStringArray("pnn_override_string_array");
        if (pnn != null && pnn.length > 0) {
            return true;
        }
        return false;
    }

    /**
     * Whether the read-back SIM carrier name is still stuck on the spoofed
     * name (e.g. a domestic SIM still showing NTT docomo).
     */
    public static boolean isStuckSpoofedSimName(
            String currentSimName,
            String restoreIso,
            String restoreName,
            String beforeOverrideCar,
            String lastCarrier
    ) {
        String cur = safe(currentSimName);
        if (cur.isEmpty()) return false;
        if (!safe(restoreName).isEmpty() && cur.equalsIgnoreCase(safe(restoreName))) {
            return false;
        }
        if ("cn".equalsIgnoreCase(safe(restoreIso)) && looksLikeForeignCarrierForCn(cur)) {
            return true;
        }
        if (!safe(beforeOverrideCar).isEmpty() && cur.equalsIgnoreCase(safe(beforeOverrideCar))) {
            return true;
        }
        if (!safe(lastCarrier).isEmpty() && cur.equalsIgnoreCase(safe(lastCarrier))) {
            return true;
        }
        return false;
    }

    public static boolean isValidPlmn(String plmn) {
        return plmn != null && plmn.matches("\\d{5,6}");
    }

    public static boolean isValidIso(String iso) {
        if (iso == null || iso.length() != 2) return false;
        return Character.isLetter(iso.charAt(0)) && Character.isLetter(iso.charAt(1));
    }

    private static String safe(String s) {
        return s == null ? "" : s.trim();
    }
}
