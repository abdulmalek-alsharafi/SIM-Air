package com.github.nrfr.pro.model;

/**
 * 掩埋或还原操作的完整结构化反馈结果。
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

    // 网络显示名变更诊断字段（仅在应用掩埋且目标运营商名非空时评估）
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

    /**
     * 判断应用掩埋后，网络显示名 (getNetworkOperatorName) 是否未能成功更改为目标运营商名称。
     * 注意：若手机处于飞行模式/无信号（afterNetName 为空），属于纯净无暴露状态，不视为“无法更改”。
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
        // 若名称确实改成了包含目标名称的变体（且不再含国内特征），视为已更改
        String afterLow = after.toLowerCase();
        String tcLow = tc.toLowerCase();
        String tsLow = ts.toLowerCase();
        if ((afterLow.contains(tcLow) || tcLow.contains(afterLow)) && !SimAuditInfo.isCnName(after)) {
            return false;
        }
        if (!tsLow.isEmpty() && (afterLow.contains(tsLow) || tsLow.contains(afterLow)) && !SimAuditInfo.isCnName(after)) {
            return false;
        }
        // 仍为变更前原名，或仍显示国内运营商名，或完全不匹配目标名称 => 判定为网络显示名未能更改
        if (!before.isEmpty() && after.equalsIgnoreCase(before)) {
            return true;
        }
        return SimAuditInfo.isCnName(after) || !after.equalsIgnoreCase(tc);
    }
}
