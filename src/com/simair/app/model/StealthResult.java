package com.simair.app.model;

import com.simair.app.i18n.L;

/**
 * Complete structured result of a stealth-apply or restore operation.
 * title / summary / detailReport are supplied by the caller, already localized
 * at creation time via L.t(...); the fields themselves stay plain strings.
 */
public final class StealthResult {
    public final boolean ok;
    public final boolean partial;
    public final boolean isReset;
    public final int subId;
    public final String title;
    public final String summary;
    public final String detailReport;
    public final long elapsedMs;

    // Network display-name diagnostic fields (only evaluated when applying stealth
    // with a non-empty target carrier name)
    public final boolean networkNameUnchanged;
    public final String beforeNetworkName;
    public final String afterNetworkName;
    public final String targetCarrierName;
    public final String brandOverrideErr;

    public StealthResult(
            boolean ok,
            boolean partial,
            boolean isReset,
            int subId,
            String title,
            String summary,
            String detailReport,
            long elapsedMs
    ) {
        this(ok, partial, isReset, subId, title, summary, detailReport, elapsedMs,
                false, "", "", "", "");
    }

    public StealthResult(
            boolean ok,
            boolean partial,
            boolean isReset,
            int subId,
            String title,
            String summary,
            String detailReport,
            long elapsedMs,
            boolean networkNameUnchanged,
            String beforeNetworkName,
            String afterNetworkName,
            String targetCarrierName,
            String brandOverrideErr
    ) {
        this.ok = ok;
        this.partial = partial;
        this.isReset = isReset;
        this.subId = subId;
        this.title = title == null ? "" : title;
        this.summary = summary == null ? "" : summary;
        this.detailReport = detailReport == null ? "" : detailReport;
        this.elapsedMs = elapsedMs;
        this.networkNameUnchanged = networkNameUnchanged;
        this.beforeNetworkName = beforeNetworkName == null ? "" : beforeNetworkName.trim();
        this.afterNetworkName = afterNetworkName == null ? "" : afterNetworkName.trim();
        this.targetCarrierName = targetCarrierName == null ? "" : targetCarrierName.trim();
        this.brandOverrideErr = brandOverrideErr == null ? "" : brandOverrideErr.trim();
    }

    /** Localized verdict label derived from ok / partial / isReset. */
    public String getVerdictLabel() {
        if (isReset) {
            return ok
                    ? L.t("Original values restored", "تمت استعادة القيم الأصلية")
                    : L.t("Restore failed", "فشلت الاستعادة");
        }
        if (ok && partial) return L.t("Stealth partly applied", "طُبّق التخفّي جزئيًا");
        if (ok) return L.t("Stealth applied", "تم تطبيق التخفّي");
        return L.t("Stealth failed", "فشل تطبيق التخفّي");
    }

    /** Localized elapsed-time label; digits stay Western/LTR. */
    public String getElapsedLabel() {
        return L.f("Took %1$d ms", "استغرق %1$d مللي ثانية", elapsedMs);
    }

    /**
     * Whether, after applying stealth, the network display name
     * (getNetworkOperatorName) failed to change to the target carrier name.
     * Note: airplane mode / no signal (empty afterNetName) is a clean,
     * unexposed state and does not count as "could not be changed".
     */
    public static boolean isNetworkNameUnchanged(
            String targetCarrier,
            String targetShortName,
            String beforeNetName,
            String afterNetName
    ) {
        String tc = targetCarrier == null ? "" : targetCarrier.trim();
        String ts = targetShortName == null ? "" : targetShortName.trim();
        String after = afterNetName == null ? "" : afterNetName.trim();
        String before = beforeNetName == null ? "" : beforeNetName.trim();
        if (tc.isEmpty() || after.isEmpty()) {
            return false;
        }
        if (after.equalsIgnoreCase(tc)) return false;
        if (!ts.isEmpty() && after.equalsIgnoreCase(ts)) return false;
        // A variant that contains the target name (and no longer shows domestic traits) counts as changed
        String afterLow = after.toLowerCase();
        String tcLow = tc.toLowerCase();
        String tsLow = ts.toLowerCase();
        if ((afterLow.contains(tcLow) || tcLow.contains(afterLow)) && !SimAuditInfo.isCnName(after)) {
            return false;
        }
        if (!tsLow.isEmpty() && (afterLow.contains(tsLow) || tsLow.contains(afterLow)) && !SimAuditInfo.isCnName(after)) {
            return false;
        }
        // Still the pre-change name, still a domestic carrier name, or no match with the target => unchanged
        if (!before.isEmpty() && after.equalsIgnoreCase(before)) {
            return true;
        }
        return SimAuditInfo.isCnName(after) || !after.equalsIgnoreCase(tc);
    }
}
