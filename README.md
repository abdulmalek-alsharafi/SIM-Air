<p align="center">
  <img src="res/mipmap-xxxhdpi/ic_launcher.png" width="96" alt="SIM Air 图标">
</p>
<h1 align="center">SIM Air</h1>
<p align="center">在 Android 上为每张 SIM 卡单独设置国家码和运营商信息。</p>
<p align="center">
  <a href="https://github.com/ken-0819/SIM-Air/releases/latest"><img alt="最新版本" src="https://img.shields.io/github/v/release/ken-0819/SIM-Air?style=flat-square&amp;color=3289d5"></a>
  <img alt="Android 8.0+" src="https://img.shields.io/badge/Android-8.0%2B-27855e?style=flat-square">
  <a href="LICENSE"><img alt="Apache 2.0" src="https://img.shields.io/badge/License-Apache--2.0-596675?style=flat-square"></a>
</p>
<p align="center">
  <a href="https://github.com/ken-0819/SIM-Air/releases/download/v3.0.0/SIM-Air-3.0.0.apk"><strong>下载 v3.0.0 APK</strong></a> ·
  <a href="https://github.com/ken-0819/SIM-Air/releases">全部版本</a> ·
  <a href="https://github.com/ken-0819/SIM-Air/issues">反馈问题</a>
</p>

## 从 NRFR Pro 迁移

NRFR Pro 从 v3.0.0 起更名为 **SIM Air**。新版使用独立包名 `com.simair.app`，会作为新应用安装，旧版的设置、授权与备份不会自动迁移。

1. 在旧版关闭「重启自动恢复」，对修改过的每个卡槽分别点击「还原」。
2. 确认原始信息已恢复，再打开 SIM Air，重新授权并设置需要的卡槽。
3. 确认新版正常工作后，可自行卸载旧版。请避免两款应用同时管理同一卡槽。

## 第一次使用

1. 从 [最新发行版](https://github.com/ken-0819/SIM-Air/releases/latest) 下载 APK 并安装。最低系统版本为 Android 8.0（API 26）。
2. 选择一种授权方式。未 Root 的设备先启动 [Shizuku](https://github.com/RikkaApps/Shizuku)，再点击 SIM Air 顶部状态卡授权。已 Root 的设备可在「提权引擎」中选择「原生 Root」并授权。
3. 选择 **SIM 1** 或 **SIM 2**，设置「国家 / 地区」和「目标运营商」。需要手动输入时，打开「自定义参数」。
4. 点击「立即应用掩埋」，查看应用回读的结果。需要撤销时，选中对应卡槽，点击「还原」并确认。

## 模式与限制

| 选项 | 作用 |
| --- | --- |
| 兼容模式 | 调整国家码、运营商名称等信息，保留原始 MCC/MNC。关闭「深度无痕模式」即可使用。 |
| 深度无痕模式 | 同时改写 MCC/MNC 和 CarrierId。可能影响移动网络，例如中国广电卡可能从 5G 降至 4G。 |
| 重启自动恢复 | 设备重启后，等 Root 或 Shizuku 就绪再重新应用上次的设置。 |

SIM Air 调整的是 Android 系统中的运营商配置。它不会更改公网 IP、GPS 位置或实际入网运营商。不同系统和基带的显示结果可能不同，状态栏有时仍会显示基站下发的名称。

遇到问题时，请在 [Issues](https://github.com/ken-0819/SIM-Air/issues) 附上机型、系统版本、授权方式和复现步骤。分享日志或截图前，请遮挡手机号、ICCID 等个人信息。

## 从源码构建

准备 Bash、Python 3、JDK 17、Android SDK Platform 35 和 Build Tools。确保 `aapt2`、`d8`、`apksigner` 在 PATH 中。

```bash
export ANDROID_JAR="$ANDROID_HOME/platforms/android-35/android.jar"
bash build.sh
```

首次构建时按提示设置本地签名密码，也可通过环境变量 `SIMAIR_STORE_PASS` 提供。请妥善保管自动生成的 `scripts/simair.jks`。安装包输出到 `dist/`，自行签名的版本无法直接覆盖官方签名的版本。

## 来源与许可

SIM Air 是受 Antkites 的 [Ackites/Nrfr](https://github.com/Ackites/Nrfr) 启发的非官方社区衍生项目，由 [@ken-0819](https://github.com/ken-0819) 独立维护。抖音搜索 **KeYanken**。

本项目采用 [Apache License 2.0](LICENSE)。感谢 [Shizuku-API](https://github.com/RikkaApps/Shizuku-API) 和 [AndroidHiddenApiBypass](https://github.com/LSPosed/AndroidHiddenApiBypass)，第三方许可与改动说明见 [NOTICE](NOTICE)。
