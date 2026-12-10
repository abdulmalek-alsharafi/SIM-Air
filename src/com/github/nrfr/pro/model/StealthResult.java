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
        this.ok = ok;
        this.partial = partial;
        this.isReset = isReset;
        this.subId = subId;
        this.title = title == null ? "" : title;
        this.summary = summary == null ? "" : summary;
        this.detailReport = detailReport == null ? "" : detailReport;
        this.elapsedMs = elapsedMs;
    }
}
