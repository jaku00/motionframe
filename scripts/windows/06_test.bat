@echo off
rem Installs the APK and takes screenshots of the slideshow and some settings sections (logs\t1..t5.png).
rem Do not touch the device for about 75 seconds. The tap coordinates are for a 2560x1600 screen.
setlocal
cd /d %~dp0
call "%~dp0_adb.bat" || exit /b 1
set APK=%~1
if "%APK%"=="" set APK=%~dp0MotionFrame.apk
set LOG=%~dp0logs\06_test.txt
echo === %date% %time% === > "%LOG%"
%ADB% wait-for-device
%ADB% install -r "%APK%" >> "%LOG%" 2>&1
%ADB% logcat -c
%ADB% shell input keyevent KEYCODE_WAKEUP
%ADB% shell am start -n %PKG%/.SlideshowActivity >> "%LOG%" 2>&1
echo Waiting 60 s for photos and weather...
timeout /t 60 /nobreak >nul
%ADB% shell screencap -p /sdcard/t1.png
%ADB% shell am start -n %PKG%/.SettingsActivity >> "%LOG%" 2>&1
timeout /t 4 /nobreak >nul
%ADB% shell screencap -p /sdcard/t2.png
%ADB% shell input tap 300 456
timeout /t 2 /nobreak >nul
%ADB% shell screencap -p /sdcard/t3.png
%ADB% shell input tap 300 558
timeout /t 3 /nobreak >nul
%ADB% shell screencap -p /sdcard/t4.png
%ADB% shell input tap 300 762
timeout /t 2 /nobreak >nul
%ADB% shell screencap -p /sdcard/t5.png
%ADB% shell am start -n %PKG%/.SlideshowActivity >> "%LOG%" 2>&1
for %%N in (1 2 3 4 5) do %ADB% pull /sdcard/t%%N.png "%~dp0logs\t%%N.png" >> "%LOG%" 2>&1
%ADB% logcat -d -s MotionFrame:* AndroidRuntime:E >> "%LOG%" 2>&1
echo DONE >> "%LOG%"
echo Done.
pause
