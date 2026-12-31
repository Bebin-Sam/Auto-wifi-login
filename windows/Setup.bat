@echo off
title WiFi Auto Login - Setup
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0WifiAutoLogin.ps1" -Setup
