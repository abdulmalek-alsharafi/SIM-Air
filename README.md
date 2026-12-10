# NRFR PRO

**NRFR PRO**（包名：`com.github.nrfr.pro`）是一款基于 Shizuku 的免 Root、免重启四层无痕 SIM 运营商与区域身份管理工具，融合 **Apple Human Interface Guidelines (Liquid Glass)** 视觉质感与 **全品牌 Android 系统自适应 UI 引擎**。

- **GitHub 开源仓库**：https://github.com/ken-0819/NRFR-Pro
- **作者抖音号**：`KeYanken`
- **最低系统要求**：Android 8.0 (API 26) — 全面适配至 Android 17 (API 37+)

---

## 核心特性

### 1. Apple HIG 质感 × 全品牌 Android 自适应界面
- **自动设备与系统识别**（`DeviceEnvDetector`）：零额外权限自动探测机型、Android 版本 (API 26–37+) 与定制 ROM（**OriginOS / Funtouch OS / HyperOS / MIUI / ColorOS / OxygenOS / realme UI / One UI / HarmonyOS / EMUI / MagicOS / Flyme / Nothing OS / Pixel AOSP**），自动匹配对应系统的色彩韵律与同心圆角几何，并支持随时切换 **Apple Liquid Glass** 纯净苹果风或其它系统风格。
- **跨版本 Android 能力渐进增强**：
  - `API 31+`（Android 12–17）：窗口背景硬件毛玻璃、莫奈壁纸动态取色、物理屏幕圆角同心适配。
  - `API 30`（Android 11）：`WindowInsetsController` 沉浸式状态栏/手势条与挖孔安全区。
  - `API 26–29`（Android 8–10）：稳定降级兼容渲染，无崩溃零闪退。
- **纯矢量自绘旗舰组件**：
  - iOS 26 风格顶部 **8 段余弦渐变雾化顶栏** + 大标题折叠衔接。
  - **可拖动同心全圆润胶囊 SIM 滑块**（1:1 跟手拖拽、中点触感反馈、速度感知轻甩切卡）。
  - 自绘 **Apple Health 环形隐蔽度仪表盘**、**iOS 物理弹簧开关**、**SF Symbols 风格几何矢量图标**与**悬浮液态玻璃底栏**。

### 2. 零闪退四层无痕 SIM 掩埋
- **免重启提权通道**：采用 `INSTR_FLAG_NO_RESTART` 免杀进程执行，点击应用后不再重启或闪退。
- **四层协同覆写**：
  1. 深度层：覆写 SIM MCC/MNC、SPN、PNN 与 CarrierId。
  2. 配置层：14+ 项 `CarrierConfig` 全量覆盖（ISO / PLMN / OPL / PNN / SPDI / EHPLMN / 防漫游）。
  3. 品牌层：同步覆写 `UiccPort` 网络显示品牌。
  4. 卡槽层：同步更新 `Subscription` 卡槽名称。
- **完整审计与一键无损还原**：首次覆写前自动备份原始 SIM 参数，双路持久化日志并实时回读 8 维度状态。

---

## 本地编译（纯 Java + Android SDK，无需 Gradle）

项目零第三方重依赖，依赖 `aapt2`、`javac`、`d8`、`apksigner` 即可在数秒内完成编译与 v2+v3 签名（产物体积仅 ~160 KB）：

```bash
bash build.sh
```

> 产物输出至 `dist/NRFR-PRO-2.2.0.apk`。本地签名密钥会在首次执行 `build.sh` 时自动生成于 `scripts/nrfr-v2.jks`（已被 `.gitignore` 忽略，不提交至仓库）。

---

## 致谢

致敬原开源项目：[Ackites/Nrfr](https://github.com/Ackites/Nrfr) (`com.github.nrfr`) 与 [RikkaApps/Shizuku](https://github.com/RikkaApps/Shizuku)。
