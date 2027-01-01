# Settings Gate 2.15.0

A device-owner app for Android 10–17 (built for a Samsung Galaxy S24 FE, SM-S721U1). It replaces Family Link's
install approvals and punishes tampering with your blocker apps:

- **Settings stays usable (2.8).** Settings Gate no longer closes Settings. Keeping Settings closed is
  left to your other blockers (StayFocused, AppLock); Settings Gate punishes what's done in it. While
  Settings is locked, switching off anything a protected app is expected to keep starts the lockdown
  below. A short list of apps (Digital Wellbeing, Samsung's Device care and Modes and Routines, Settings
  search where it's a separate app) is paused while locked where Android allows it; Android 15 and
  later refuse to pause Settings itself.
- **Watchdog.** Settings Gate's accessibility service checks the protected apps every 3 seconds and on
  every screen change, runs daily limits, and switches its own and your blockers' accessibility
  services straight back on if anyone turns them off. It starts during early boot, before the phone
  is unlocked. 2.9.2: when an unlock ends it re-applies the rules itself, without waiting for the
  relock alarm (Samsung can hold back a sleeping app's alarms). 2.9.3: during a Settings unlock the
  countdown notification names anything expected that's off, since relocking then starts the
  lockdown, and *Lock now* asks first. 2.14.1: its main work never waits for another app or for
  Android's list of windows, so a frozen app in front, or a phone still busy starting, can't hold it up.
- **Restart on pinning.** If anything is pinned while Settings is locked, or something is still pinned
  when an unlock ends, the phone restarts. Pinning Settings is the usual way to beat
  accessibility-based blockers like StayFocused and AppLock. Pinning is also switched off at setup.
- **Device-admin tripwire (2.1).** Android lets no app keep another app's device admin on, so if a
  protected app's admin is switched off while Settings is locked, Settings Gate notes it on its main
  screen and restarts the phone. Changes made during a Settings unlock are accepted.
- **Running check (2.9, tick it per app).** An accessibility service that's switched on but no
  longer connected to Android (stopped, killed or disabled while asleep) is reconnected twice, then
  starts the lockdown after 3 minutes. It's offered in Admin options but not ticked by default. It reads Android's own list of connected services, so a service that stays
  connected while doing nothing (frozen, or stuck crashing) can still count as running.
- **Blocker status (2.9).** A screen on the main page, no password: each protected app's
  accessibility service running or not, its foreground services starting and stopping (needs usage
  access; information only, never a lockdown), and a log of what changed. 2.9.2: whether Settings
  Gate and each protected app are exempt from battery optimisation, with an *Exempt* button for each
  one that isn't (see *Battery exemptions* below), and a service that starts and stops over and over
  (Tasker does) gets one line per burst instead of flooding the log.
- **Diagnostics (2.9).** In Blocker status: *Save diagnostics report* writes one text file to
  Downloads, and *Diagnostics mode* adds a notification whose *Capture screen* button records the
  layout of whatever is on screen. Settings Gate also keeps its own log across restarts. Made for
  testing on a real phone; the report never contains the password.
- **Protected apps.** Your blockers can't be uninstalled, force-stopped, have data cleared or have
  their permissions revoked.
- **Expected permissions (2.5).** For each protected app you tick what must stay on: accessibility
  service, device admin, notification access, display over other apps, usage access, alarms &
  reminders, modify system settings, *not paused* (2.6: Focus mode, app timers, Pause app),
  *Battery: exempt from optimisation*, *Keeps its permissions when unused*, and runtime
  permissions (which Settings Gate grants and locks on itself). See *What Settings Gate can watch*
  below.
- **Tamper lockdown (2.2).** If anything expected stays off for 8 seconds while Settings is locked
  (2.6: an app update briefly looks like tampering), every other app is
  paused, calls and texts are blocked (emergency calls still work), and a call in progress is ended,
  until it's back on. It survives restarts, including a forced restart seconds after it starts
  (2.9.1: every app is paused again at each start).
- **Restore session (2.3).** During a lockdown, *Restore permissions* opens a session pinned by the
  device owner where only Settings, the protected apps and Digital Wellbeing can be used. It's how a
  lockdown ends without the password. The moment everything expected
  is back on, the lockdown ends and the phone restarts. No password needed; no time limit. Only they (and Android's own services) may switch on accessibility
  services while Settings is locked.
- **Reset protection (2.6, optional).** After a recovery-mode reset, only the Google accounts you name
  can set the phone up again.
- **App installs behind the password.** No new installs (Play Store included), sideloading,
  uninstalls or force stops until app installs are unlocked. 2.11: updates of apps already on the
  phone go through while locked (an option, on by default). Android can't tell an update from a new
  install, so a new app that appears while installs are locked is hidden at once (it can't be opened
  and isn't shown) until app installs are unlocked.
- **Daily limits (2.7).** Minutes per day for apps that aren't protected, like Family Link's app
  limits. When an app's time is used up it's paused until midnight, with a warning 5 minutes before.
  **Anyone can make limits stricter** (add one, or lower one) from the main screen; **raising or
  removing a limit needs the password**. 2.9.1: an app that ran out stays paused through a restart,
  even one straight after.
- **Blocked sites (2.10).** Like Family Link's site filter: **anyone can block a site, unblocking
  needs the password**. Settings Gate gives Chrome a managed block list (Chrome's `URLBlocklist`
  setting, the one company phone management uses), so a blocked site never loads: Chrome shows its
  own "blocked" page in the same tab. Only the device owner can change that list. While any site is
  blocked, every other browser is paused (Samsung Internet, and any browser installed later).
  2.11: the same sites are blocked in every other app too, by a DNS-only VPN that Settings Gate makes
  the always-on VPN, with VPN settings locked; there a blocked site just fails to load. Chrome stays
  an ordinary app, so lockdowns and daily limits can still pause it.
- **Photos and videos (2.12).** Per app, for apps that aren't protected: **anyone can block an app's
  access to your photos and videos; giving it back needs the password**. Settings Gate denies the
  app's photo and video permissions by device-owner policy, so Settings shows them greyed out and
  the app can't ask again. Android's photo picker needs no permission, so a blocked app can still
  open it and receive the photos you pick there (see *Limits*).
- **Photo picker paused while an app is open (2.13).** For the way around that: while a chosen app
  is on screen (split screen, pop-up view and picture-in-picture included), Settings Gate pauses
  Android's photo picker, so asking for a photo shows Android's "app paused" screen. As soon as
  another app comes forward the picker works again, for every app. The Files picker can be paused
  the same way (an option, off by default). Anyone can add an app or switch the option on; undoing
  either needs the password.
- **Video blocking (2.14, Android 11 and later).** Closes an app that plays video, whatever player it
  uses: a messaging app's own player, a browser, a gallery. You set a plan: it *starts in* so long,
  *lasts* so long, covers the apps you tick (or every app), allows so many seconds of video, then
  closes the app and keeps it closed for so many minutes. **Anyone can start a plan. Once saved it
  can only get stricter without the password**: start sooner, last longer, allow less video, close
  for longer, cover more apps. Loosening or cancelling needs the password. Starting sooner doesn't
  end it sooner. Notifications from a closed app still arrive. 2.14.1: while the phone rings or is in
  a call, a closed app can show its call screen; it's closed again afterwards.
- **Save and import settings (2.15).** Everything set in Settings Gate can be saved to a text file and
  imported again, after a factory reset or on another phone. **Anyone can save, open a file and see
  what it would change; importing needs the password.** Before that it lists every change, with the
  ones that make something looser marked first, and says whether the file is just as this Settings
  Gate saved it. See *Saving and importing settings* below.

The password unlocks **Settings** (the tamper checks, the date and default-apps rules and the paused
list) and **app installs and uninstalls** separately, each for 5–60 minutes. Both relock on a timer, with *Lock now*, and on every restart. Quick-panel toggles (Wi-Fi,
Bluetooth, airplane mode, flashlight and so on) keep working while locked.

## Family Link: pick one

**Family Link and Settings Gate can't both be active on the same phone.** Family Link's supervision
component makes itself the phone's *profile owner*, and Android allows a device owner or a profile
owner on the main user, never both:

- If Family Link is active, `dpm set-device-owner` fails with "the user already has a profile owner".
- If Settings Gate is the device owner first, Family Link can't become profile owner, so signing in a
  supervised account won't complete.

Stop supervision (from the parent's Family Link app) or remove the supervised account first. Signing in
afterwards with a normal Google account is fine.

## One-time setup (needs a computer)

Setup is one sitting at a computer, then a few minutes on the phone: about 30–45 minutes if you keep
the phone as it is, or 1–2 hours with a factory reset. The guide doc has the same steps with the
data-backup details.

### What the setup does, and why

- **Device owner.** Settings Gate works by being the phone's *device owner*: the one management app
  Android lets set phone-wide rules such as "no uninstalling" or "no safe mode". Companies set this
  while setting up a new phone; Android's other route, meant for testing, is a single `adb` command
  ([Android's device-owner test setup](https://source.android.com/docs/devices/admin/testing-setup)).
- **adb** (Android Debug Bridge) is Google's command-line tool for talking to a phone over USB
  ([Android's adb guide](https://developer.android.com/tools/adb)). It needs USB debugging switched on,
  and the phone asks you to approve each computer the first time.
- **No accounts.** Android accepts the device-owner command only on a phone with no accounts signed in.
  You sign them out for a few minutes; your files and apps stay.
- **Order.** Setting the password switches USB debugging off and keeps it off, so every computer step
  comes first.

### What you need

| Item | Where to get it | What it's for |
|---|---|---|
| A Windows PC (a Mac or Linux PC works too) and a USB data cable | The cable that came with the phone is safest; some cheap cables only charge | Running the one-time commands |
| SDK Platform-Tools | [Google's Platform-Tools page](https://developer.android.com/tools/releases/platform-tools) ([Windows zip](https://dl.google.com/android/repository/platform-tools-latest-windows.zip)) | A zip containing `adb.exe`; no installer, you unzip it |
| Samsung Android USB Driver for Windows | [Samsung Developers](https://developer.samsung.com/android-usb-driver) | Lets Windows reach a Galaxy phone over adb (not needed on a Mac or Linux) |
| Smart Switch for PC | [Samsung's Smart Switch guide](https://www.samsung.com/us/support/answer/ANS10002458/) | A backup before anything changes |
| `SettingsGate.apk` | This project | The app |
| The password holder | — | Types the password at the very end |

### Steps

1. **Back up the phone** with Smart Switch for PC. Back up WhatsApp chats and export authenticator
   codes too; the guide doc lists what Smart Switch does and doesn't keep.
2. **Stop Family Link supervision** (see *Family Link: pick one* above).
3. **Remove every account and extra profile.** The device-owner command refuses while any exists.
   - Settings › Accounts and backup › Manage accounts: tap each account › *Remove account*, including
     Google, Samsung and apps that add their own ([Samsung's steps](https://www.samsung.com/us/support/answer/ANS10002868/)).
     Removing an account from the phone doesn't delete it.
   - Delete **Secure Folder** after moving its files out ([Samsung](https://www.samsung.com/us/support/answer/ANS10001401)),
     and turn off **Dual Messenger**. Each counts as an extra Android user.
4. **Turn off Auto Blocker:** Settings › Security and privacy › Auto Blocker. It blocks commands sent
   over a USB cable, which is what adb does ([Samsung on Auto Blocker](https://www.samsung.com/us/support/answer/ANS10003636)).
5. **Get the computer ready.**
   1. Unzip Platform-Tools to `C:\platform-tools` (you should see `adb.exe` there) and copy
      `SettingsGate.apk` into the same folder.
   2. Install the Samsung USB driver with its defaults. Without it Windows may show the phone for file
      transfer while adb can't see it ([Android's USB driver page](https://developer.android.com/studio/run/oem-usb)).
   3. In File Explorer, open `C:\platform-tools`, click the address bar, type `powershell` and press
      Enter. A PowerShell window opens in that folder.
6. **Turn on USB debugging.** Settings › About phone › Software information › tap *Build number* seven
   times, entering your screen lock when asked ([Samsung's steps](https://www.samsung.com/us/support/answer/ANS00087642/)).
   Developer options appears at the bottom of Settings: open it and switch on *USB debugging*. Connect
   the cable.
7. **Run the commands one at a time.** PowerShell needs the `.\` prefix (on a Mac or Linux, `./adb`):

   ```
   .\adb devices
   .\adb shell dumpsys account
   .\adb install SettingsGate.apk
   .\adb shell dpm set-device-owner app.settingsgate/.AdminReceiver
   .\adb shell pm grant app.settingsgate android.permission.WRITE_SECURE_SETTINGS
   .\adb shell settings put system lock_to_app_enabled 0
   .\adb shell appops set app.settingsgate GET_USAGE_STATS allow
   .\adb shell dumpsys deviceidle whitelist +app.settingsgate
   .\adb shell dpm list-owners
   ```

   | Command | What it does | Expected |
   |---|---|---|
   | `adb devices` | Lists connected phones; the first run makes the phone ask *Allow USB debugging?* Tick *Always allow from this computer* and tap *Allow* | One line ending in `device` (not `unauthorized`) |
   | `dumpsys account` | Lists the accounts Android knows about | No accounts |
   | `adb install` | Installs Settings Gate. If Google Play Protect offers to scan it ([Google](https://support.google.com/android/answer/2812853)), that's fine | `Success` |
   | `dpm set-device-owner` | Makes Settings Gate the device owner (`.AdminReceiver` is the part of the app Android hands the role to) | `Success: Device owner set to package app.settingsgate` |
   | `pm grant` | Lets Settings Gate change secure settings, where Android keeps the list of switched-on accessibility services; that's how the watchdog switches itself and your blockers back on ([reference](https://developer.android.com/reference/android/Manifest.permission#WRITE_SECURE_SETTINGS)) | No output |
   | `settings put` | Turns app pinning off ([Samsung on pinning](https://www.samsung.com/us/support/answer/ANS10004865/)) | No output |
   | `appops set` | Optional: usage access, for Blocker status's foreground-service log and the diagnostics report | No output |
   | `dumpsys deviceidle whitelist` | Exempts Settings Gate from battery optimisation, so Samsung's Device care can't put it to sleep ([Android on battery exemptions](https://developer.android.com/training/monitoring-device-state/doze-standby)). Run it again with a blocker's package name for any blocker whose Battery page you can't set to Unrestricted: once the password is set, adb is cut off | `Added: app.settingsgate` |
   | `dpm list-owners` | Checks the result | `app.settingsgate` as Device Owner |

   Google now requires apps on certified phones to come from registered developers (live in Brazil,
   Indonesia, Singapore and Thailand since September 30, 2026; worldwide in 2027). Unregistered apps
   such as Settings Gate can still be installed with adb ([Android Developers Blog](https://developer.android.com/blog/posts/android-developer-verification-rolling-out-to-all-developers-on-play-console-and-android-developer-console)).
   Once the checks reach your country, an update opened on the phone itself may need Android's
   advanced flow, which has a 24-hour wait ([Google's steps](https://support.google.com/android/answer/17588095)).
8. **Sign back in** to Google, Samsung and your apps, and set your blocker apps up fully: accessibility
   service, device admin and special access on, Battery set to Unrestricted, and *Pause app activity if
   unused* off. Until a password is set, Settings Gate enforces nothing.
9. **Check the sleeping-app lists:** Settings › Battery › Background usage limits
   ([Samsung on sleeping apps](https://www.samsung.com/us/support/answer/ANS00088422/)). An app
   exempt from battery optimisation (step 7) isn't offered there at all. If Settings Gate is still
   offered, add it to *Never sleeping apps*. Do it before the password: those pages belong to Device
   care, which Settings Gate pauses while locked where Android allows it.
10. **Set the password.** Hand the phone to the password holder, who opens Settings Gate and taps *Set
    password*. Settings Gate starts enforcing its rules, the watchdog switches itself on and USB
    debugging turns off.
11. **Protect your blockers.** Admin options › *Protected apps*: one package name per line (the part
    after `id=` in a Play Store link), then *Save protected apps*, then check *Expected to stay on*.

To back out before the password: adb can't take the device-owner role away; only the app can give it up.
Set a password and use Admin options › *Remove device owner*, or factory reset.

Common errors:

| Message | Fix |
|---|---|
| `adb devices` lists nothing | Check the cable (data, not charge-only), the Samsung driver, USB debugging and Auto Blocker |
| `unauthorized` | Unlock the phone and tap *Allow*; unplug and replug if no prompt appears |
| "already some accounts on the device" | An account is still there; check `adb shell dumpsys account`. Right after a restart Android reports this until it has finished booting: wait a minute and retry |
| "already several users" | Secure Folder, Dual Messenger, or another user still exists |
| "already has a profile owner" | Family Link supervision or a work profile is still active |
| `adb install` refused | Auto Blocker is still on |

## Daily use

- **Settings:** works while locked. To switch off something a protected app is expected to keep, or
  to change the date, time or default apps, open Settings Gate, enter the password, pick 5/15/30/60
  minutes and tap *Unlock Settings*. Anything expected that's still off when Settings relocks starts
  the lockdown; to stop expecting it, untick it in Admin options. Since 2.9.3 the countdown
  notification names what's off ("Relocking will start the lockdown: …"), and *Lock now*, in the app
  or the notification, lists it and asks before locking. A box ticked in Admin options before its
  switch is on (a battery exemption, say) shows up there too.
- **Installing, updating or uninstalling apps:** enter the password and tap *Allow app installs and
  uninstalls*. Settings stays locked. Since 2.11, Play Store and Galaxy Store updates go through
  without it (Admin options › Protections: *Allow app updates*); a new app installed while locked is
  hidden, and comes back the next time app installs are unlocked (Blocker status logs both).
- **Blocker status:** on the main screen, no password. Shows whether each protected app's
  accessibility service is running, its foreground services, and whether it's exempt from battery
  optimisation, with a log. Without usage access it has a button to Settings › Usage access to grant
  it; if Settings Gate itself isn't exempt, a button asks Android to exempt it.
- **Battery exemptions (2.9.2):** being protected makes a blocker's Battery page show *Unrestricted*,
  greyed out. That's only what the page shows: the list Samsung's Device care checks may not have
  the app, so Device care can still offer it under *Sleeping apps*. To exempt one for real, unlock
  Settings, open Blocker status and tap its *Exempt* button: Settings Gate takes that app off its
  no-user-control list for up to 3 minutes (force stop and clear data stay blocked by the rules)
  and opens App info, where you pick Battery › *Unrestricted*; coming back puts it on the list again
  and says whether it worked. If the app's device admin still greys the page out, Blocker status
  offers to switch the admin off and then back on (relocking with it still off starts the
  lockdown). Once an app is exempt, *Battery: exempt* is ticked for it automatically, so losing the
  exemption while locked starts the lockdown. Saving a new protected app that isn't exempt shows a
  reminder. Without the helper, the route is adb: in Admin options › Rules switch off *No USB
  debugging*, run `adb shell dumpsys deviceidle whitelist +<package>` for each app, then switch the
  rule back on; the exemption survives restarts. Settings Gate can't exempt other apps by itself:
  Android keeps that for the phone's built-in device-management role.
- **Diagnostics:** Blocker status › *Save diagnostics report* saves
  `Download/SettingsGate-diagnostics-<date>.txt` and offers to share it. It holds:
  - device and One UI build;
  - Settings Gate's state and the rules Android is enforcing;
  - accessibility: switched on vs actually running;
  - each protected app in detail (version, installer, app-op modes, battery, every watched item);
  - 24 hours of the protected apps' usage events;
  - Samsung Device care's and Digital Wellbeing's activities and providers;
  - daily limits, the Blocker status log, the screen captures, and Settings Gate's own log (kept
    across restarts, with a state line every 10 minutes);
  - 2.12.1: which app answers when an app asks for a photo (the photo picker, *Get content* and
    the Files picker);
  - 2.12.1: while Diagnostics mode is on, the site filter's latest 400 lookups, each with the app
    that sent it and whether it was blocked. That shows which server names an app uses (to find
    out what to block). It's kept in memory only, and the site filter runs only while a site is
    blocked;
  - 2.14: the video blocking plan and its latest readings (how much of the app's window was moving,
    whether media sound was playing, seconds counted). Screenshots are compared and dropped, never
    saved.

  *Diagnostics mode* adds a notification: open any screen, pull the notification down and tap
  *Capture screen*. Since 2.14 a capture includes the internal names of the items on screen.
- **Blocked sites:** *Blocked sites (add only)* on the main screen. Type a site (`example.com`, or a
  full address: it's trimmed to the site) and tap *Block*. A site covers its subdomains (`www.`,
  `m.`); a path (`youtube.com/shorts`) blocks just that part. 2.14.1: capitals in a path count
  (`youtube.com/@SomeName`; the lower-case spelling is blocked along with it), and for a link to one
  page (`youtube.com/watch?v=…`) it asks whether to block *only this page* or *every page* there.
  Paths with capitals saved before 2.14.1 lost them: add those again. Unblocking is in Admin options ›
  *Blocked sites (any change)*. A tab that already shows the site keeps it until it's reloaded.
- **Photos and videos:** *Photos and videos (block only)* on the main screen lists your apps. Each
  has *Block photos and videos* (apps that ask for that access) and *Pause the photo picker while
  it's open*; at the top, *Also pause the Files picker while those apps are open*. Tick what you
  want and tap *Save*; it applies at once, and the ticked boxes stay ticked and greyed out. Admin
  options › *Photos and videos (any change)* can untick them. Unblocking hands the permission back
  to the app's own choice (it still has to ask again).
- **Video blocking:** *Video blocking (start or make stricter)* on the main screen.
  - *Starts in* and *Lasts* take minutes, or `2h`, `1d 6h`, up to 30 days. *Video allowed* is in
    seconds (5 or more; 10 to begin with), *keep that app closed for* in minutes (0 just closes it).
  - Tick the apps, or *Every app* (ones installed later too; games only if ticked). Map apps aren't
    offered, because a moving map with music playing looks like a video and closing one would end
    navigation. Protected apps, the phone and the home screen aren't offered either.
  - *Save* shows when it will run from and until, and what needs the password, before it starts.
  - While it runs, an app that has played video for the allowed time is closed with a message saying
    until when, and closed again each time it's opened before then. A floating (picture-in-picture)
    video is ended too.
  - The time runs on the phone's own timer: changing the clock doesn't end a plan early, and it
    carries on after a restart.
- **Daily limits:** *Daily limits (make stricter)* on the main screen lists your apps with today's time.
  Type minutes per day next to an app (0 blocks it) and tap *Save limits*. Without the password you can
  only add a limit or lower one; anything else stays as it was. With the password, Admin options ›
  *Daily limits (any change)* can raise or remove them too.
- A notification counts down and has a *Lock now* button, which locks both.

## Saving and importing settings

*Save or import settings* on the main screen (2.15).

**Saving.** *Save settings to a file* writes `Download/SettingsGate-settings-<date>.txt` and offers to
share it. A factory reset wipes Downloads, so keep a copy off the phone. It's plain text: anyone who has
it can read your blocked sites, limits and protected apps.

| In the file | Not in the file |
|---|---|
| Protected apps and what each is expected to keep | The password, in any form (a hash could be guessed at on a computer) |
| The list paused while Settings is locked | Reset protection: a wrong Google account there could lock the phone for good, so it's typed again |
| Protections and rules, on or off | Android's own permissions: accessibility, display over other apps, battery exemptions and the rest have to be given again |
| Daily limits | Today's used time |
| Blocked sites | Unlocks, lockdowns and the logs |
| Photos and videos, photo and Files picker | The apps themselves and their own settings |
| Video blocking, with a running plan's end | Device owner and the adb commands from setup |

**Importing.** *Open a settings file* shows what would change on this phone:

- ⚠ lines come first: anything that gets looser, and newly protected apps (a protected app works during a
  lockdown and can't have a daily limit). They're always all listed.
- Whether the file was changed. Each file is sealed with a key that never leaves the phone. *Unchanged
  since* means exactly that. On a phone that was reset the old key is gone, so it can only say the
  file comes from elsewhere: then read the list, not only the ⚠ lines.
- *Keep whatever is stricter on the phone now* only adds from the file. Without it the phone ends up as
  the file says.
- *Don't expect what's off right now*, ticked: an expected permission that's off would start the
  lockdown once Settings is locked. Switch it on, then open the file again to have it expected.

Then the password holder types the password and taps *Import these settings*. Wrong passwords count
towards the lockout, as everywhere else. If something on the phone changed after the list was shown,
it's shown again first. All settings are written at once, so a restart halfway leaves the old ones or
the new ones, never a mix.

Good to know:

- An app that isn't installed isn't protected by an import: it would start a lockdown as soon as it was
  installed without its permissions. Install and set up your blockers first. Limits and blocks for
  apps that aren't there are kept and count once they are.
- A video plan that's waiting or running can get stricter by an import, never end sooner. A plan in the
  file that's already over only brings its settings for next time.
- A section you delete from the file is left as it is on the phone; an empty one is emptied there.
  Editing breaks the seal, so the import says so.
- Nothing can be imported during a lockdown.
- A file from a newer Settings Gate with a newer format is refused.

**After a factory reset:** do steps 1–10 of the one-time setup above (accounts back in, blockers
installed and given their permissions, password set). Then import the file instead of step 11.

## Admin options (password)

- **Daily limits (any change).** The same list, where limits can also be raised or removed.
- **Blocked sites (any change).** The same list, with an *Unblock* button per site.
- **Photos and videos (any change).** The same list, where boxes can also be unticked.
- **Video blocking (any change).** The same screen, where a plan can also be loosened, shortened or
  cancelled.
- **Protected apps.** One package name per line. A newly protected app starts with everything it has
  on now expected, plus not paused, unrestricted battery and keeping permissions when unused.
- **Expected to stay on.** A tick box per item for each protected app, showing whether it's on now.
  Saving while Settings is locked with a ticked item off asks first, since that starts a lockdown.
- **Paused while Settings is locked** (paused where Android allows it, never closed). Default: `com.android.settings`,
  `com.android.settings.intelligence`, `com.google.android.settings.intelligence`,
  `com.samsung.android.lool`, `com.samsung.android.app.routines`, `com.google.android.apps.wellbeing`,
  `com.samsung.android.forest`. Packages that aren't installed are ignored. Android 15 and later refuse to
  pause Settings itself, so it stays usable; on Android 14 and older it's paused too (remove it from
  the list to keep it usable). Settings search is paused where it's a separate app. Updating from 2.5 adds the two Digital Wellbeing
  packages to a saved list once.
- **Reset protection.** Google account IDs, one per line; empty switches it off. To find an ID, the
  password holder opens Google's [People API `people.get` page](https://developers.google.com/people/api/rest/v1/people/get),
  uses *Try this method* with `resourceName` = `people/me` and `personFields` = `names`, signs in, and
  copies the digits after `people/` in the answer. Before switching it on, make sure **OEM unlocking**
  in Developer options is off: Google notes that reset protection does nothing while it's on. A new
  account can take up to 72 hours to count. If every named account is lost, a recovery-mode reset leaves
  the phone stuck at setup until the manufacturer unlocks it.
- **Protections** (all on): watchdog; restart on pinning; accessibility allow-list;
  device-admin tripwire; tamper lockdown; app updates while installs are locked (2.11).
- **Rules** (all on, each can be switched off):

| Rule | Lifted while |
|---|---|
| No USB debugging or Developer options | never |
| No safe mode (it would switch off accessibility apps) | never |
| No factory reset from Settings | never |
| No new users or guests | never |
| No work profiles or Secure Folder | never |
| No app clones (Android 14+) | never |
| No Private space (Android 15+) | never |
| No installing apps, Play Store included (with app updates allowed, the rule itself is lifted and new apps are hidden instead) | app installs unlocked |
| No sideloading APKs | app installs unlocked |
| No uninstalling apps | app installs unlocked |
| No force stop, disable or clear data | app installs unlocked |
| No changing date, time or time zone | Settings unlocked |
| No changing default apps (Android 14+) | Settings unlocked |

- **Change password**, **Remove device owner**.

Settings Gate also stops itself from being force-stopped, having its data cleared, or being uninstalled.

## What Settings Gate can watch

For each protected app, Admin options offers only what the app declares or asks for. If one goes off
while Settings is locked, the lockdown starts (after 8 seconds).

| Item | Offered when | Also |
|---|---|---|
| Accessibility service | the app has one | switched straight back on |
| Running (2.9, unticked by default): the service is connected to Android, not stopped or disabled | the app has an accessibility service | reconnected at 30 s and 100 s; the lockdown starts at 3 minutes, not 8 seconds |
| Device admin | the app has one | the phone restarts first; it can't be switched back on for the app |
| Notification access | the app has a notification listener | |
| Display over other apps | the app asks for it | |
| Usage access | the app asks for it | |
| Alarms & reminders | the app asks for it | |
| Modify system settings | the app asks for it | |
| Not paused (Focus mode, app timers, Pause app) | always | Android refuses to pause a protected app |
| Battery: exempt from optimisation | always | a protected app's Battery page shows *Unrestricted*, greyed out, whether or not it's on Android's exemption list; Samsung can still put it to sleep if it isn't, so Settings Gate reads the list. Ticked automatically once the app is exempt (2.9.2); Settings Gate's own exemption is an item too |
| Keeps its permissions when unused (*Remove permissions if unused* off) | always | on Android 13 and later Android switches this off for every app on a phone with a device owner, so it always counts as on (2.9.2) |
| Each runtime permission it holds (notifications, location, …) | always | locked on: the switch is greyed out |

Uninstalling, archiving, force stop, clearing data and disabling are refused outright.

Not visible to Settings Gate, so not watched:

- The app's notification settings and categories. Only the app itself can read them.
- Samsung's *Sleeping apps* and *Deep sleeping apps* lists. They're in Device care, which is on the
  paused list, so they can't be edited while locked if Android lets Settings Gate pause it. On the
  S24 FE (December 9), *Deep sleeping apps* didn't offer any of the blockers, and *Sleeping apps*
  offered only the ones not exempt from battery optimisation (Blocksets, Locked Launcher, Pop-up
  Closer, Recents Menu Guard, and Settings Gate itself). Pop-up Closer and Recents Menu Guard kept
  working in *Sleeping apps*: both act on accessibility events, which sleeping doesn't hold back. If
  sleep ever stops a blocker's accessibility service, *Running* catches the effect.
- Whether a foreground service is running is logged in *Blocker status* (with usage access) but
  never starts a lockdown.
- Per-app mobile-data and background-data limits.

## How the password is stored

- Never stored. Only a random 16-byte salt and a PBKDF2-HMAC-SHA256 hash are kept. The iteration count
  is calibrated so one check takes about 0.8 s on the phone (minimum 200,000).
- Kept in the app's private storage, excluded from cloud backup and device-to-device transfer. Reading it
  needs root, and with USB debugging blocked there's no adb route either.
- The password screens block screenshots and screen recording, and tell the keyboard not to learn
  what's typed.
- After 5 wrong attempts in a row there's a 1-minute lockout; each further wrong attempt doubles it
  (2, 4, 8 … minutes, capped at 60).
- If the password is lost, the only way back into Settings is a factory reset from recovery mode.

## Limits

- **Recovery-mode factory reset** (power + volume keys at boot) can't be blocked by any app. It wipes
  the phone, which removes Settings Gate. With reset protection on, the wiped phone can only be set up
  again with a named account. That part is untested: the emulators have no reset-protection storage.
- **Pausing apps.** In the tests Android refused to pause any app while app installs were locked (the
  app rules forbid it), and never paused a protected app at all ("protected package"). Protecting an app
  that was already paused unpaused it. So *not paused* is a backstop. Digital Wellbeing's Focus mode and
  app timers likely pause nothing while app installs are locked; daily limits replace them.
- **Archiving** (Android 15+, removes an app's code but keeps its data) was refused for the protected
  blocker because *Pause app activity if unused* is off, which is already expected.
- **Daily limits count screen time only.** Time counts while an app has a window on screen and the
  phone is unlocked, sampled by the watchdog every 3 seconds (split screen, pop-up view and
  picture-in-picture count). Audio playing with the screen off doesn't count. The home screen app,
  the phone app, protected apps and apps on the paused list can't be limited (Chrome isn't a
  protected app, so it can be). Moving the clock or
  time zone back doesn't start a new day early. An app Android won't pause is closed by the watchdog
  instead. Android keeps a new pause in memory for a few seconds before saving it, so since 2.9.1
  Settings Gate saves the day's usage the moment an app runs out and checks after every start, and
  every minute, that apps out of time are still paused. The same delay works the other way: since
  2.9.2 an app unpaused just before a restart (a finished restore session restarts the phone at
  once) is unpaused again after it, and the restart waits a few seconds for a fresh unpause to be saved.
- **Settings Gate doesn't keep Settings closed** (2.8). Something switched off in Settings stays off
  until someone puts it back; Settings Gate answers with the lockdown, it doesn't undo the change
  (accessibility services are the exception).
- **Other apps' device admin can't be locked on** (Android removed that in 7.0). Settings Gate blocks
  uninstalling, force-stopping and clearing protected apps itself, and restarts the phone if a
  protected admin goes off while locked. It can't switch a blocker's admin back on.
- **Pinning can't be forbidden outright**; Android gives device owners no switch for it. It's turned off
  at setup and answered with a restart.
- **Special access** (display over other apps, usage access, notification access) is held in app-ops,
  which a device owner can't lock on, so switching it off starts the lockdown instead.
- **During a Settings unlock nothing is punished.** Protected apps' accessibility services are still
  switched back on, and the always-on rules still apply.
- **Photos and videos: the permissions only.** Settings Gate denies `READ_MEDIA_IMAGES`,
  `READ_MEDIA_VIDEO`, Android 14's "selected photos" permission, and the older storage permissions
  (for apps built for Android 12 and earlier these also cover music and other files). Not covered:
  Android's photo picker and the Files picker, which need no permission and hand over only what you
  pick; photos and videos the app took or saved itself; and anything you share to it. An app with
  *All files access* could read everything, so a blocked app that has it is paused until it's
  switched off. Protected apps can't be blocked: their permissions are locked on.
- **Photo picker pause: while the app is on screen.** The pause starts when the chosen app's window
  appears and ends when another app's does, so with Maps navigating in picture-in-picture or split
  screen, no app can open the photo picker until Maps is closed. The photo picker lives in its own
  package on Android 16 and 17 (`com.google.android.photopicker`) and inside the media storage
  module on 15; in the tests pausing either left media storage working. A picker that opened
  before the pause took hold is closed with Back. Not covered: Android 14+'s embedded picker, which
  draws inside the app's own screen (likely served by the same package, untested), and pickers an
  app builds itself, which need the photo permission that *Block photos and videos* removes.
- **Video blocking works by watching the screen.** Android tells no app that another one is playing a
  video. While a plan runs and a covered app is open, the watchdog compares small screenshots every
  1.5 seconds (3 when nothing moves) and checks whether media sound is playing. So:
  - *It takes sustained movement.* With sound, about 5% of the app's window has to keep changing, or
    a smaller spot (a clip in a chat bubble) that changes again and again. Without sound it's 10%.
    Small silent videos slip through, and so do ones that hardly move.
  - *It can be wrong the other way.* Music from another app plus something that keeps moving (an
    animated sticker, a GIF) can count as a video. Scrolling, turning pages, calls and a still page
    with music don't.
  - *Copy-protected video* (Netflix and the like) is black in screenshots, so it isn't noticed; use a
    daily limit for those apps.
  - *It counts seconds of video, not one long stretch.* The count starts over after 30 seconds
    without any, so short bursts far enough apart are allowed.
  - *It can't tell whose video it is*: your own clip and one a friend sent look the same. It also
    can't close only the player, so the whole app closes, chats included.
  - The app closes a few seconds late: movement has to be seen three times first.
- **Blocked sites: Chrome by address, other apps by name.** Apps that show web pages inside
  themselves (Android's WebView) ignore Chrome's list ([Google](https://support.google.com/chrome/a/answer/9942583)),
  so since 2.11 the VPN answers "no such site" when any app looks up a blocked site or its
  subdomains. It sees names only, so a path entry (`youtube.com/shorts`) is Chrome's alone. While a
  site is blocked: no other VPN app can be used, Private DNS is held at *Automatic* (a fixed Private
  DNS server would answer outside the filter), and an app with its own built-in DNS service could
  get past the VPN. Proxies such as Google Translate's page proxy (`translate.goog`) can show a
  blocked site from another address, so add those too if needed. A browser on the protected-apps
  list can't be paused. If Chrome is closed when a page is blocked, the first page it opens next can
  still be that one (probably because Chrome reads its list a moment after it starts). From then on
  it's blocked. Whole sites aren't affected, since the VPN blocks those by name.
- **Checked by hand on one Galaxy phone only** (S24 FE, One UI 8.5). The automated tests run on
  Google's Android 15, 16 and 17 emulators.

## Updating the app

Updates must be signed with the same key (`settingsgate-release.jks` in the signing-key zip). Unlock
Settings and app installs, open the new APK, install it over the old one, then *Lock now*.

Anyone with the signing key could build a version without the password check. **Give the key to the
password holder, or delete it** if you never plan to update.

## Removing it

Save your settings first if you might set it up again (see *Saving and importing settings*).
Admin options › **Remove device owner**. That unlocks everything, clears the rules, unpauses every app,
shows hidden ones, takes the site filter's VPN away, switches the watchdog off and gives up device
ownership. (Until 2.14.1 other browsers stayed paused and the VPN stayed on.) Then uninstall
Settings Gate like any other app.

## Building from source

Open the folder in Android Studio, or run `./gradlew assembleRelease` with a `keystore.properties` next
to `settings.gradle`:

```
storeFile=settingsgate-release.jks
storePassword=...
keyAlias=settingsgate
keyPassword=...
```

Package: `app.settingsgate` (v2.15.0) · min Android 10 (API 29) · target API 35 · no third-party libraries.

## Tests

GitHub Actions (`.github/workflows/settings-gate.yml`, on `main` and the `settings-gate` branch) builds the
release APK with a throwaway CI signing key, runs the unit tests (PBKDF2 against RFC 7914 vectors), then
runs `ci/e2e.sh` on Android 15, 16 and 17 emulators. `testapp/` builds two stand-ins: a "blocker" with an
accessibility service and a device admin, and a "sideload" APK, plus three plain apps (SG limit A, B
and C) to put daily limits on and a stand-in browser for the blocked-sites checks; the plain apps also
have a video player of their own (2.14). The tests drive the screen the way a user would. A run
started by hand can name just the suites it wants.

**How the tests are run (changed in 2.14.1 and 2.15).** Up to 2.14.0 there were 83 runs: 740 emulator jobs, about
270 emulator hours. Going back over them showed what they had missed and wasted:

| What the history showed | What changed |
|---|---|
| No run was ever green: the stock Wi-Fi tile fails on Android 17 every time, so a red run said nothing. | Failures that are understood are listed in `ci/known-failures.txt` and shown as KNOWN. Anything else turns the run red. |
| 34 jobs made up 768 of the 1,229 failed checks. Most had failed a setup step and then ran on for 12.8 hours in all. | A suite stops at a failed setup step. It also waits for the emulator to calm down first: just after a start, Google's own apps can hang and put a box over the screen. |
| A page that didn't open because a tap missed went unnoticed: the next taps went nowhere, and the check blamed Settings Gate. | Every page is opened by one helper that makes sure it's there, and tries again if not. |
| 79 of 310 checks had never failed once, and nobody had checked that they could. The first-password lockdown went unnoticed from 2.2 to 2.13 because tests started from a lockdown that was already on. | A run can build an older version of the app and test it with today's tests (`app_ref`), so a new check is first seen failing on the version with the bug. Lockdown checks first make sure none is on. |
| All 16 bugs fixed in 2.14.1 sat between features: the order of setup steps, a restart in the middle of something, turning the phone, a frozen app, two windows, removal. No suite looked there. | A new suite, `ci/seams.sh`, does only that. |
| Problems outside what a check looks at went unseen. | Every suite ends with a health check: no crash or hang of Settings Gate, no app left paused that no rule claims, and nothing dropped from the expected list. |
| 45.8 hours went on testing code on `main` that had just been tested on the branch, and 6.9 on README changes. | A full pass leaves a mark for that exact code; a run that finds the mark skips the emulators. READMEs don't count as code. |
| A check can pass for the wrong reason (2.15). The first fix for fields behind the keyboard did nothing, and put the first lines of every screen back behind the title bar. The new check called the field "in view", because Android lists a field that's behind the keyboard too. The full pass caught it. | The check asks Android where the keyboard is and compares. It was then seen failing on 2.14.1 and on that first fix, and passing only on the real one. |
| Typing mistakes in scripts and run settings cost whole runs. | Scripts and settings are checked before anything is built. |

Results for 2.15.0 (December 31, 2026), from the last full run on Android 15, 16 and 17: the main suite
(twice on 17), plus the settings-file, seams, video, extended, upgrade and adb cut-off suites.
One check needed a second try on 17: a DNS answer too big for one packet, which is asked of the real
internet, timed out once.

**Main suite (90 checks):**

- Android 15 and 16 passed every check.
- Android 17 passed every check in both runs except the stock Wi-Fi tile (KNOWN), which disconnects instead of switching Wi-Fi off.
- What they cover:
  - Settings opens and stays open while locked; switching display over other apps off with Settings' own switch started the lockdown.
  - Notification access, alarms and modify system settings switched off each started the lockdown.
  - A Settings unlock allowed changes; relocking with one still off started the lockdown; a restart ended the unlock.
  - With display over other apps off during the unlock, the countdown notification read "Relocking will start the lockdown: SG test blocker (Display over other apps)", and *Lock now* asked first; *Not now* kept Settings unlocked.
  - Pinning Settings restarted the phone.
  - 2.11: with installs locked, a new app installed from adb was hidden within about a second, and shown again once app installs were unlocked; an update to an app already on the phone went through and the app stayed visible; sideloading from the file manager stayed blocked; uninstalling was refused.
  - Both install rules switched off in Admin options allowed an APK to install with everything else locked.
  - Battery exemption removed while locked: lockdown. The blocker's own *Remove permissions if unused* switched on: no lockdown, since Android keeps it off for every app on a device-owner phone.

**Upgrade from 2.5 to 2.15.0, in place on a set-up phone:** all 36 checks on 15, 16 and 17, including
the installing rule lifted for updates afterwards, with sideloading still blocked, and the
screenshot permission video blocking needs, there right after the update. The older version's settings
could be saved to a file and read back in full.

**adb cut-off on 17:** setting the password cut adb off.

**Settings-file suite (new in 2.15, all passed on 15, 16 and 17).** Files are picked in Android's own
file picker. What the phone ends up with is compared with the file by a script that shares no code with
the app.

| Check | Result |
|---|---|
| Saving, no password | The file in Downloads held every setting. The password, its hash and the seal's key weren't in it. |
| Opened straight back | "Unchanged since", nothing to change. |
| A site and a lower limit added, then the older file opened | Both were marked ⚠ as getting looser. Nothing changed without a password or with a wrong one (which counted as a wrong attempt); with the right one the file's settings were back. |
| A file with something in every part, edited by hand | Everything arrived and was in force: an app paused for its limit, a rule lifted, photo access denied, the site filter on, video blocking running. An app that isn't installed and two nonsense lines were named and left out. |
| Changed, from elsewhere, cut short | Each was called what it is. |
| Newer format, random bytes, an empty file, another text, 3 MB | Refused with a reason; nothing changed. |
| *Keep whatever is stricter* | 8 looser changes without it, none with it; only the new limit and site were added. |
| Expected in the file, off on the phone | Named and left out by default, no lockdown. With the box unticked the lockdown started. |
| During a lockdown | The import button did nothing. |
| Phone turned sideways | The open file, the list and the ticked box were still there. |
| Settings Gate killed right after the settings were written | All of the file's settings were there, and in force as soon as it was back. |
| Killed just after the button was pressed | The old settings or the new ones in full, never a mix. |
| Device owner removed and set up again from scratch | One import brought every setting back into force, with the running video plan's end as before; the blocker was guarded again. |
| Every screen's place | Between the title bar and the bottom bar, first line below the title bar. |
| A text field low on the screen, keyboard up | Ends above the keyboard in *Daily limits*, Admin options and the import screen. On 2.14.1 it was out of sight on Android 16 and 17. (The Android 15 emulator shows only a thin strip of keyboard, so it can't tell.) |

**Seams suite (new in 2.14.1).** A review of the code had turned up 16 likely bugs. Each check below first ran
against 2.14.0, where it failed on Android 15, 16 and 17, and then against 2.14.1, where all 38 of the
suite's checks passed on all three:

| Check | 2.14.0 | 2.14.1 |
|---|---|---|
| Protected apps saved after Settings Gate was exempted from battery optimisation; exemption then removed | its own battery check had been dropped, so no lockdown | lockdown |
| *Release anyway*, with a second permission switched off after the question came up | the second one was dropped from the expected list too, without a word | only the listed one is given up; the other starts the lockdown again |
| Restore session: one item comes back as another goes off | the button still named the first | the button names the one that's off |
| A blocker's service that crashed four times in a row | reconnected, and switched on again in the middle of that | one reconnect, running again after 9–13 s |
| A limit raised after its 5-minute warning | no second warning | warned again |
| Phone turned sideways on the password versions of *Daily limits*, *Blocked sites*, *Photos and videos* and *Video blocking* | all four closed | all four stay open |
| A video with a small second window of the same app over it | not closed within 40 s | closed after 9–10 s |
| A closed app showing a chat bubble from the background | Back was pressed in the app in front | the app in front stays open |
| A closed app's call screen | closed | stays open; closed again after hanging up |
| A frozen app in front while a blocker's service is switched off | back on after 17–19 s | back on after 0.05–0.7 s |
| `www.example.com/Some/Page` blocked | opened | blocked |
| `www.example.com/watch?v=AbC` blocked as one page | every `/watch` page was blocked | only that one is |
| Settings Gate killed while releasing a lockdown | 90 s later apps still paused and calls still blocked | finished as soon as it's back |
| A DNS answer too big for one packet, through the site filter | timed out after 10 s | 1,018 bytes came through |
| *Remove device owner* with a site blocked and a new app hidden | other browser still paused, VPN still on | nothing left behind |

2.15 added a 39th check: the watchdog closed 50 times while the notification shade opens and closes. The
old code crashed once in 50 on Android 15 and 17; the new code never did.

One bug could be shown only in part: a restore session could drop an item that went off in the instant it
finished. The same code did it with *Release anyway* (second row), but three finishes per run with a
permission switching on and off several times a second never hit that instant.

The suite also found one nobody had listed. Right after the watchdog connects, Android can take up to 5
seconds to list the windows on screen, and the watchdog asked twice on its main thread: on a busy
emulator it hung for 10 seconds, and Android reported it as not responding. It now waits on a thread of its own.

**Video blocking (2.14, all passed on 15, 16 and 17), 10 seconds of video allowed unless noted:**

| Check | Result |
|---|---|
| A video with sound in an app's own player | Closed 11–13 s after it opened. Opened again within its minute: closed at once. After the minute: stayed open. |
| Other kinds of video | A silent full-screen one was closed after 11–13 s, one in a fifth of the page after 11–12 s; a floating one was ended after 10–14 s. |
| What isn't a video (all stayed open) | A still page for 40 s; a still page with another app's music for 35 s; a page changing every 5 s for 50 s with music on; scrolling a list for 25 s with music on. |
| Apps that aren't ticked | One played a video for 25 s. With *Every app* on, the same app was closed after 10 s (8 s allowed). |
| No loosening without the password | Ending sooner, more allowed video and a shorter close were refused, and the ticked box was greyed out. More time and less allowed video were saved. |
| Clock moved 6 hours ahead, past the end | Still on, with the same time left; a video was closed after 8–9 s (6 s allowed). |
| Restart | Still on, with the time left carried on; the app that was closed before it was still closed. |
| Starting sooner | A plan 30 minutes away was cut to 0: on at once, and it still ended at its original time. |
| With the password | Shortened, loosened and cancelled; a video then played on. |
| Battery | Settings Gate used 420–490 ms of processor time per 30 s while watching an open covered app, and 30–50 ms on the home screen. |

Real apps, with *Every app* on and 8 seconds of video allowed (what they look like changes with every
update, so these are information, not checks):

| App | Result |
|---|---|
| Google Messages | An emulator can't receive picture messages, so one with a video in it was put into the phone's message store. On 16 the 10-second clip opened Messages' full-screen player, and Messages was closed after about 8 s. On 15 Messages played it inside the chat bubble: closed too, about 2 s later than in a full-screen player. Opening Messages again within its minute closed it at once; after that, the chat with the video's still picture stayed open. On 17 this run's Messages never showed the clip; an earlier build of 2.14 closed its full-screen player with 10 s allowed. |
| Google Photos | A video opened from the gallery: closed after 9–11 s on all three. |
| Chrome | A silent video in a web page: closed after 11–13 s on all three. |

**Extended tests (15, 16 and 17):**

| Area | Result |
|---|---|
| Tampering on the blocker's Settings pages, at a person's pace | Usage access switched off: lockdown. Battery and "Manage app if unused": nothing to switch, Android greys both out for a protected app. Display over other apps, accessibility and device admin: the learned taps didn't work from adb (the main suite covers those). |
| Running (ticked by hand) | Ticked and saved in Admin options. Stopping the blocker's service made Android switch it off in Settings itself, so the ordinary lockdown started within seconds; Blocker status showed it, and the restore session ended it. |
| Blocker switched on but not running | Found by the tests, not staged: after the accessibility tamper tests, Android's own accessibility dump listed the blocker's service as switched on but not bound (not binding, not crashed). This is what *Running* is for. Reconnecting it fixed it in one run and not in another, which is why Running isn't ticked by default. |
| Foreground-service log | The blocker's foreground service starting and stopping showed in Blocker status; no lockdown. 2.9.2: six quick starts and stops folded into one line ("started 6 times since …"). |
| Battery exemptions (2.9.2) | Blocker status showed the blocker exempt and Settings Gate's own state. During a Settings unlock the blocker's *Exempt* button opened its App info with the Battery page unlocked, and picking *Unrestricted* exempted it; coming back put the blocker on the no-user-control list again. Exempting Settings Gate ticked its battery item by itself; removing that exemption while locked started the lockdown; putting it back released it. The exemption survived a restart. |
| Diagnostics | The report (about 200–250 KB) had every section; the notification's *Capture screen* recorded the Accessibility page's views; the password wasn't in it. The usage events in it include Android's standby-bucket changes for each protected app, which may show Samsung's sleeping on the S24 FE. |
| Restore session buttons | Each opened its page inside the pinned session; once everything was back on, the lockdown ended and the phone restarted, with every app unpaused after it (fixed in 2.9.2, below). |
| Restart straight after a lockdown | The emulator restarted within a second of the lockdown starting; every app was paused again after the restart. |
| Pausing a protected app | Android refused ("protected package") even with app installs unlocked. |
| Idle CPU (no video plan) | 0.12–0.20% with the screen on (75–120 ms per minute), 75–110 ms per minute with it off |

**Photos and videos (2.12, extended tests, all passed on 15, 16 and 17):**

| Check | Result |
|---|---|
| Block without the password | SG limit C had its photo permission allowed; ticking it on the main screen's *Photos and videos* list denied it by policy (`granted=false`, `POLICY_FIXED`). |
| Granted past the policy | adb's shell can still grant it (a set-up phone has adb off); Settings Gate denied it again 7 s later. |
| No undo without the password | The ticked box was greyed out. |
| Give access back with the password | The policy was cleared and allowing the permission worked again. |

**Photo picker paused while an app is open (2.13, all passed on 15, 16 and 17):**

| Check | Result |
|---|---|
| Paused while the app is open | With the test's stand-in app ticked and in front, the photo picker's package was paused, and the app asking for a photo got Android's "blocked by your admin" screen. |
| Released when it leaves | With the home screen in front the picker was released, and another app opened it. |
| No undo without the password | The ticked box was greyed out. |
| Files picker option | With it on, asking for a document from the ticked app was blocked too. |
| Undo with the password | Both unticked; the app opened the photo picker again. |

**Diagnostics additions (2.12.1, all passed on 15, 16 and 17):** with a site blocked and
Diagnostics mode on, the report listed `com.android.shell  www.example.com  blocked` for a lookup
made from adb's shell, so the site filter can tell which app sent each lookup. The report's pickers
section named the same photo picker Android does.

**Photo picker probe (2.12.1, information only).** An app asked for a photo three ways, before and
while the photo picker's package was paused:

| | Android 15 | Android 16 | Android 17 |
|---|---|---|---|
| Photo picker (`PICK_IMAGES`) | inside the media storage module (`com.google.android.providers.media.module`) | its own package, `com.google.android.photopicker` | `com.google.android.photopicker` |
| *Get content* for images | the photo picker | the photo picker | the Files picker, which can hand on to the photo picker |
| Files picker (`OPEN_DOCUMENT`) | `com.google.android.documentsui` | the same | the same |
| Photo picker's package paused | the picker and *Get content* showed Android's "app paused" screen; the Files picker still opened | the same | the same |
| Media storage while paused | still answered, and indexed a new file | the same | the same |

**Blocked sites (2.10 and 2.11, extended tests, all passed on 15, 16 and 17):**

| Check | Result |
|---|---|
| Add without the password | `https://www.example.com/` typed in was listed as example.com, with no *Unblock* button. |
| Other browsers | A second browser (the test's stand-in) was paused as soon as a site was blocked. |
| Chrome | Already running, it showed its own blocked page for www.example.com/page in the same tab; example.org still opened. |
| Site filter (VPN) | Always-on VPN set, with VPN settings locked. For other apps www.example.com didn't resolve ("unknown host") while example.org did. |
| Unblock with the password | example.com opened in Chrome again and the other browser was unpaused. |
| Nothing blocked | The VPN went away, VPN settings were unlocked, and www.example.com resolved again. |

**Daily limits (extended tests, all passed on 15, 16 and 17):**

| Check | Result |
|---|---|
| Add a limit without the password | A 0-minute limit paused the app at once; raising or removing it without the password was refused. |
| Lower a limit without the password | An existing 30-minute limit went down to 10; the app still opened. |
| Raise or remove with the password | Both worked; the app was unpaused. |
| Time running out | With a 1-minute limit the app was paused 62–64 s after it opened, and opening it again showed Android's "blocked by your admin" screen. |
| 5-minute warning | "SG limit A: 5 minutes left today" after 57–61 s of a 6-minute limit; the app kept running. |
| Screen off | 80 s with the app open behind a switched-off screen didn't count; back on, the minute that was left ran out 51–53 s later. |
| Restart seconds after running out | Still paused 25 and 40 s after the restart, and it wouldn't open (fixed in 2.9.1, below). |
| Lockdown and its release | An app out of time stayed paused after the lockdown was released. |
| Split screen | Two limited apps side by side, one of them without the focus: both counted at once and ran out after 55–57 s. When one runs out a few seconds first, the watchdog closes it (Back, then Home), which ends split screen; the other then isn't counted until it's opened again. That happened in earlier runs, so the test then opens the other app again, as a person would. |
| Several apps | Three apps out of time at once, each on its own count; still paused after another restart. |
| Pop-up view | Counted in a floating (freeform) window over the home screen: out of time 58 s after it opened. |
| Midnight | Clock moved to 23:59:40: just after midnight every app out of time was unpaused within about 5 s, its count read 0 min, and it opened. |

**Fixed along the way:**

- 2.15: on Android 16 and 17 the keyboard could cover the field being typed in when it was low on the screen (*Daily limits*, for one), on every screen that scrolls. The tests had never seen it, because they scroll a field up before typing in it.
- 2.15: the watchdog could crash when Android closed it while news of the screen was still on its way to it. Android started it again by itself. One full pass caught it once, among more than a thousand closings; a new check that opens and closes the notification shade while the watchdog is closed 50 times made the old code crash on Android 15 and 17.
- 2.15: in the restore session, *Switch on: Accessibility service…* only opened Android's page. It now also switches the service back on itself, which it's allowed to do.
- 2.14.1: the 16 bugs in the seams table above, and the hang found with them. After the update, a dropped battery check for Settings Gate itself comes back on its own if it's still exempt. Blocked pages with capitals have to be added again.
- 2.14: setting the password for the first time started a lockdown at once. Settings Gate switches its own watchdog on at that moment, and took finding it off for tampering. It ended like any other lockdown, and went unnoticed because the tests start lockdowns soon afterwards anyway. A phone that's already set up isn't affected.
- 2.14: on Android 15 and later, the first lines of *Daily limits*, *Blocked sites*, *Photos and videos*, *Blocker status* and the restore screen were hidden behind the title bar, and the keyboard covered the end of the lists. Each screen now starts below the bar; a test checks all but the restore screen.
- 2.12: Android 17 reports a permission that adb granted past the policy as still denied, so Settings Gate now checks the grant itself before deciding it's denied. Giving access back now clears the policy whatever state it's in.
- 2.11: the site filter lacked the internet permission, so it could block names but not pass any other lookup on: with a site blocked, nothing would have loaded in any app, Chrome included. The tests caught it (example.org didn't resolve until the VPN went away); 2.11.0 has the permission and logs lookups no DNS server answered.
- 2.9.2: a restart straight after an unpause could undo it, the same delay as below in the other direction. A finished restore session ends the lockdown and restarts at once; on Android 15 the browser came back paused after the restart, with nothing left that knew to unpause it. Settings Gate now remembers what it unpaused for a minute, unpauses it again after a restart if nothing wants it paused, and holds a forced restart for a few seconds after an unpause.
- 2.9.1: a restart within seconds of a pause could undo it. Android keeps a new pause in memory for several seconds before saving it, and Settings Gate trusted its own list. The tests caught it with daily limits: on all three versions, an app that had just run out came back unpaused after a restart. Settings Gate now saves the day's usage the moment an app runs out, checks after every start and every minute that apps out of time are still paused, and pauses every lockdown app again at each start (a forced restart straight after a lockdown starts had the same weak spot).
- A false lockdown right after a restart on Android 17. Android writes the accessibility master value as 0 while services bind, and that had counted as both services switched off.
- The accessibility allow-list was set on every check, making Android re-check every accessibility service over and over; it's now set only when it changes.
- Diagnostics first read the whole log on the watchdog's own thread right after a restart, which held up the device-admin tripwire in 3 of 6 runs; they now run on their own thread, starting 5 minutes after the app does.

Not covered: Samsung's One UI (the tests use Google's Android, so Samsung's own pop-up view and split
screen weren't tested, only Android's), the recents screen's own Pin button (the script makes the same
two system calls), reset protection on a real phone, and the site filter on a phone network (the emulators
use one Wi-Fi-like network). Samsung's sleeping-app lists were checked by
hand on the S24 FE: they follow Android's battery exemption list.

Each run's results are on its summary page in GitHub Actions, with screens and logs in its artifacts.
