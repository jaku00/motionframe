@echo off
rem First installation: installs the APK, grants permissions and makes the app device owner (kiosk mode).
rem Device owner can only be set when the device has no accounts (best right after a factory reset).
rem Usage: 03_install.bat [path\to\MotionFrame.apk]
setlocal
cd /d %~dp0
call "%~dp0_adb.bat" || exit /b 1
set APK=%~1
if "%APK%"=="" set APK=%~dp0MotionFrame.apk
set LOG=%~dp0logs\03_install.txt
echo === %date% %time% === > "%LOG%"
%ADB% wait-for-device
echo Installing %APK% ...
%ADB% install -r "%APK%" >> "%LOG%" 2>&1
%ADB% shell pm grant %PKG% android.permission.CAMERA >> "%LOG%" 2>&1
%ADB% shell pm grant %PKG% android.permission.READ_EXTERNAL_STORAGE >> "%LOG%" 2>&1
%ADB% shell dumpsys deviceidle whitelist +%PKG% >> "%LOG%" 2>&1
echo --- device owner >> "%LOG%"
%ADB% shell dpm set-device-owner %PKG%/.AdminReceiver >> "%LOG%" 2>&1
%ADB% shell settings put system screen_off_timeout 60000 >> "%LOG%" 2>&1
%ADB% shell settings put global stay_on_while_plugged_in 0 >> "%LOG%" 2>&1
%ADB% shell am start -n %PKG%/.SlideshowActivity >> "%LOG%" 2>&1
timeout /t 8 /nobreak >nul
%ADB% shell dumpsys activity services %PKG% >> "%LOG%" 2>&1
%ADB% logcat -d -s MotionFrame:* AndroidRuntime:E >> "%LOG%" 2>&1
echo DONE >> "%LOG%"
echo Done: %LOG%
pause
