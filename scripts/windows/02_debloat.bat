@echo off
rem Removes the packages listed in debloat-sm-t805.txt for user 0 (pm uninstall -k --user 0) and tunes settings.
rem Nothing is removed from the system partition: a factory reset brings everything back.
rem The list is made for the Samsung SM-T805 (Android 6.0.1). Review it before using it on other devices.
setlocal EnableDelayedExpansion
cd /d %~dp0
call "%~dp0_adb.bat" || exit /b 1
set LOG=%~dp0logs\02_debloat.txt
set LIST=%~1
if "%LIST%"=="" set LIST=%~dp0debloat-sm-t805.txt
echo === %date% %time% === > "%LOG%"
%ADB% wait-for-device
%ADB% shell dumpsys account > "%~dp0logs\02_accounts.txt" 2>&1
echo Removing packages, this takes a couple of minutes...
for /f "usebackq eol=# delims=" %%P in ("%LIST%") do (
  set "R="
  for /f "delims=" %%O in ('"%ADB% shell pm uninstall -k --user 0 %%P 2^>^&1"') do set "R=%%O"
  echo %%P : !R! >> "%LOG%"
  echo %%P : !R!
)
echo --- settings >> "%LOG%"
%ADB% shell settings put global window_animation_scale 0 >> "%LOG%" 2>&1
%ADB% shell settings put global transition_animation_scale 0 >> "%LOG%" 2>&1
%ADB% shell settings put global animator_duration_scale 1 >> "%LOG%" 2>&1
%ADB% shell settings put global wifi_sleep_policy 2 >> "%LOG%" 2>&1
%ADB% shell settings put secure screensaver_enabled 0 >> "%LOG%" 2>&1
%ADB% shell settings put global package_verifier_enable 0 >> "%LOG%" 2>&1
echo --- remaining packages >> "%LOG%"
%ADB% shell pm list packages -e >> "%LOG%" 2>&1
echo Rebooting the device...
%ADB% reboot
%ADB% wait-for-device
echo DONE >> "%LOG%"
echo Done: %LOG%
pause
