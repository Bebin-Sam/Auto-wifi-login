<p align="center">
  <img src="assets/banner.svg" alt="Auto WiFi Login — never get logged out of campus Wi-Fi again" width="960">
</p>

<p align="center">
  <a href="https://github.com/Bebin-Sam/Auto-wifi-login/raw/main/dist/WiFi-Auto-Login-v1.2.apk"><img alt="Download APK for Android" src="https://img.shields.io/badge/⬇%20Download%20APK-Android-22c55e?style=for-the-badge&labelColor=0a0a0a"></a>
</p>

<p align="center">
  <img alt="Version" src="https://img.shields.io/badge/version-1.2-22c55e?style=flat&labelColor=0a0a0a">
  <img alt="Platforms" src="https://img.shields.io/badge/platforms-Android%20%7C%20Windows%20%7C%20Linux-3b82f6?style=flat&labelColor=0a0a0a">
  <img alt="Android" src="https://img.shields.io/badge/Android-8.0%2B-22c55e?style=flat&labelColor=0a0a0a">
  <img alt="License" src="https://img.shields.io/badge/license-MIT-f4f6fb?style=flat&labelColor=0a0a0a">
</p>

Campus Wi-Fi that logs you out every few hours gets old fast. **Auto WiFi Login** sits quietly in the background, notices the moment the portal signs you out, finds the login page on its own, and signs you back in — usually within 30 seconds, without you touching anything.

It was built for the IIIT Kottayam Fortinet portal, but it auto-detects the portal type, so it also works with **Sophos / Cyberoam**, **MikroTik**, and ordinary HTML login pages.

> Your username and password never leave your device. They're stored encrypted — Android keystore on phones, DPAPI on Windows, KDE Wallet on Linux — and sent only to your own campus login page.

## Download

Tap your platform to download:

| Platform | Download |
| --- | --- |
| **Android** (phone / tablet) | [**Download APK**](https://github.com/Bebin-Sam/Auto-wifi-login/raw/main/dist/WiFi-Auto-Login-v1.2.apk) |
| **Windows** | [Download .zip](https://github.com/Bebin-Sam/Auto-wifi-login/raw/main/dist/WiFi-Auto-Login-Windows-v1.2.zip) |
| **Linux** (Fedora / KDE) | [Download .tar.gz](https://github.com/Bebin-Sam/Auto-wifi-login/raw/main/dist/WiFi-Auto-Login-Linux-v1.2.tar.gz) |

## How it works

1. **Watch.** Every 30 seconds it quietly checks whether the internet actually answers.
2. **Detect.** If the request is bounced to a login page, it knows the portal has logged you out — and which kind of portal it is.
3. **Sign in.** It fills in your saved username and password on the real login page.
4. **Confirm.** It only reports success once the internet genuinely responds again.

## Android

1. Download the APK and open it. If Android warns about an unknown source, allow it for your browser or file manager, then tap **Install**.
2. Open the app, type your Wi-Fi **username** and **password**, and tap **Save**. Leave **Login page address** empty — it finds the page itself.
3. Tap **Allow background running**, and lock the app in Recent apps.

The top of the screen shows the current status and when it last checked; the **Activity** log shows each sign-in.

> **OPPO, Huawei, Xiaomi, Vivo:** these phones close background apps aggressively. Turn off battery optimisation for the app (there's a button for it in the app) or it may stop running after a while.

## Windows

1. Download and unzip the Windows build.
2. Double-click **Setup.bat**. If SmartScreen appears, click **More info → Run anyway**.
3. Enter your Wi-Fi username and password; leave the login page empty.

It then runs hidden in the background and starts with Windows.

- Change your password: run **Setup.bat** again
- Remove it: run **Uninstall.bat**
- See what it did: `%APPDATA%\WifiAutoLogin\log.txt`

## Linux (Fedora / KDE Plasma)

1. Download, extract, and open a terminal in the folder.
2. Run `bash install.sh` and enter your Wi-Fi username and password (leave the login page empty).

It installs a systemd **user** service that starts when you log in.

```sh
systemctl --user status wifi-auto-login   # check it
bash install.sh --uninstall               # remove it
```

Log: `~/.config/wifi-auto-login/log.txt`

## Build from source

Everything is in this repo — no hidden pieces.

- **Android** — `android/`. Needs a JDK and the Android SDK (`platforms;android-34`, `build-tools;35.0.0`). Set `ANDROID_HOME`, then `bash android/build.sh`.
- **Windows** — `windows/`. Plain PowerShell, no build step.
- **Linux** — `linux/`. Plain Python 3, no build step.

## Supported portals

Fortinet (FortiGate) · Sophos / Cyberoam · MikroTik hotspot · generic HTML login forms. If yours isn't detected, you can paste its login-page address into the app's **Login page address** field.

## License

[MIT](LICENSE) — free to use, change and share.
