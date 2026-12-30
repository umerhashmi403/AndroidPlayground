# Additional Pavlok Guard tests

The [safety workflow](../../.github/workflows/pavlok-guard-safety.yml) runs on pushes to
`test/pavlok-guard-safety` and supports manual runs once installed on the default branch.
It has read-only repository access. It does not publish APKs or replace the draft release.

## Setup scripts

From `pavlok-guard`, run `python ci/test_setup.py` with Python 3.10+ and GCC on PATH.
Windows executes the batch file through cmd.exe. Linux executes the Bash script.
Each uses a temporary fake adb that records the argument list and can fail a chosen command.
The tests check fresh and repeat installs, paths with spaces, missing devices, failed installs,
refused ownership, denied fine location, a failed battery exemption and failed startup.
The last three cases fail if setup prints “Done” despite the injected error. The test checks
that each requested error was actually injected.

## Rule evaluation

Run `./gradlew testReleaseUnitTest` with the project's Android SDK and JDK.
`EngineBoundaryTest` covers all 128 weekday masks over midnight, both US clock changes,
a new day's grace period, the GPS accuracy cap, crossing the date line and expiring Wi-Fi evidence.

## Android integration

Use the workflow for these tests. They provision the app as device owner and deliberately
crash it, so the runner requires an explicitly disposable, fresh emulator on port 5554.
It uses the existing debug APK, keeps adb available and runs with emulator audio disabled.

- Feed GPS fixes inside, outside and back inside the same place. Opposite rules must alternate
  by name on the home screen. A missing fix or an inactive service cannot satisfy this check.
- Test 44.9 °C and 45.0 °C with a timed lock active. Check Android lock task, a device-owner
  restriction, saved settings, retained blocksets and the home screen.
- Set both a password and a timed lock. Trigger five separate uncaught exceptions. Relaunch
  the activity after each process exits, verify the first four locks, then check full release.
- On Android 13, use the existing simulated Bluetooth watch to check whether a second
  five-beep command reaches the watch after a heat release. Confirm release while only
  one write has arrived. A missed timing window fails separately.

These tests cannot establish physical battery temperature, real speaker volume, Samsung
One UI behavior or what a physical watch does with a command already received.
