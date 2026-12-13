# NRFR PRO

> **专为新版安卓（Android 14 / 15 / 16 / 17，API 34–37+）深度适配**的 **Shizuku 免 Root + 原生 Root 双引擎**、免重启四层无痕 SIM 国家码与运营商修改工具  
> 同时向下兼容至 Android 8.0（API 26），内置 **Apple HIG 液态玻璃质感 × 全品牌 Android 系统自动识别适配 UI**

[![Android](https://img.shields.io/badge/Android-8.0%20~%2017%20(API%2026--37%2B)-34C759?style=flat-square&logo=android&logoColor=white)](https://github.com/ken-0819/NRFR-Pro/releases)
[![Release](https://img.shields.io/badge/Release-v2.4.6-007AFF?style=flat-square)](https://github.com/ken-0819/NRFR-Pro/releases/tag/v2.4.6)
[![License](https://img.shields.io/badge/License-Apache--2.0-FF9500?style=flat-square)](LICENSE)
[![Dual Engine](https://img.shields.io/badge/Engine-Root%20%2B%20Shizuku%20双引擎-5856D6?style=flat-square)](https://github.com/RikkaApps/Shizuku)
[![Original](https://img.shields.io/badge/Original%20Author-Antkites%20(Ackites%2FNrfr)-1D1D1F?style=flat-square&logo=github)](https://github.com/Ackites/Nrfr)

> ### ⚠️ 原作者标识与非官方衍生声明
> 本项目 **NRFR PRO** 是基于原作者 **Antkites（`@Ackites`）** 开源项目 **[Ackites/Nrfr](https://github.com/Ackites/Nrfr)**（遵循 [Apache License 2.0](LICENSE)）的**非官方社区衍生与深度重构版本**，与原作者无官方隶属或背书关系：
> - **原项目作者**：**Antkites**（GitHub：[`@Ackites`](https://github.com/Ackites) · X：[`@actkites`](https://x.com/actkites)）
> - **原开源仓库**：[https://github.com/Ackites/Nrfr](https://github.com/Ackites/Nrfr)（原包名：`com.github.nrfr`，许可证：`Apache-2.0`）
> - **继承与修改说明**：沿用了原项目的免 Root `CarrierConfig` 修改核心思路与启动器图标资源；代码与界面采用纯原生 Java 独立重构（新增 Android 14–17 深度适配、Root + Shizuku 双引擎、四层掩埋、自动恢复引擎与 Apple HIG 自适应 UI，完整变更与第三方许可清单详见 [NOTICE](NOTICE)）
> - **本衍生仓库（NRFR PRO）**：[https://github.com/ken-0819/NRFR-Pro](https://github.com/ken-0819/NRFR-Pro)（独立包名：`com.github.nrfr.pro`，可与原版共存）
> - **二次开发维护者抖音号**：`KeYanken`

---

## 为什么做 NRFR PRO？—— 重点针对新版安卓深度适配

随着 **Android 14 / 15 / 16 / 17（API 34–37+）** 对隐藏 API、`CarrierConfig` 持久化、Instrumentation 进程行为、强制全面屏（Edge-to-Edge）及分区存储（Scoped Storage）的持续收紧，旧版方案在新系统上容易出现**闪退/强制重启、写入失效、仍暴露 `460xx` MCC/MNC、界面被状态栏/手势条遮挡**等问题。

**NRFR PRO 针对新版安卓做了全链路重写与实机验证（已在 Android 17 / API 37 实机完整跑通）：**

| 新版安卓痛点 | Android 版本 | NRFR PRO 适配方案 |
| :--- | :---: | :--- |
| `startInstrumentation` 触发应用被杀进程/闪退 | Android 12–17 | 采用 `INSTR_FLAG_NO_RESTART (0x8)` 免重启提权通道，借 Shell 权限身份执行，**点应用不杀进程、不闪退**，并在被系统拒绝时自动回退兼容模式 |
| 仅改 3 项字段仍被第三方 App 读出 `460xx` / 国内 CarrierId | Android 11–17 | 升级 **四层协同无痕掩埋**：同步覆写 SIM `MCC/MNC` & `CarrierId` + 14 项 `CarrierConfig`（ISO / PLMN / OPL / PNN / SPDI / EHPLMN / 防漫游）+ `UiccPort` 品牌 + `Subscription` 卡槽名 |
| `CarrierConfigManager.overrideConfig` 签名变更及 `persistent=true` 受限 | Android 14–17 | 多版本反射签名自适配 + 自动降级非持久化覆写 + **三通道重启自动无感恢复引擎**（Shizuku 唤醒直连 / 开机广播与 Wi-Fi JobScheduler 补检 / 打开即自愈）+ 原始参数自愈备份 |
| 强制 Edge-to-Edge 全面屏、挖孔屏、手势小白条遮挡 | Android 15–17 | 全版本 `WindowInsets` 安全区引擎（API 30+ `systemBars \| displayCutout`，API 28–29 兼容兜底），杜绝顶栏/底栏遮挡 |
| 隐藏 API 限制 (`HiddenApiBypass`) 与高版本 `SubscriptionManager` 变动 | Android 14–17 | 结合 `HiddenApiBypass` 与 Shizuku Binder 封装，兼容 `SubscriptionManager.getSubscriptionId(slot)`（API 34+）与 `TelephonyFrameworkInitializer` |
| 分区存储导致外部目录日志写入失败 | Android 11–17 | 双路日志持久化（App 专属存储 100% 稳定主路径 + `/sdcard/Download/NRFR_PRO/` 镜像 + 应用内实时彩色日志审计抽屉） |

---

## 全版本 Android 视觉能力与全系统自动适配

应用启动时零权限自动探测设备型号、**Android 版本（API 26–37+）** 与定制系统名称，自动切换对应系统的视觉参数与交互能力：

- **Android 12–17（API 31–37+）**：启用硬件弹窗背景毛玻璃（`setBlurBehindRadius`）、壁纸莫奈动态取色、物理屏幕同心圆角、120Hz/144Hz 弹性微动效。
- **Android 10–11（API 29–30）**：`WindowInsetsController` 沉浸式状态栏/导航栏与深浅色自动跟随。
- **Android 8–9（API 26–28）**：经典轻量降级渲染层，确保低版本同样流畅零崩溃。
- **自动识别定制 ROM 并融合 Apple HIG 美学**：支持 **OriginOS / Funtouch OS / HyperOS / MIUI / ColorOS / OxygenOS / realme UI / One UI / HarmonyOS / EMUI / MagicOS / Flyme / Nothing OS / Pixel AOSP**，也可在应用内一键自由切换 **Apple Liquid Glass** 纯净苹果风或预览任意系统风格。
- **纯矢量自绘旗舰交互**：顶部 8 段余弦渐变雾化顶栏、可 1:1 跟手拖动的同心全圆润胶囊 SIM 滑块、环形隐蔽度仪表盘、iOS 物理弹簧开关、SF Symbols 风格矢量图标与悬浮液态玻璃底栏。

---

## 与原版核心对比

| 维度 | 原版 [Ackites/Nrfr](https://github.com/Ackites/Nrfr) | NRFR PRO（本仓库） |
| :--- | :--- | :--- |
| 新版安卓支持 | 最高适配至 Android 14（targetSdk 34） | **深度适配 Android 14 / 15 / 16 / 17（API 37 实机验证）**，向下兼容至 Android 8 |
| 提权方式 | 仅支持 Shizuku | **原生 Root 直连（Magisk / KernelSU / APatch，免 Shizuku）+ Shizuku 免 Root 双引擎一键切换** |
| 版本更新体验 | 需手动去仓库查看 | **更新后首次启动自动弹出更新日志 + 启动自动检测 GitHub 新版本与 APK 直链下载** |
| 提权执行体验 | 触发系统重启宿主进程 | **免重启零闪退**（Shizuku `INSTR_FLAG_NO_RESTART` / Root 独立 UID 0 进程），实时回读 8 维度对比 |
| 隐蔽覆盖深度 | 国家码 + 运营商名（3 项字段） | **4 层协同全覆写**（含 MCC/MNC、CarrierId、14+ CarrierConfig、防漫游、卡槽名） |
| 界面与包体积 | Material3 Compose（约 7 MB） | **纯原生自绘 Apple HIG + 多系统自适应（约 200 KB）** |
| 安装包名 | `com.github.nrfr` | `com.github.nrfr.pro`（独立共存，互不冲突） |

---

## 使用说明

1. 前往 [Releases 页面](https://github.com/ken-0819/NRFR-Pro/releases) 下载最新 `NRFR-PRO-*.apk` 并安装。
2. 选择任意一种提权通道：
   - **原生 Root 模式（推荐已 Root 设备）**：无需安装或启动 Shizuku！打开 **NRFR PRO**，点击顶部状态卡或「提权引擎」切换至 **原生 Root 模式**，在 Magisk / KernelSU / APatch 弹窗中授予永久超级用户权限即可直连执行（支持开机零依赖自动恢复）。
   - **Shizuku 免 Root 模式**：安装并启动 [Shizuku](https://github.com/RikkaApps/Shizuku)（通过无线调试或电脑 ADB 激活即可），在顶部状态卡点击「立即授权」。
3. 拖动或点击顶部胶囊滑块选择 SIM1 / SIM2，选定目标国家与运营商后点击底部「立即应用掩埋」即可实时生效；随时可点「还原」无损恢复原始配置。

> **透明说明**：
> - 物理蜂窝基站实时广播的 `netIso / netOp` 由所在信号塔决定；如需连基站项也完全清零，配合开启「飞行模式 + Wi-Fi」即可。
> - Android 14–17 `user` 系统在底层 `CarrierConfigLoader` 中硬性拦截非系统应用传入 `persistent=true`，且 MCC/MNC 深度层仅驻留内存，因此重启后系统会清零临时覆写。**内置「重启自动恢复引擎」**：原生 Root 模式开机 SIM 就绪即直接走 UID 0 全自动批处理恢复（无需 Shizuku、无需 Wi-Fi）；免 Root 模式则在 Shizuku 就绪后自动无感补齐。

---

## 本地编译（无需 Gradle，数秒出包）

本项目不依赖臃肿构建链，仅需 `aapt2`、`javac`（JDK 11+）、`d8`、`apksigner` 即可本地极速编译签名：

```bash
bash build.sh
```

编译产物输出至 `dist/NRFR-PRO-2.4.6.apk`（首次运行自动在本地生成 `scripts/nrfr-v2.jks`，该密钥文件已被 `.gitignore` 严格忽略，不会提交到仓库）。

---

## 开源许可、原作者标识与第三方致谢

本项目沿用与原项目一致的 **[Apache License 2.0](LICENSE)** 开源发布，完整归属声明与内嵌第三方库许可原文见 **[NOTICE](NOTICE)**：

- **原开源项目（原作者）**：**Antkites**（GitHub [`@Ackites`](https://github.com/Ackites) / X [`@actkites`](https://x.com/actkites)）— **[Ackites/Nrfr](https://github.com/Ackites/Nrfr)**（Apache License 2.0）。感谢原作者开创性的免 Root `CarrierConfig` SIM 国家码修改方案！
- **非官方衍生说明**：NRFR PRO 为社区独立重构的**非官方衍生版**，不代表原作者立场；如原作者对名称或图标有任何调整建议，欢迎随时通过 GitHub Issue 联系配合处理。
- **内嵌开源组件**：
  - [RikkaApps/Shizuku-API](https://github.com/RikkaApps/Shizuku-API)（Copyright (c) 2021 RikkaW，**MIT License**）
  - [LSPosed/AndroidHiddenApiBypass](https://github.com/LSPosed/AndroidHiddenApiBypass)（**Apache License 2.0**）
- **NRFR PRO 二次开发维护与反馈**：GitHub Issues 或抖音搜索 **`KeYanken`**
