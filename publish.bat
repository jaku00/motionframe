@echo off
rem Commits all changes and pushes them to GitHub. Refuses to publish signing keys or local.properties.
setlocal EnableDelayedExpansion
chcp 65001 >nul
cd /d %~dp0
where git >nul 2>&1 || (echo Git is missing. Install: winget install --id Git.Git -e & pause & exit /b 1)
echo.
echo === Publish to GitHub ===
echo.
git config user.name >nul 2>&1 || (set /p GN=Your name for git: & git config user.name "!GN!")
git config user.email >nul 2>&1 || (set /p GE=E-mail for git, e.g. user@users.noreply.github.com: & git config user.email "!GE!")
git pull --rebase --autostash -q
echo Changes:
git status --short
git status --porcelain > "%TEMP%\publish_status.txt"
for %%A in ("%TEMP%\publish_status.txt") do set SIZE=%%~zA
if "!SIZE!"=="0" (
  echo   ^(no changes^)
  pause
  exit /b 0
)
git status --porcelain | findstr /i "keystore local.properties .jks" >nul
if not errorlevel 1 (
  echo.
  echo WARNING: the changes contain a signing key or local.properties. Stopping.
  pause
  exit /b 1
)
echo.
set /p MSG=Describe the change (Enter = "Update"): 
if "!MSG!"=="" set MSG=Update
git add -A
git commit -q -m "!MSG!" || (echo Commit failed. & pause & exit /b 1)
git push -q || (echo Push failed. & pause & exit /b 1)
for /f %%H in ('git rev-parse --short HEAD') do echo Published: %%H "!MSG!"
for /f "delims=" %%U in ('git remote get-url origin') do echo %%U
pause
