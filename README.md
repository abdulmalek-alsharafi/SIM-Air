<p align="center">
  <img src="res/mipmap-xxxhdpi/ic_launcher.png" width="96" alt="SIM Air icon">
</p>

<h1 align="center">SIM Air</h1>
<p align="center">Set the country code and carrier information for each SIM card individually on Android.</p>
<p align="center">
  <a href="https://github.com/abdulmalek-alsharafi/SIM-Air/releases/latest"><img alt="Latest release" src="https://img.shields.io/github/v/release/abdulmalek-alsharafi/SIM-Air?style=flat-square&amp;color=3289d5"></a>
  <img alt="Android 8.0+" src="https://img.shields.io/badge/Android-8.0%2B-27855e?style=flat-square">
  <a href="LICENSE"><img alt="Apache 2.0" src="https://img.shields.io/badge/License-Apache--2.0-596675?style=flat-square"></a>
</p>
<p align="center">
  <a href="https://github.com/abdulmalek-alsharafi/SIM-Air/releases/latest"><strong>Download the latest APK</strong></a> ·
  <a href="https://github.com/abdulmalek-alsharafi/SIM-Air/releases">All releases</a> ·
  <a href="https://github.com/abdulmalek-alsharafi/SIM-Air/issues">Report an issue</a> ·
  <a href="README.ar.md">العربية</a>
</p>

## About this fork

This is the **Arabic/English fork** of SIM Air, maintained by
[@abdulmalek-alsharafi](https://github.com/abdulmalek-alsharafi). It is based on
the original project by [@ken-0819](https://github.com/ken-0819/SIM-Air) (v3.0.0).

What changed in this fork (v3.1.0):

- **Chinese was removed completely and replaced by English** as the base
  language of the app — this is a replacement, not an added language.
- **Full Arabic localization** with correct right-to-left layout throughout
  the interface and settings.
- Only two languages exist: **English and Arabic**. By default the app follows
  the device language (an Arabic device gets Arabic, any other device language
  gets English), and a language switcher in the settings lets you choose
  System default / العربية / English at any time.
- The in-app donate sheet (with its QR code) was removed.
- Update checks point to this fork's releases instead of the upstream ones.

Because this fork is signed with a different key, it **cannot be installed
over** the official upstream build (or vice versa). Uninstall the other build
first, and do not let two builds manage the same SIM slot at the same time.

## Migrating from NRFR Pro

NRFR Pro was renamed to **SIM Air** starting with v3.0.0. The new version uses
its own package name, `com.simair.app`, installs as a new app, and does not
automatically migrate the old version's settings, permissions, or backups.

1. In the old version, turn off "Auto-restore on boot" and tap "Restore" for
   each SIM slot you modified.
2. Confirm the original information is back, then open SIM Air, grant
   permission again, and configure the slots you need.
3. Once the new version works correctly, you may uninstall the old one. Avoid
   having both apps manage the same SIM slot at the same time.

## First use

1. Download the APK from the [latest release](https://github.com/abdulmalek-alsharafi/SIM-Air/releases/latest)
   and install it. Minimum system version: Android 8.0 (API 26).
2. Choose an authorization method. On a non-rooted device, start
   [Shizuku](https://github.com/RikkaApps/Shizuku) first, then tap the status
   card at the top of SIM Air to authorize. On a rooted device, select
   "Native Root" in the privilege engine and grant permission.
3. Select **SIM 1** or **SIM 2**, then set the "Country / Region" and the
   "Target carrier". If you need to type values manually, open
   "Custom parameters".
4. Tap "Apply now" and check the read-back result. To undo, select the
   corresponding slot, tap "Restore", and confirm.

## Modes and limitations

| Option | What it does |
| --- | --- |
| Compatibility mode | Adjusts the country code, carrier name, and similar information while keeping the original MCC/MNC. Turn off "Deep stealth mode" to use it. |
| Deep stealth mode | Also rewrites the MCC/MNC and CarrierId. This may affect the mobile network; for example, some carriers may drop from 5G to 4G. |
| Auto-restore on boot | After the device restarts, waits for Root or Shizuku to be ready, then re-applies your last settings. |

SIM Air adjusts the carrier configuration inside Android. It does not change
your public IP, GPS location, or the carrier your device actually connects to.
Results may vary by system and baseband, and the status bar may still show the
name broadcast by the cell tower.

If you run into a problem, please include your device model, system version,
authorization method, and reproduction steps in
[Issues](https://github.com/abdulmalek-alsharafi/SIM-Air/issues). Before sharing
logs or screenshots, hide personal information such as your phone number and
ICCID.

## Building from source

You need Bash, Python 3, JDK 17, Android SDK Platform 35, and Build Tools.
Make sure `aapt2`, `d8`, and `apksigner` are on your PATH.

```bash
export ANDROID_JAR="$ANDROID_HOME/platforms/android-35/android.jar"
bash build.sh
```

On the first build you will be prompted to set a local signing password; you
can also provide it through the `SIMAIR_STORE_PASS` environment variable. Keep
the generated `scripts/simair.jks` safe. The APK is written to `dist/`, and a
self-signed build cannot be installed over the officially signed one.

A GitHub Actions workflow (`.github/workflows/build.yml`) builds the APK on
every push and uploads it as a build artifact.

## Origin and license

SIM Air is an unofficial community derivative inspired by Antkites'
[Ackites/Nrfr](https://github.com/Ackites/Nrfr). The original SIM Air project
is maintained by [@ken-0819](https://github.com/ken-0819); this Arabic/English
fork is maintained by [@abdulmalek-alsharafi](https://github.com/abdulmalek-alsharafi).

This project is licensed under the [Apache License 2.0](LICENSE). Thanks to
[Shizuku-API](https://github.com/RikkaApps/Shizuku-API) and
[AndroidHiddenApiBypass](https://github.com/LSPosed/AndroidHiddenApiBypass);
see [NOTICE](NOTICE) for third-party licenses and a summary of modifications.
