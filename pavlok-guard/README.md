# Pavlok Guard 0.3.0

Turns a spare Samsung Galaxy A03 into a controller for a Pavlok 2 or 3. While a **blockset** is broken, the watch
beeps 10 times every minute. Every app that isn't essential is blocked, and so is installing new ones. The phone can
also be locked to this app until a set time, or behind a password.

It talks to the watch directly over Bluetooth. Tasker, AutoInput, the Pavlok app and an internet connection
aren't needed. It only ever sends beeps; it has no code for the Pavlok's shock.

> **Not yet run on a real A03 or a real Pavlok 3.** Everything below was tested on Google's Android 11 and 13
> emulators, against a simulated watch. See *First test on the real thing*.

## What it does

- **Blocksets**, each with its days and hours (overnight is fine):

  | Rule | Beeps when |
  |---|---|
  | Be at a place | you're not there, after the grace you set |
  | Stay away from a place | you're there, after the grace |
  | Check in at buttons | a ticked button hasn't been pressed for the set number of minutes |
  | Beep the whole time | always, in those hours |

- **Places** are recognised by GPS and, for indoors, by the Wi-Fi access points around them. Faked locations
  don't count. If the phone can't tell where it is, that counts as broken after 10 minutes.
- **Reconnects by itself.** Holding the watch's button makes it forget the phone. Android keeps its own half of
  the pairing and would fail to connect forever; Pavlok Guard notices the refusals, throws that half away and pairs
  again, pressing *Pair* on Android's question if it appears.
- **If the watch can't beep, the phone does**, at full volume (never during a call). During a timed lock, the watch being out of reach for
  5 minutes counts as a broken rule.
- **Only essential apps work (0.2.0),** all the time, not only during a lock. See *Blocked apps* below.
- **Timed lock:** start in *x* minutes, last *y* minutes. It can be extended, never shortened.
- **Pavlok password:** once set, changes to beeps, blocksets and the lock need it. It unlocks them for 10 minutes. You
  choose per timed lock whether it can end it early. App blocking has a separate password.
- **While locked** you can still add blocksets, extend the lock, open the allowed apps and make an emergency call. You
  can't open anything else, Settings or the notification shade, switch the phone off from its power menu, factory reset it from Settings,
  start safe mode, use adb, force stop or uninstall the app, or change the clock.

## Blocked apps

Based on [Settings Gate](../settings-gate/)'s app rules. Switched on from the start; *Block apps and installs* has the switch and the list.

- **Always works:** phone calls, the keyboard, the home screen and this app. Settings works while the phone is unlocked.
- **Allowed unless you block them:** Contacts, Clock and Calculator.
- **Blocked:** everything else with an icon, every app you added, and anything that opens web pages, videos, music or
  pictures. That includes the browser, YouTube, Gallery, Camera, Play Store, Galaxy Store, Google search, the file manager
  and **Messages** (it can show videos and links).
- **Add an app to block:** tap it in the list of apps that still work. Like Settings Gate's limits, **anyone can add one,
  even while locked; allowing one needs the password**. An app without an icon can be added by its package name. That needs
  app blocking unlocked, because blocking the wrong one can break the phone. Parts the phone can't do without are refused.
- **New apps** are blocked by themselves as soon as they're installed.
- **How:** a blocked app is hidden by the device owner. It stops, leaves the home screen and can't be opened, but keeps
  its data. An app Android won't hide is paused instead. Checked every minute, on every restart and whenever an app is added.
- **Installing** is refused from stores, APK files and a computer. *Allow installing for 10 minutes* lifts that and brings
  back the app stores and file manager for that time. Installing from a computer (**updates of Pavlok Guard included**) also needs
  the phone unlocked, and so does giving the file manager permission to install, because that's in Settings.

### The app blocking password (0.3.0)

Separate from the Pavlok password, and has to be a different one. It unlocks app blocking and installs for 10 minutes,
also while the phone is locked with the Pavlok password. During a timed lock, nothing can be unblocked at all.

- **No emergency way around it.** The emergency exit, the heat release and the crash release unlock the phone and stop
  the beeps, but apps and installs stay blocked. After one of them, a timed lock still holds app blocking until its planned
  end, and if there was only a Pavlok password, app blocking keeps it.
- **While it's locked,** a factory reset from Settings, safe mode, USB debugging and changing the clock are blocked too, even if the
  phone itself is unlocked.
