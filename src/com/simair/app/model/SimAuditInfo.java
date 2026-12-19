package com.simair.app.model;

import com.simair.app.i18n.L;
import java.util.Locale;

/**
 * Complete live audit snapshot of one SIM: the CarrierConfig override state
 * plus the signals the system actually returns to third-party apps.
 */
public final class SimAuditInfo {
    public final int slotIndex;         // 0-based (0 = SIM 1, 1 = SIM 2)
    public final int subId;

    // Fields third-party apps can read via standard TelephonyManager / SubscriptionManager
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

    // Current CarrierConfig override state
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

    /** Whether mainland-China SIM traits are still exposed. */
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
                || name.contains("\u4e2d\u56fd") || name.contains("\u4e2d\u570b") || name.contains("\u79fb\u52a8") || name.contains("\u79fb\u52d5")
                || name.contains("\u8054\u901a") || name.contains("\u806f\u901a") || name.contains("\u7535\u4fe1") || name.contains("\u96fb\u4fe1")
                || name.contains("\u5e7f\u7535") || name.contains("\u5ee3\u96fb");
    }

    /** Whether this is a China Broadnet SIM / cell (MCC+MNC 46015, or a Broadnet / CBN carrier name). */
    public static boolean isBroadnetMccMnc(String op) {
        if (op == null) return false;
        String s = op.trim();
        return s.startsWith("46015") || s.equals("46051");
    }

    public static boolean isBroadnetName(String name) {
        if (name == null || name.isEmpty()) return false;
        String low = name.toLowerCase(Locale.ROOT);
        return name.contains("\u5e7f\u7535") || name.contains("\u5ee3\u96fb")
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
     * SIM-level stealth completeness score (0-6):
     * 1. simCountryIso non-empty and not cn
     * 2. simOperator (MCC+MNC) non-empty and not 460xx
     * 3. simOperatorName is not a domestic (CN) carrier name
     * 4. simCarrierIdName is not a domestic (CN) carrier name
     * 5. networkOperatorName / subDisplayName are not domestic (CN) carrier names
     * 6. not roaming (!isNetworkRoaming)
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
        return L.f("SIM %1$d", "الشريحة %1$d", getSlotNumber());
    }

    /** Localized stealth verdict for the 0-6 audit score. */
    public String getStealthVerdict() {
        int score = getSimStealthScore();
        if (score >= 6) return L.t("Fully hidden", "مخفية بالكامل");
        if (score >= 4) return L.t("Mostly hidden", "مخفية في الغالب");
        if (score >= 1) return L.t("Partly exposed", "مكشوفة جزئيًا");
        return L.t("Not hidden", "غير مخفية");
    }

    /** Localized audit score label; digits stay Western/LTR. */
    public String getStealthScoreLabel() {
        return L.f("Stealth audit: %1$d/6 - %2$s", "فحص التخفّي: %1$d/6 - %2$s",
                getSimStealthScore(), getStealthVerdict());
    }

    /** Localized roaming-state label for audit displays. */
    public String getRoamingLabel() {
        return isNetworkRoaming
                ? L.t("Roaming", "تجوال")
                : L.t("Not roaming", "بدون تجوال");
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
