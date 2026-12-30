"""Integration tests for a fresh, disposable AVD. Run directly with the debug APK as argument."""
import base64
import json
import os
from pathlib import Path
import re
import shlex
import subprocess
import sys
import tempfile
import time
import unittest
import xml.etree.ElementTree as ET

HERE = Path(__file__).resolve().parent
PKG = "app.pavlokguard"
SERIAL = "emulator-5554"
PLACE = dict(id="loc", name="Test site", hasGps=True, lat=37.42, lon=-122.08, radius=150)
RULES = [dict(id=str(i), name=name, place="loc", type=i, days=127, start=0, end=0, graceMin=0)
         for i, name in enumerate(("Arrive", "Avoid"))]


def adb(*args):
    return subprocess.check_output(["adb", "-s", SERIAL, *args], text=True, timeout=35).strip()


def shell(*args):
    return adb("shell", shlex.join(map(str, args)))


def wait_for(description, probe, timeout=30, interval=1):
    end = time.monotonic() + timeout
    while True:
        value = probe()
        if value:
            print("OK:", description, flush=True)
            return value
        if time.monotonic() >= end:
            raise AssertionError("Timed out: " + description)
        time.sleep(interval)


def prefs():
    # A preference commit may be atomically replacing the file during a poll.
    for attempt in range(4):
        try:
            root = ET.fromstring(shell("run-as", PKG, "cat", "shared_prefs/guard.xml"))
            break
        except (subprocess.CalledProcessError, ET.ParseError):
            if attempt == 3:
                raise
            time.sleep(.1)
    return {item.get("name"): item.get("value", item.text) for item in root}


def config(**values):
    b64 = base64.b64encode(json.dumps(values).encode()).decode()
    shell("am", "broadcast", "-n", PKG + "/.DebugReceiver", "--es", "cfg", b64)

    def contains(actual, expected):
        if isinstance(expected, list):
            return len(actual) == len(expected) and all(contains(a, e) for a, e in zip(actual, expected))
        if isinstance(expected, dict):
            return all(k in actual and contains(actual[k], v) for k, v in expected.items())
        return actual == expected

    wait_for("settings persisted", lambda: contains(json.loads(prefs()["cfg"]), values))


def screen():
    path = "/sdcard/guard-safety.xml"
    shell("rm", "-f", path)
    out = shell("uiautomator", "dump", path)
    if "dumped to" not in out.lower():
        return []
    return list(ET.fromstring(shell("cat", path)).iter("node"))


