WiFi Auto Login - Windows
=========================
1. Unzip this folder anywhere (e.g. Desktop).
2. Double-click Setup.bat. Enter your Wi-Fi username and password.
   Leave "Login page" empty - it finds it by itself.
3. Done. It runs hidden in the background and starts with Windows.
   Every 30 seconds it checks the internet; if the college Wi-Fi logged
   you out, it signs you back in.

Log of what it did:  %APPDATA%\WifiAutoLogin\log.txt
Change password:     run Setup.bat again
Remove it:           double-click Uninstall.bat

If Windows shows "Windows protected your PC", click More info > Run anyway.
Your password is stored encrypted, only readable by your Windows account.
