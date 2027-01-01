@echo off
rem One-time setup of Pavlok Guard from Windows. See README.md for what to do on the phone first.
rem Put this file, PavlokGuard.apk and Google's platform-tools (adb.exe) in one folder, then double-click it.
setlocal
cd /d "%~dp0"
set PKG=app.pavlokguard
set APK=%~1
if "%APK%"=="" set APK=PavlokGuard.apk

adb get-state 2>nul | find "device" >nul
if errorlevel 1 (
  echo STOPPED: no phone found. Check the cable, USB debugging, and the prompt on the phone.
  goto end
)
echo == Other Pavlok apps ^(uninstall any listed here, or they will compete for the watch^)
adb shell pm list packages | findstr /i pavlok | findstr /v %PKG%

echo == Installing
adb install -r "%APK%"
if errorlevel 1 (
  echo STOPPED: the install failed.
  echo If Pavlok Guard is already on the phone, open it, unlock it, then Block apps and installs ^> Allow installing for 10 minutes, and run this again.
  goto end
)

echo == Making it the device owner
adb shell dumpsys device_policy | find "admin=ComponentInfo{%PKG%/" >nul
if not errorlevel 1 goto grants
adb shell dpm set-device-owner %PKG%/.AdminReceiver | find "Success"
if errorlevel 1 (
  echo STOPPED: remove every account in Settings ^> Accounts and backup, then run this again.
  goto end
)

:grants
echo == Permissions
adb shell pm grant %PKG% android.permission.ACCESS_FINE_LOCATION
adb shell pm grant %PKG% android.permission.ACCESS_COARSE_LOCATION
adb shell pm grant %PKG% android.permission.ACCESS_BACKGROUND_LOCATION
adb shell pm grant %PKG% android.permission.WRITE_SECURE_SETTINGS
adb shell dumpsys deviceidle whitelist +%PKG%

echo == Starting
adb shell am start -n %PKG%/.MainActivity >nul
echo Done. Next: choose your Pavlok on the phone, under Watch.

:end
pause
