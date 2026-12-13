package com.github.nrfr.pro.core;

import android.os.IBinder;
import android.os.PersistableBundle;
import android.telephony.SubscriptionInfo;
import com.github.nrfr.pro.model.SimAuditInfo;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * 原始 SIM 参数防污染解析器与双步还原配置生成器（纯基础依赖，可在宿主进程与 RootMain UID 0 进程共用）。
 *
 * 解决 AOSP 10–17（含 HyperOS / ColorOS / OriginOS）两大底层还原痛点：
 * 1) UiccProfile.handleSimCountryIsoOverride() 在 sim_country_iso_override_string 为空时直接跳过，
 *    导致仅清空 CarrierConfig(null) 后 simCountryIso 永远卡在伪装国家码；
 * 2) UiccProfile.handleCarrierNameOverride() 在清空后遇到带 EF_SPN 的 SIM 卡也不会回写 simOperatorName。
 */
public final class SimOriginResolver {

    public static final class ResetTarget {
        public final String restoreOp;          // e.g. "46001"
        public final String restoreIso;         // lowercase 2-letter e.g. "cn"
        public final String restoreName;        // e.g. "中国联通" / "China Unicom"
        public final String restoreDisplayName; // empty string => let SubscriptionManagerService auto-reset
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
            this.restoreOp = safe(restoreOp);
            this.restoreIso = safe(restoreIso).toLowerCase(Locale.ROOT);
            this.restoreName = safe(restoreName);
            this.restoreDisplayName = safe(restoreDisplayName);
            this.iccid = safe(iccid);
            this.sourceHint = safe(sourceHint);
        }
    }

    private static final Map<String, String> MCC_TO_ISO = new HashMap<>();
    static {
        // 亚太 / 热门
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
        // 北美 / 大洋洲 / 拉美 / 非洲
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
        // 欧洲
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
     * 将 MCC（3 位）或 MCC+MNC（5~6 位）转换为 2 位小写 ISO 国家码。
     * 优先反射 AOSP 原生 MccTable.countryCodeForMcc，失败时回退内置全球表。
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

    /** 根据常见国内 PLMN 提供保底运营商名称（仅当备份缺失且无法读取原名称时兜底） */
    public static String fallbackCarrierNameForPlmn(String plmn) {
        String p = safe(plmn);
        if (p.equals("46000") || p.equals("46002") || p.equals("46004") || p.equals("46007") || p.equals("46008")) {
            return "中国移动";
        }
        if (p.equals("46001") || p.equals("46006") || p.equals("46009")) {
            return "中国联通";
        }
        if (p.equals("46003") || p.equals("46005") || p.equals("46011")) {
            return "中国电信";
        }
        if (p.equals("46015")) {
            return "中国广电";
        }
        if (p.equals("46020")) {
            return "中国铁通";
        }
        return "";
    }

    /**
     * 读取物理 SIM 卡在 SubscriptionInfo 中登记的原始 MCC+MNC（该值在 SIM_STATE_LOADED 时写入，
     * 不会被 CarrierConfig.overrideConfig 或 setCarrierTestOverride 污染）。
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
     * 通过 IPhoneSubInfo 尝试读取物理 SIM 的真实 IMSI（因为掩埋时始终传入 imsi=null，
     * IccRecords.getIMSI() 永远返回真实物理卡 IMSI，可用于无备份时精准反推原 MCC/MNC 与原国家码）。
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
     * 综合本地原始快照、物理 SubscriptionInfo MCC/MNC、物理 IMSI、当前网络信息，
     * 解析出保证干净、未受伪装污染的还原目标参数。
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
        String bOp = safe(backupOp);
        String bIso = safe(backupIso).toLowerCase(Locale.ROOT);
        String bName = safe(backupName);
        String bDisp = safe(backupDisplayName);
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

        // 1. 解析真实原始 MCC/MNC（优先物理 SubscriptionInfo -> 干净备份 -> 真实 IMSI -> 干净 beforeSimOp -> 基站兜底）
        String restoreOp = "";
        String opSrc = "";

        boolean backupOpClean = isValidPlmn(bOp)
                && (lMcc.isEmpty() || !bOp.equals(lMcc) || bOp.equals(subMccMnc));

        if (isValidPlmn(subMccMnc) && (lMcc.isEmpty() || !subMccMnc.equals(lMcc) || subMccMnc.equals(bOp))) {
            restoreOp = subMccMnc;
            opSrc = "SubscriptionInfo";
        } else if (backupOpClean) {
            restoreOp = bOp;
            opSrc = "Backup";
        } else if (imsi.length() >= 5 && imsi.substring(0, 5).matches("\\d{5}")) {
            // 若当前网络运营商前 5 位与 IMSI 一致且长度为 6，优先匹配 6 位；否则取 5 位
            if (isValidPlmn(beforeNetOp) && beforeNetOp.length() == 6 && imsi.startsWith(beforeNetOp)) {
                restoreOp = beforeNetOp;
            } else {
                restoreOp = imsi.substring(0, 5);
            }
            opSrc = "IMSI";
        } else if (isValidPlmn(beforeSimOp) && (lMcc.isEmpty() || !beforeSimOp.equals(lMcc))) {
            restoreOp = beforeSimOp;
            opSrc = "CurrentSim";
        } else if (isValidPlmn(beforeNetOp)) {
            restoreOp = beforeNetOp;
            opSrc = "NetworkFallback";
        }

        // 2. 解析真实原始 2 位小写国家码（如 "cn"）
        String mccDerivedIso = mccToIso(restoreOp);
        if (mccDerivedIso.isEmpty() && imsi.length() >= 3) {
            mccDerivedIso = mccToIso(imsi.substring(0, 3));
        }

        String restoreIso = "";
        String isoSrc = "";
        boolean backupIsoClean = isValidIso(bIso)
                && (lIso.isEmpty() || !bIso.equals(lIso) || bIso.equals(mccDerivedIso))
                && (mccDerivedIso.isEmpty() || bIso.equals(mccDerivedIso));

        if (backupIsoClean) {
            restoreIso = bIso;
            isoSrc = "Backup";
        } else if (isValidIso(mccDerivedIso)) {
            restoreIso = mccDerivedIso;
            isoSrc = "MCC(" + (restoreOp.length() >= 3 ? restoreOp.substring(0, 3) : imsi.substring(0, 3)) + ")";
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

        // 3. 解析真实原始 SIM 运营商名称
        String restoreName = "";
        if (!bName.isEmpty() && (lCar.isEmpty() || !bName.equalsIgnoreCase(lCar))) {
            restoreName = bName;
        } else if (!beforeNetName.isEmpty()
                && (lCar.isEmpty() || !beforeNetName.equalsIgnoreCase(lCar))
                && (beforeOverrideCar.isEmpty() || !beforeNetName.equalsIgnoreCase(beforeOverrideCar))) {
            restoreName = beforeNetName;
        } else {
            restoreName = fallbackCarrierNameForPlmn(restoreOp);
        }

        // 4. 解析真实卡槽显示名（若无干净备份则返回 ""，SubscriptionManagerService.setDisplayNameUsingSrc("", subId, 2) 会自动重置为真实运营商名）
        String restoreDisplayName = "";
        if (!bDisp.isEmpty() && (lCar.isEmpty() || !bDisp.equalsIgnoreCase(lCar))) {
            restoreDisplayName = bDisp;
        }

        String hint = "op=" + (restoreOp.isEmpty() ? "—" : restoreOp + "[" + opSrc + "]")
                + " iso=" + (restoreIso.isEmpty() ? "—" : restoreIso + "[" + isoSrc + "]");
        return new ResetTarget(restoreOp, restoreIso, restoreName, restoreDisplayName, iccid, hint);
    }

    /**
     * 构造第 3A 步「短时原值回写脉冲」Bundle（务必以 persistent=false 下发，绝不落盘）：
     * 驱动 com.android.phone 进程内的 UiccProfile.handleSimCountryIsoOverride() 与
     * handleCarrierNameOverride() 主动将系统属性 gsm.sim.operator.iso-country /
     * gsm.sim.operator.alpha 与 SubscriptionManagerService.countryIso 全部写回真实原值。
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
     * 仅在极端场景（历史残留的持久化覆盖因系统禁止 persistent=true 无法删除）下使用的
     * 运行时对冲覆盖包（mOverrideConfigs 优先级高于 mPersistentOverrideConfigs），
     * 确保所有伪装键被中和，国家码与运营商显示回归真实状态。
     */
    public static PersistableBundle buildNeutralizePersistentConfig(String restoreIso, String restoreName) {
        PersistableBundle pb = new PersistableBundle();
        pb.putString("sim_country_iso_override_string", isValidIso(restoreIso) ? restoreIso.toLowerCase(Locale.ROOT) : "");
        pb.putBoolean("carrier_name_override_bool", false);
        pb.putString("carrier_name_string", restoreName == null ? "" : restoreName.trim());
        pb.putBoolean("carrier_name_plmn_override_bool", false);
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
