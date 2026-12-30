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

## Deterministic timing tests

Run `bash ci/test_host.sh` with JDK 17 or newer. The script compiles the production
`App.java` and `Siren.java` into a temporary directory with small test doubles from
`ci/host`. These doubles never enter the Android build. Both suites run even if one fails.

- `CrashWindowTest` exercises the installed uncaught-exception handler, preserving the stored
  counters across simulated restarts. It interprets “five within 10 minutes” as a rolling
  window. For crashes at 0, 540, 550, 560, 601 and 602 seconds the last five fit within
  62 seconds. The test expects a release on the sixth crash.
- `SirenTest` counts calls to `ToneGenerator.startTone` with a simulated clock and audio mode.
  It checks normal playback, a call already in progress, explicit cancellation and a call
  starting between the first two tones. These are requests issued by the app. Android and
  the device determine what is audible.

## Android integration

Use the workflow for Android 11, 12 and 13. The tests provision the app as device owner and deliberately
crash it, so the runner requires an explicitly disposable, fresh emulator on port 5554.
It keeps adb available and runs with emulator audio disabled. Android 11 and 12 use
the regular debug APK with `am crash`. On Android 13 the shell request left the process
alive. The workflow temporarily adds a deliberate exception to the debug receiver on
that runner, restores the file after building and never distributes the test APK.
The production handler and release code are unchanged.

- Feed GPS fixes inside, outside and back inside the same place. Opposite rules must alternate
  by name on the home screen. A missing fix or an inactive service cannot satisfy this check.
- Test 44.9 °C and 45.0 °C with a timed lock and a pending emergency exit.
  Check Android lock task, a device-owner restriction, the cleared countdown, saved settings,
  retained blocksets and the home screen after reopening the app.
- Set both a password and a timed lock. Trigger five separate uncaught exceptions. Relaunch
  the activity after each process exits, verify the first four locks, then check full release.
  Check the release reason in Android logcat. Report persistence of the in-app log separately,
  since its asynchronous write can be lost when the process exits.
- On Android 13, use the existing simulated Bluetooth watch to check whether a second
  five-beep command reaches the watch after a heat release. Confirm release while only
  one write has arrived. A missed timing window fails separately.

These tests cannot establish physical battery temperature, real speaker volume, Samsung
One UI behavior or what a physical watch does with a command already received.
