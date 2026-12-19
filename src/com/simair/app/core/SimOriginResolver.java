package com.simair.app.core;

import android.os.IBinder;
import android.os.PersistableBundle;
import android.telephony.SubscriptionInfo;
import com.simair.app.model.SimAuditInfo;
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
        public final String restoreName;        // e.g. "小米移动" / "中国广电" / "中国联通"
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

    /** 根据 MCC 判断标准 MNC 位数（北美/墨西哥等 3 位 MNC 返回 3，其余默认 2） */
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

    /** 根据常见 PLMN 提供保底运营商名称（仅当备份缺失且无法读取原名称时兜底） */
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

    /** 判断某运营商名/卡槽名是否明显与 CN 物理卡冲突（用于拦截旧版残留的伪装名称） */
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
     * 判断是否为 AOSP / CarrierId 默认的英文四大运营商兜底名（如 China Unicom）。
     * 当用户使用虚拟运营商（如小米移动、蜗牛移动等）或自定义卡槽名时，进入应用记录下的真实原名优先级高于此类通用英文名。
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
            // Android 8–9 (API 26–28) 兜底：使用 getMcc() / getMnc() 整型接口并按 MCC 规范补零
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
     * 规范化 ICCID（去除空白与尾部填充字符 F/f），兼容 19 位与 20 位尾 F 两种 SIM 读法。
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
     * 通过 IPhoneSubInfo 直读物理 SIM 的真实 ICCID（解决 Android 11–15 / ColorOS 15 下
     * SubscriptionInfo.getIccId() 返回空串导致持久化 XML 清理跳过的问题）。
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
     * 综合真实物理 IMSI、SubscriptionInfo MCC/MNC、本地原始快照与当前网络信息，
     * 解析出保证干净、未受伪装污染的还原目标参数。
     *
     * 权威优先级：
     * 1) 真实物理 IMSI（因掩埋时始终传 imsi=null，IccRecords.getIMSI() 永远是硬件原卡 IMSI，绝不会被伪装或旧版脏备份污染）；
     * 2) 仅在极端 ROM 拦截 IMSI 读取时，降级到 SubscriptionInfo / 本地干净备份 / 基站兜底，并严格过滤历史脏备份。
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

        // 1. 解析真实原始 MCC/MNC（物理 IMSI 最高权威，彻底杜绝旧版被 44010/JP 污染的备份把卡拉向日本）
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
            // 降级路径（无 IMSI 时）：不再用 subMccMnc.equals(bOp) 放行双双被污染的 44010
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

        // 2. 解析真实原始 2 位小写国家码（如 "cn" / "us"）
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

        // 判定本地旧备份是否与真实物理卡一致（若旧备份曾被 44010/JP 污染，则其 name/disp 必须一并抛弃）
        boolean backupOpConsistent = bOp.isEmpty() || restoreOp.isEmpty()
                || (bOp.length() >= 3 && restoreOp.length() >= 3
                && bOp.substring(0, 3).equals(restoreOp.substring(0, 3)));
        boolean backupIsoConsistent = bIso.isEmpty() || restoreIso.isEmpty()
                || bIso.equalsIgnoreCase(restoreIso);
        boolean backupTrusted = backupOpConsistent && backupIsoConsistent;
        boolean sameMccAsNet = restoreOp.length() >= 3 && beforeNetOp.length() >= 3
                && restoreOp.substring(0, 3).equals(beforeNetOp.substring(0, 3));
        // 3. 解析真实原始 SIM 运营商名称（严格优先保留进入应用时记录的非四大运营商/MVNO/自定义原名，绝不轻易退化为 China Unicom）
        String plmnFallbackName = fallbackCarrierNameForPlmn(restoreOp);
        String cleanBName = isCleanOrigName(bName, backupTrusted, restoreIso, lCar, plmnFallbackName, hasRealImsi, bOp, imsi) ? bName : "";
        String cleanBDisp = isCleanOrigName(bDisp, backupTrusted, restoreIso, lCar, plmnFallbackName, hasRealImsi, bOp, imsi) ? bDisp : "";
        String cleanBSubCar = isCleanOrigName(bSubCar, backupTrusted, restoreIso, lCar, plmnFallbackName, hasRealImsi, bOp, imsi) ? bSubCar : "";
        String cleanBNet = isCleanOrigName(bNetName, backupTrusted, restoreIso, lCar, plmnFallbackName, hasRealImsi, bOp, imsi) ? bNetName : "";
        String cleanBCid = isCleanOrigName(bCidName, backupTrusted, restoreIso, lCar, plmnFallbackName, hasRealImsi, bOp, imsi) ? bCidName : "";

        // 优先挑选最真实具体的原始名称（若某字段是通用英文 "China Unicom"，但卡槽/网络/Subscription 记录了真实非四大名称，优先后者）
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

        // PNN 原始网络显示名：优先使用记录下的真实网络显示名，其次 restoreName
        String restorePnnName = !cleanBNet.isEmpty() ? cleanBNet : restoreName;

        // 4. 解析真实卡槽显示名：优先使用进入应用时记录的原始卡槽名 / 原始运营商名；
        //    若所有原名缺失则用 restoreName 兜底，避免传空串 "" 导致系统回退成英文 "China Unicom"
        String restoreDisplayName = pickBestRecordedName(cleanBDisp, cleanBSubCar, cleanBName, cleanBNet, cleanBCid);
        if (restoreDisplayName.isEmpty()) {
            restoreDisplayName = restoreName;
        }

        String hint = "op=" + (restoreOp.isEmpty() ? "—" : restoreOp + "[" + opSrc + "]")
                + " iso=" + (restoreIso.isEmpty() ? "—" : restoreIso + "[" + isoSrc + "]")
                + (backupTrusted ? "" : " (已拦截旧脏备份)");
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
            // 仅当该名称本身就是此物理卡的已知运营商/确认一致时放行，否则视为伪装残留
            boolean matchesPlmn = !plmnFallbackName.isEmpty() && candidate.equalsIgnoreCase(plmnFallbackName);
            boolean matchesImsi = hasRealImsi && isValidPlmn(bOp) && imsi.startsWith(bOp);
            return matchesPlmn || matchesImsi;
        }
        return true;
    }

    private static String pickBestRecordedName(String... candidates) {
        if (candidates == null) return "";
        // 第一轮：优先非通用英文名（保留中文名、MVNO 虚拟运营商名、自定义卡名）
        for (String c : candidates) {
            if (c != null && !c.isEmpty() && !isGenericEnglishCarrierName(c)) {
                return c;
            }
        }
        // 第二轮：若所有记录字段均为空或仅存英文通用名，则取首个非空项
        for (String c : candidates) {
            if (c != null && !c.isEmpty()) {
                return c;
            }
        }
        return "";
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
     * 两阶段运行时对冲 · 阶段 1（回写驱动包）：
     * 当系统阻止 persistent=true 导致 mPersistentOverrideConfigs 滞留内存时，先以更高优先级的
     * mOverrideConfigs(persistent=false) 强制清空所有伪装键，并同步驱动 UiccProfile 将
     * gsm.sim.operator.iso-country 与 gsm.sim.operator.alpha 写回真实原值。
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
     * 两阶段运行时对冲 · 阶段 2（纯净默认值对冲包）：
     * 在阶段 1 已将系统属性写回真实原值后，用 AOSP 默认空值（sim_country_iso_override_string=""、
     * carrier_name_override_bool=false）覆盖掉底层滞留的 mPersistentOverrideConfigs，
     * 使 CarrierConfigManager.getConfigForSubId() 与 UiccProfile 均回归纯净未覆写状态。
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
     * 兼容旧入口：返回含原值 ISO 的运行时对冲包（在纯净空值被个别 OEM 回弹时作为兜底）。
     */
    public static PersistableBundle buildNeutralizePersistentConfig(String restoreIso, String restoreName) {
        PersistableBundle pb = buildCleanNeutralizeConfig();
        pb.putString("sim_country_iso_override_string", isValidIso(restoreIso) ? restoreIso.toLowerCase(Locale.ROOT) : "");
        pb.putString("carrier_name_string", safe(restoreName));
        return pb;
    }

    /**
     * 检测 CarrierConfig 中是否仍残留伪装键（包括 ISO、运营商名、PLMN/PNN 覆盖与防漫游键）。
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
     * 判断当前回读的 SIM 运营商名称是否仍滞留在伪装名（如国内卡仍显示 NTT docomo）。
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
