package com.github.nrfr.pro.priv;

/**
 * 提权通道模式定义：
 * - AUTO：智能自动，按设备环境与授权状态无缝选择 Shizuku 或原生 Root；
 * - SHIZUKU：强制使用 Shizuku 免 Root 通道；
 * - ROOT：强制使用原生 Root (su + 独立 UID 0 特权进程) 直连通道，完全免安装/免启动 Shizuku。
 */
public enum PrivMode {
    AUTO("智能自动", "自动识别 Shizuku 与原生 Root 通道"),
    ROOT("原生 Root 模式", "su + 独立 UID 0 进程直连，无需 Shizuku"),
    SHIZUKU("Shizuku 模式", "免 Root 无线调试 / ADB 提权通道");

    public final String title;
    public final String desc;

    PrivMode(String title, String desc) {
        this.title = title;
        this.desc = desc;
    }

    public static PrivMode parse(String raw) {
        if (raw == null || raw.trim().isEmpty()) return AUTO;
        for (PrivMode m : values()) {
            if (m.name().equalsIgnoreCase(raw.trim())) {
                return m;
            }
        }
        return AUTO;
    }
}
