# Auto WiFi Login

Automatically signs you back in to a college/campus Wi-Fi captive portal whenever
it logs you out. Runs quietly in the background and re-authenticates within about
30 seconds of being kicked off, so you don't have to keep opening the login page.

Built for the IIIT Kottayam Fortinet portal, but it auto-detects and works with the
common portal types (Fortinet, Sophos/Cyberoam, MikroTik, and ordinary HTML login
forms).

Your username and password are stored **only on your own device** — encrypted in the
Android keystore on phones, in Windows DPAPI on Windows, and in KDE Wallet on Linux.
Nothing is uploaded anywhere.

## Android

1. Download **WiFi-Auto-Login-v1.2.apk** and open it on your phone. If Android warns
   about an unknown source, allow it for your browser/file manager, then tap Install.
2. Open the app, enter your Wi-Fi **username** and **password**, tap **Save**.
   Leave "Login page address" empty — the app finds it on its own.
3. Tap **Allow background running** and lock the app in Recent apps.

On phones that aggressively kill background apps (OPPO, Huawei, Xiaomi), turn off
battery optimisation for the app or it may stop running after a while. Android 8.0+.

## Windows

1. Download **WiFi-Auto-Login-Windows-v1.2.zip** and extract it.
2. Double-click **Setup.bat**. If SmartScreen appears, click More info -> Run anyway.
3. Enter your Wi-Fi username and password; leave the login page empty.

It then runs hidden in the background and starts with Windows. Re-run Setup.bat to
change the password; run Uninstall.bat to remove it.

## Linux (Fedora KDE Plasma)

1. Download **WiFi-Auto-Login-Linux-v1.2.tar.gz**, extract it, open a terminal in the
   folder.
2. Run `bash install.sh` and enter your Wi-Fi username and password (login page empty).

It installs a systemd user service that starts when you log in. Check it with
`systemctl --user status wifi-auto-login`; remove it with `bash install.sh --uninstall`.
