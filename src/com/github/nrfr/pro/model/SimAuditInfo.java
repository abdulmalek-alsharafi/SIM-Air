package com.github.nrfr.pro.model;

import java.util.Locale;

/**
 * 单张 SIM 卡的完整实时审计快照（同时包含 CarrierConfig 覆盖态与系统实际返回给第三方 App 的 8 项信号）。
 */
public final class SimAuditInfo {
    public final int slotIndex;         // 0-based (0 = SIM 1, 1 = SIM 2)
    public final int subId;

    // 第三方应用可直接通过标准 TelephonyManager / SubscriptionManager 读取的字段
    public final String simCountryIso;      // getSimCountryIso()
    public final String simOperator;        // getSimOperator() -> MCC+MNC, e.g. 46001 / 44010
    public final String simOperatorName;    // getSimOperatorName()
    public final int simCarrierId;          // getSimCarrierId()
    public final String simCarrierIdName;   // getSimCarrierIdName()
    public final String networkCountryIso;  // getNetworkCountryIso()
    public final String networkOperator;    // getNetworkOperator()
    public final String networkOperatorName;// getNetworkOperatorName()
    public final boolean isNetworkRoaming;  // isNetworkRoaming()
    public final String subDisplayName;     // SubscriptionInfo.getDisplayName()
    public final String subCarrierName;     // SubscriptionInfo.getCarrierName()

    // 当前 CarrierConfig 覆盖状态
    public final String overrideIso;
    public final String overrideCarrier;
    public final boolean overridePlmn;
    public final boolean overrideForceHome;
    public final boolean hasOplPnn;

    public SimAuditInfo(
            int slotIndex,
            int subId,
            String simCountryIso,
            String simOperator,
            String simOperatorName,
            int simCarrierId,
            String simCarrierIdName,
            String networkCountryIso,
            String networkOperator,
            String networkOperatorName,
            boolean isNetworkRoaming,
            String subDisplayName,
            String subCarrierName,
            String overrideIso,
            String overrideCarrier,
            boolean overridePlmn,
            boolean overrideForceHome,
            boolean hasOplPnn
    ) {
        this.slotIndex = slotIndex;
        this.subId = subId;
        this.simCountryIso = safe(simCountryIso);
        this.simOperator = safe(simOperator);
        this.simOperatorName = safe(simOperatorName);
        this.simCarrierId = simCarrierId;
        this.simCarrierIdName = safe(simCarrierIdName);
        this.networkCountryIso = safe(networkCountryIso);
        this.networkOperator = safe(networkOperator);
        this.networkOperatorName = safe(networkOperatorName);
        this.isNetworkRoaming = isNetworkRoaming;
        this.subDisplayName = safe(subDisplayName);
        this.subCarrierName = safe(subCarrierName);
        this.overrideIso = safe(overrideIso);
        this.overrideCarrier = safe(overrideCarrier);
        this.overridePlmn = overridePlmn;
        this.overrideForceHome = overrideForceHome;
        this.hasOplPnn = hasOplPnn;
    }

    private static String safe(String s) {
        return s == null ? "" : s.trim();
    }

    public int getSlotNumber() {
        return slotIndex + 1;
    }

    public boolean hasOverride() {
        return !overrideIso.isEmpty() || !overrideCarrier.isEmpty();
    }

    /** 是否仍暴露中国大陆 SIM 特征 */
    public static boolean isCnMccMnc(String op) {
        return op != null && op.startsWith("460");
    }

    public static boolean isCnIso(String iso) {
        return iso != null && "cn".equalsIgnoreCase(iso.trim());
    }

    public static boolean isCnName(String name) {
        if (name == null || name.isEmpty()) return false;
        String low = name.toLowerCase(Locale.ROOT);
        return low.contains("china") || low.contains("cmcc") || low.contains("cucc") || low.contains("ctcc")
                || low.contains("broadnet") || low.equals("cbn")
                || name.contains("中国") || name.contains("中國") || name.contains("移动") || name.contains("移動")
                || name.contains("联通") || name.contains("聯通") || name.contains("电信") || name.contains("電信")
                || name.contains("广电") || name.contains("廣電");
    }

    /** 是否为中国广电 SIM / 基站（MCC+MNC 46015 或运营商名含广电 / Broadnet / CBN） */
    public static boolean isBroadnetMccMnc(String op) {
        if (op == null) return false;
        String s = op.trim();
        return s.startsWith("46015") || s.equals("46051");
    }

    public static boolean isBroadnetName(String name) {
        if (name == null || name.isEmpty()) return false;
        String low = name.toLowerCase(Locale.ROOT);
        return name.contains("广电") || name.contains("廣電")
                || low.contains("broadnet")
                || low.equals("cbn")
                || low.contains("cbn ")
                || low.contains(" cbn")
                || low.contains("china broadnet");
    }

    public boolean isChinaBroadnet() {
        return isBroadnetMccMnc(simOperator)
                || isBroadnetMccMnc(networkOperator)
                || isBroadnetName(simOperatorName)
                || isBroadnetName(networkOperatorName)
                || isBroadnetName(subDisplayName)
                || isBroadnetName(subCarrierName)
                || isBroadnetName(simCarrierIdName);
    }

    /**
     * 计算 SIM 级隐蔽完整度 (0-6)：
     * 1. simCountryIso 非 cn 且非空
     * 2. simOperator (MCC+MNC) 非 460xx 且非空
     * 3. simOperatorName 非国内运营商名
     * 4. simCarrierIdName 非国内运营商名
     * 5. networkOperatorName / subDisplayName 非国内运营商名
     * 6. 非漫游状态 (!isNetworkRoaming)
     */
    public int getSimStealthScore() {
        if (simCountryIso.isEmpty() && simOperator.isEmpty() && simOperatorName.isEmpty() && simCarrierId < 0) {
            return 0;
        }
        int score = 0;
        if (!simCountryIso.isEmpty() && !isCnIso(simCountryIso)) score++;
        if (!simOperator.isEmpty() && !isCnMccMnc(simOperator)) score++;
        if (!simOperatorName.isEmpty() && !isCnName(simOperatorName)) score++;
        if (!isCnName(simCarrierIdName)) score++;
        if (!isCnName(networkOperatorName) && !isCnName(subDisplayName)) score++;
        if (!isNetworkRoaming) score++;
        return score;
    }

    public boolean isNetworkClean() {
        boolean isoClean = networkCountryIso.isEmpty() || !isCnIso(networkCountryIso);
        boolean opClean = networkOperator.isEmpty() || !isCnMccMnc(networkOperator);
        return isoClean && opClean;
    }

    public String getTitleOperator() {
        if (!overrideCarrier.isEmpty()) return overrideCarrier;
        if (!simOperatorName.isEmpty()) return simOperatorName;
        if (!networkOperatorName.isEmpty()) return networkOperatorName;
        if (!subDisplayName.isEmpty()) return subDisplayName;
        return "SIM " + getSlotNumber();
    }

    public String toAuditLine() {
        return "sub=" + subId
                + " simIso=" + simCountryIso
                + " ovIso=" + overrideIso
                + " simOp=" + simOperator
                + " simName=" + simOperatorName
                + " carrierId=" + simCarrierId + "(" + simCarrierIdName + ")"
                + " subDisp=" + subDisplayName
                + " netIso=" + networkCountryIso
                + " netOp=" + networkOperator
                + " netName=" + networkOperatorName
                + " roaming=" + isNetworkRoaming
                + " score=" + getSimStealthScore() + "/6";
    }
}
