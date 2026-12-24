@echo off
rem Updates the app over USB. Updates over the network come from apkdock (Settings - Updates on the device).
rem Usage: 04_update.bat [path\to\MotionFrame.apk]
setlocal
cd /d %~dp0
call "%~dp0_adb.bat" || exit /b 1
set APK=%~1
if "%APK%"=="" set APK=%~dp0MotionFrame.apk
set LOG=%~dp0logs\04_update.txt
echo === %date% %time% === > "%LOG%"
%ADB% wait-for-device
%ADB% install -r "%APK%" >> "%LOG%" 2>&1
%ADB% shell pm grant %PKG% android.permission.CAMERA >> "%LOG%" 2>&1
%ADB% shell pm grant %PKG% android.permission.READ_EXTERNAL_STORAGE >> "%LOG%" 2>&1
%ADB% logcat -c
%ADB% shell am start -n %PKG%/.SlideshowActivity >> "%LOG%" 2>&1
echo Waiting 30 s...
timeout /t 30 /nobreak >nul
%ADB% logcat -d -s MotionFrame:* AndroidRuntime:E >> "%LOG%" 2>&1
%ADB% shell screencap -p /sdcard/screen.png
%ADB% pull /sdcard/screen.png "%~dp0logs\screen.png" >> "%LOG%" 2>&1
echo DONE >> "%LOG%"
echo Done: %LOG%
pause
