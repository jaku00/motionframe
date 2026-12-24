@echo off
rem Shared helper: finds adb.exe and the APK. Called by the other scripts.
set ADB=
if exist "%~dp0platform-tools\adb.exe" set ADB="%~dp0platform-tools\adb.exe"
if not defined ADB for %%A in (adb.exe) do if not "%%~$PATH:A"=="" set ADB="%%~$PATH:A"
if not defined ADB (
  echo adb.exe not found. Put Android SDK Platform-Tools in "%~dp0platform-tools" or on PATH.
  echo Download: https://developer.android.com/tools/releases/platform-tools
  pause
  exit /b 1
)
set PKG=fi.zukovits.kuvakehys
if not exist "%~dp0logs" mkdir "%~dp0logs"
exit /b 0