- **If it's forgotten,** nothing can look it up or reset it, an app update included. What's left is wiping the phone from its recovery
  mode, which on Samsung phones with Android 11 and later
  [needs a USB cable to a computer](https://droidwin.com/boot-recovery-mode-samsung-oneui-3-android-11/), and then setting it up again.
  Keep a sealed copy with someone you trust.
- **Without one,** the Pavlok password covers app blocking too. With neither, anyone can switch blocking off.

## Ways out (always there)

Two things strapped to a body need an exit that doesn't depend on software working or a password being remembered.

- **Physical:** whatever holds the phone and the watch on must come off with something in reach, such as kitchen
  scissors. The app can't help with this one.
- **Emergency exit:** hold the button for 5 seconds. After 15 minutes (1-240, set while unlocked) the phone
  unlocks, beeping stops and the Pavlok password is removed. No password needed. It's logged, and can be cancelled.
- **Emergency call** opens Android's emergency dialer at any time.
- **Heat:** if the battery reaches 45 °C, the phone unlocks and beeping stops. In a closed box, leave vents, and
  charge it off your body. Against skin, long contact with something at 44 °C or more can burn
  ([Wikipedia](https://en.wikipedia.org/wiki/Low-temperature_burn)).
- **Crashes:** five within 10 minutes release the phone.

None of these unblock apps or installs. Phone calls always work.

## Setup (once, needs a computer)

Android only lets an app lock a phone like this when it's the *device owner*, and only on a phone with no accounts.

1. **Factory reset the A03**, and skip signing in to Google and Samsung during setup. Don't set a screen lock.
2. On the phone: Settings › About phone › Software information › tap *Build number* seven times. Then
   Settings › Developer options › *USB debugging* on.
3. Remove the Pavlok app from every phone that has it, or it will hold on to the watch.
4. On the computer, get Google's [Platform-Tools](https://developer.android.com/tools/releases/platform-tools). On
   Windows also install [Samsung's USB driver](https://developer.samsung.com/android-usb-driver).
5. Connect the phone, tap *Allow* on it, then:
   - **Windows:** put `setup.bat` and `PavlokGuard.apk` in the Platform-Tools folder and double-click `setup.bat`.
   - **Mac or Linux:** `ADB=path/to/adb setup/setup.sh PavlokGuard.apk`
6. In the app: **Watch** › tap your Pavlok › **Test beep**.

## First test on the real thing

Do these before relying on it, with no passwords and no lock set. Each takes a minute or two.

1. *Test beep* gives 10 beeps on the watch, not the phone.
2. Hold the watch's middle button until it disconnects. It should be connected again, and beep, within about two
   minutes without touching the phone.
3. Add a *Beep the whole time* blockset and a **5-minute** timed lock. Try to get out.
4. Restart the phone during that lock (hold power and volume down): it should come back locked and beeping.
5. Try the emergency exit once, so you know it works.

If something misbehaves, the **Log** screen says what the app saw.

## Check-in buttons

The A03 [has no NFC](https://m.gsmarena.com/samsung_galaxy_a03-11244.php), so tags won't work with it. Pavlok Guard uses Bluetooth
buttons that speak [BTHome](https://bthome.io), such as the
[Shelly BLU Button](https://shelly-api-docs.shelly.cloud/docs-ble/Devices/BLU/button).

- Add one on the *Check-in buttons* screen while standing where you'd press it. Presses heard much more weakly than
  that one don't count, so the phone has to be near.
- **Encrypt it.** Shelly buttons can encrypt what they send; the key is readable in the Shelly BLE Debug app
  ([how](https://shelly.guide/en/home-assistant/ble-devices/)). Each encrypted press carries a number that only goes up, so a recorded
  press can't be played back. Unencrypted ones can be copied.

## Limits

- **An allowed app can still show things.** If you allow Messages, videos and links people send can play inside it. Wi-Fi
  sign-in pages also open in a small window of Android's own.
- **Recovery mode** (power and volume keys at boot) can wipe any phone, and no app can block it. On Samsung phones with
  Android 11 and later it [needs a USB cable to a computer](https://droidwin.com/boot-recovery-mode-samsung-oneui-3-android-11/).
- **A phone that's off can't enforce anything.** Holding power and volume down restarts it, and the lock comes back;
  letting the battery run flat ends enforcement until it's charged.
- **Do Not Disturb on the watch** replaces beeps with LED flashes
  ([Pavlok's firmware notes](https://helpdesk.pavlok.com/en/articles/6435654-firmware-release-notes-2537)). The phone can't tell.
- **A watch taken off** but left near the phone still counts as connected.
- **A button carried around** still checks in. Fix it down, or require two buttons in different rooms.
- **Location** depends on what the phone can receive. Wi-Fi access points seen from next door also match.

## Build and test

```
./gradlew :app:testReleaseUnitTest :app:assembleRelease    # needs Android SDK 35
```

`.github/workflows/pavlok-guard.yml` runs the unit tests, then `ci/e2e.sh` on Android 11 and 13 emulators.
`ci/fake_watch.py` is the simulated Pavlok: a [Bumble](https://github.com/google/bumble) Bluetooth device on the emulator's virtual
radio that pairs, refuses unencrypted beeps, and can forget its pairing as the real watch does when its button is held.
`src/debug` has a hook for the tests; the release APK doesn't, and the workflow checks that.

Release builds are signed outside this repo: put `keystore.properties` and the `.jks` next to `settings.gradle`
(both git-ignored). **Every update must be signed with the same key**, or it won't install over the app on the phone.

Package `app.pavlokguard` · min Android 11 · no third-party libraries. The beep format comes from
[buttplug.io's protocol notes](https://buttplug.io/stpihkal/protocols/pavlok/) and
[pypav2](https://github.com/ayancey/pypav2). The password hashing is Settings Gate's. Android allows one device owner per
phone, so this and [Settings Gate](../settings-gate/) can't share one.
