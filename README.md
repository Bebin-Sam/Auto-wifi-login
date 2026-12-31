# Auto WiFi Login

Automatically signs you back in to a college/campus Wi-Fi captive portal whenever
it logs you out. Runs quietly in the background and re-authenticates within about
30 seconds of being kicked off, so you don't have to keep opening the login page.

Built for the IIIT Kottayam Fortinet portal, but it auto-detects and works with the
common portal types (Fortinet, Sophos/Cyberoam, MikroTik, and ordinary HTML login
forms).

## Install (Android)

1. Download **WiFi-Auto-Login-v1.2.apk** from this repo.
2. Open it on your phone. If Android warns about installing from an unknown source,
   allow it for your browser/file manager, then tap Install.
3. Open the app, enter your Wi-Fi **username** and **password**, and tap **Save**.
   Leave "Login page address" empty — the app finds it on its own.
4. Tap **Allow background running**, and lock the app in Recent apps so the phone
   doesn't close it.

That's it. The status at the top shows when it last checked, and the Activity log
shows each sign-in.

### Notes

- Your username and password are stored **only on your device**, with the password
  encrypted in the Android keystore. Nothing is uploaded anywhere.
- On phones that aggressively kill background apps (OPPO, Huawei, Xiaomi), make sure
  battery optimisation is turned off for the app, or it may stop running after a while.
- Works on Android 8.0 and newer.
