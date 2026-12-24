@echo off
rem Reads device info, accounts and the package list into logs\01_diagnostics.txt. Changes nothing.
setlocal
cd /d %~dp0
call "%~dp0_adb.bat" || exit /b 1
set LOG=%~dp0logs\01_diagnostics.txt
echo === %date% %time% === > "%LOG%"
%ADB% version >> "%LOG%" 2>&1
echo Accept "Allow USB debugging" on the device if asked...
%ADB% wait-for-device
for %%P in (ro.product.model ro.build.version.release ro.build.version.sdk ro.build.display.id ro.product.cpu.abi) do (
  echo %%P: >> "%LOG%" & %ADB% shell getprop %%P >> "%LOG%" 2>&1
)
echo --- accounts >> "%LOG%"
%ADB% shell dumpsys account >> "%LOG%" 2>&1
echo --- storage >> "%LOG%"
%ADB% shell df >> "%LOG%" 2>&1
echo --- enabled packages >> "%LOG%"
%ADB% shell pm list packages -e >> "%LOG%" 2>&1
echo --- disabled packages >> "%LOG%"
%ADB% shell pm list packages -d >> "%LOG%" 2>&1
echo --- cameras >> "%LOG%"
%ADB% shell dumpsys media.camera >> "%LOG%" 2>&1
echo DONE >> "%LOG%"
echo Done: %LOG%
pause
