@echo off
rem Saves a screenshot to logs\screen.png and the app log to logs\05_log.txt.
setlocal
cd /d %~dp0
call "%~dp0_adb.bat" || exit /b 1
%ADB% shell screencap -p /sdcard/screen.png
%ADB% pull /sdcard/screen.png "%~dp0logs\screen.png"
%ADB% logcat -d -s MotionFrame:* AndroidRuntime:E > "%~dp0logs\05_log.txt" 2>&1
echo Done.
pause