def tap(label, scroll=False, hold_ms=0):
    for _ in range(7):
        nodes = screen()
        for n in nodes:
            if label.casefold() not in (n.get("text", "").casefold(), n.get("content-desc", "").casefold()):
                continue
            x1, y1, x2, y2 = map(int, re.findall(r"-?\d+", n.get("bounds")))
            if x2 > x1 and y2 > y1:
                point = ((x1+x2)//2, (y1+y2)//2)
                if hold_ms:
                    shell("input", "swipe", *point, *point, hold_ms)
                else:
                    shell("input", "tap", *point)
                time.sleep(1)
                return
        if scroll and nodes:
            width, height = map(int, re.findall(r"(\d+)x(\d+)", shell("wm", "size"))[-1])
            shell("input", "swipe", width//2, height*3//4, width//2, height//3, 400)
        time.sleep(1)
    visible = [n.get("text") for n in nodes if n.get("text") and n.get("password") != "true"]
    raise AssertionError(f"Missing control: {label}. Visible: {visible[:15]}")


def lock_state():
    match = re.search(r"mLockTaskModeState=([A-Z]+)", shell("dumpsys", "activity", "activities"))
    return match.group(1) if match else None  # Missing output is never proof of release.


def locked():
    return lock_state() == "LOCKED" and "no_factory_reset" in shell("dumpsys", "device_policy")


def temperature(tenths):
    shell("dumpsys", "battery", "set", "temp", tenths)
    wait_for(f"Android reports {tenths/10} C",
             lambda: re.search(rf"temperature: {tenths}\b", shell("dumpsys", "battery")))


def open_app():
    shell("am", "start", "-n", PKG + "/.MainActivity")
    time.sleep(2)


def timed_lock():
    tap("Lock for a set time")
    tap("Set the lock")
    tap("Lock")
    wait_for("timed lock and device-owner restriction active",
             lambda: locked() and json.loads(prefs()["cfg"])["lockEnd"] > 0)


class SafetyTest(unittest.TestCase):
    def assert_released(self, reason):
        # Store.log uses asynchronous apply(). A dying process may have emitted a
        # release to logcat without flushing that entry to the in-app history.
        wait_for(reason, lambda: reason in adb("logcat", "-d", "-s", "PavlokGuard:I"))
        wait_for("lock task ended and factory reset restriction lifted",
                 lambda: lock_state() == "NONE" and "no_factory_reset" not in shell("dumpsys", "device_policy"))
        data = prefs()
        cfg = json.loads(data["cfg"])
        print("Release reason retained in app history:", reason in data.get("log", ""), flush=True)
        self.assertFalse(cfg["enforcing"])
        self.assertEqual((0, 0, "0"), (cfg["lockStart"], cfg["lockEnd"], data.get("exitAt")))
        self.assertTrue({"pwHash", "pwSalt", "pwIter"}.isdisjoint(data))
        self.assertEqual(["0", "1"], [r["id"] for r in cfg["rules"]])
        # Android can return to its launcher when the kiosk role goes away.
        # Check policy and disk state above *before* explicitly bringing the UI back.
        open_app()
        wait_for("home screen confirms beeping is off and no lock remains",
                 lambda: {"Beeping is off", "Not locked"} <= {n.get("text") for n in screen()})

    def test_1_places(self):
        config(enforcing=True)
        # Opposite rules mean a missing fix or an idle service can never count as a pass.
        for lat, expected in [(37.42, "Avoid: you're at Test site"),
                              (37.48, "Arrive: you're not at Test site"),
                              (37.42, "Avoid: you're at Test site")]:
            with self.subTest(position=expected):
                seen = set()

                def at_position():
                    adb("emu", "geo", "fix", "-122.08", str(lat))
                    labels = {n.get("text") for n in screen() if n.get("package") == PKG}
                    for label in sorted(labels - seen):
                        if "Avoid:" in label or "Arrive:" in label:
                            print("Observed:", label, flush=True)
                    seen.update(labels)
                    return expected in labels and "Beeping" in labels

                wait_for(expected, at_position, 85)

    def test_2_heat(self):
        self.addCleanup(shell, "dumpsys", "battery", "reset")
        temperature(449)
        timed_lock()
        # Queue a real exit, so clearing its deadline on release is observable.
        tap("Emergency exit (hold 5 seconds)", scroll=True, hold_ms=6000)
        self.assertGreater(int(prefs().get("exitAt", "0")), 0)
        self.assertTrue(locked())
        self.assertTrue(json.loads(prefs()["cfg"])["enforcing"])
        temperature(450)
        self.assert_released("Released: the phone is at 45")
        time.sleep(6)
        self.assertEqual("NONE", lock_state())
        self.assertEqual(1, prefs()["log"].count("Released: the phone is at 45"))

    @unittest.skipUnless(os.environ.get("GUARD_NETSIM") == "yes", "requires the virtual Bluetooth radio")
    def test_2b_heat_mid_burst(self):
        # The simulated watch records each write separately. Already received commands
        # cannot be recalled. A *new* command after release is observable and preventable.
        with tempfile.TemporaryDirectory() as tmp:
            log = Path(tmp) / "watch.log"
            with log.open("w") as out:
                shell("svc", "bluetooth", "enable")
                watch = subprocess.Popen([sys.executable, str(HERE / "fake_watch.py"), str(Path(tmp) / "commands")],
                                         stdout=out)
                try:
                    wait_for("virtual watch ready", lambda: "READY" in log.read_text(), 45)
                    self.addCleanup(config, watch="", watchName="", rules=RULES, enforcing=False)
                    config(watch="C0:DE:C0:DE:00:01", watchName="Pavlok-3-TEST", enforcing=False)
                    wait_for("watch connected", lambda: "Watch connected" in prefs()["log"], 95)
                    before = prefs()["log"].count("Released: the phone is at 45")
                    rule = dict(id="burst", name="Burst", type=3, days=127, start=0, end=0)
                    config(rules=[rule], enforcing=True)
                    # Poll more frequently than the normal one-second interval to land
                    # between the two writes, normally about 2.5 seconds apart.
                    deadline = time.monotonic() + 80
                    while " BEEP " not in log.read_text() and time.monotonic() < deadline:
                        time.sleep(0.03)
                    self.assertIn("count 5 encrypted True", log.read_text())
                    shell("dumpsys", "battery", "set", "temp", 450)
                    # Request an immediate service tick via the existing debug receiver.
                    shell("am", "broadcast", "-n", PKG + "/.DebugReceiver", "--ei", "keepAdb", "1")
                    wait_for("heat release during burst",
                             lambda: prefs()["log"].count("Released: the phone is at 45") == before + 1, 8, interval=.08)
                    self.assertFalse(json.loads(prefs()["cfg"])["enforcing"])
                    self.assertEqual(1, log.read_text().count(" BEEP "), "missed injection window")
                    print("Release confirmed before the second write", flush=True)
                    time.sleep(7)
                    self.assertIsNone(watch.poll())
                    self.assertNotIn("DISCONNECTED", log.read_text())
                    self.assertEqual(1, log.read_text().count(" BEEP "), "new watch command after release")
                finally:
                    watch.terminate()
                    watch.wait(timeout=10)
                    print(log.read_text(), flush=True)
                    shell("dumpsys", "battery", "reset")

    def test_3_crashes(self):
        open_app()
        tap("Settings", scroll=True)
        tap("Set a password", scroll=True)
        for _ in range(2):
            tap("Password")
            shell("input", "text", "EmulatorOnly007")
            tap("OK")
        wait_for("password active", lambda: "pwHash" in prefs() and locked())
        timed_lock()
        shell("settings", "put", "global", "hide_error_dialogs", "1")
        self.assertEqual(0, int(prefs().get("crashes", "0")))
        for count in range(1, 6):
            pid = shell("pidof", PKG)
            self.assertTrue(pid.isdigit())
            print("Crashing process", pid, flush=True)
            if os.environ.get("GUARD_CRASH_PROBE") == "yes":
                shell("am", "broadcast", "-n", PKG + "/.DebugReceiver", "--ez", "testCrash", "true")
            else:
                shell("am", "crash", PKG)
            wait_for(f"uncaught exception {count} recorded", lambda: prefs().get("crashes") == str(count))
            wait_for("original process exited", lambda: pid not in shell("ps", "-A", "-o", "PID").split())
            open_app()
            self.assertNotEqual(pid, shell("pidof", PKG))
            if count < 5:
                wait_for(f"still locked after crash {count}", locked)
                self.assertIn("pwHash", prefs())
                self.assertTrue(json.loads(prefs()["cfg"])["enforcing"])
        self.assert_released("Released: the app crashed 5 times")


def main(apk):
    if (shell("getprop", "ro.kernel.qemu") != "1" or
            PKG in shell("pm", "list", "packages") or os.environ.get("GUARD_DISPOSABLE_AVD") != "yes"):
        sys.exit("Requires a fresh disposable emulator-5554 and GUARD_DISPOSABLE_AVD=yes")
    subprocess.run(["bash", str(HERE.parent / "setup/setup.sh"), str(Path(apk).resolve())],
                   env=dict(os.environ, ADB="adb", ANDROID_SERIAL=SERIAL), check=True, timeout=90)
    shell("am", "broadcast", "-n", PKG + "/.DebugReceiver", "--ei", "keepAdb", "1")
    wait_for("test configuration ready", lambda: prefs().get("keepAdb") == "1")
    config(places=[PLACE], rules=RULES, enforcing=False)
    suite = unittest.defaultTestLoader.loadTestsFromTestCase(SafetyTest)
    result = unittest.TextTestRunner(verbosity=2).run(suite)
    return 0 if result.wasSuccessful() else 1


if __name__ == "__main__":
    sys.exit(main(sys.argv[1]))
