"""Exercise the real setup script in the native shell, against a temporary fake adb."""
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest

HERE = Path(__file__).resolve().parent
WIN = os.name == "nt"
PKG = "app.pavlokguard"
SCRIPT = "setup.bat" if WIN else "setup.sh"
OWNER = ["shell", "dpm", "set-device-owner", PKG + "/.AdminReceiver"]
START = ["shell", "am", "start", "-n", PKG + "/.MainActivity"]
WHITELIST = ["shell", "dumpsys", "deviceidle", "whitelist", "+" + PKG]
GRANTS = [["shell", "pm", "grant", PKG, "android.permission." + permission] for permission in (
    "ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION", "ACCESS_BACKGROUND_LOCATION", "WRITE_SECURE_SETTINGS"
)]


class SetupTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        tmp = tempfile.TemporaryDirectory(prefix="guard setup ")
        cls.addClassCleanup(tmp.cleanup)
        cls.root = Path(tmp.name)
        cls.adb = cls.root / ("adb.exe" if WIN else "adb")
        subprocess.run(["gcc", "-Wall", "-Werror", str(HERE / "setup_adb.c"), "-o", str(cls.adb)], check=True)
        shutil.copyfile(HERE.parent / "setup" / SCRIPT, cls.root / SCRIPT)

    def run_setup(self, scenario, apk=None):
        (self.root / (apk or "PavlokGuard.apk")).touch()
        log = self.root / "calls.txt"
        log.write_text("")
        injected = self.root / "injected.txt"
        injected.unlink(missing_ok=True)
        env = dict(os.environ, SETUP_SCENARIO=scenario, ADB=str(self.adb))
        if WIN:
            # Exclude platform-tools even if the machine has a real adb.exe.
            system = Path(os.environ["SystemRoot"]) / "System32"
            env["PATH"] = os.pathsep.join((str(self.root), str(system)))
            cmd = [str(system / "cmd.exe"), "/d", "/c", SCRIPT]
        else:
            cmd = ["bash", SCRIPT]
        if apk:
            cmd.append(apk)
        run = subprocess.run(cmd, cwd=self.root, env=env, input="\n", text=True, timeout=25,
                             stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
        calls = [line.split("\t") for line in log.read_text().splitlines()]
        self.assertTrue(calls, run.stdout)
        if scenario not in ("fresh", "existing"):
            self.assertTrue(injected.exists(), f"Fake adb did not inject {scenario}")
            self.assertEqual(scenario, injected.read_text())
        self.assertEqual(["get-state"], calls[0])
        return calls, run.stdout

    def test_install_and_grants(self):
        for scenario, apk in (("fresh", None), ("existing", "test build.apk")):
            with self.subTest(scenario=scenario):
                calls, output = self.run_setup(scenario, apk)
                self.assertIn("other.pavlok", output)
                self.assertIn("Done.", output)
                install = calls.index(["install", "-r", apk or "PavlokGuard.apk"])
                self.assertEqual([["shell", "dumpsys", "device_policy"]]
                                 + ([OWNER] if scenario == "fresh" else []) + GRANTS + [WHITELIST, START],
                                 calls[install + 1:])

    def test_early_failure_stops_setup(self):
        for scenario, last in (("offline", ["get-state"]), ("install", ["install", "-r", "PavlokGuard.apk"]),
                               ("owner", OWNER)):
            with self.subTest(scenario=scenario):
                calls, output = self.run_setup(scenario)
                self.assertEqual(last, calls[-1])
                self.assertIn("STOPPED:", output)
                self.assertNotIn("Done.", output)

    def test_late_failure_never_reports_success(self):
        for scenario, failed in (("grant", GRANTS[0]), ("whitelist", WHITELIST), ("start", START)):
            with self.subTest(scenario=scenario):
                calls, output = self.run_setup(scenario)
                self.assertIn(failed, calls)
                self.assertNotIn("Done.", output, f"setup claimed success after failing {failed}")


if __name__ == "__main__":
    unittest.main(verbosity=2)
