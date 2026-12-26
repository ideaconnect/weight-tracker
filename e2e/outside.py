#!/usr/bin/env python3
"""The app from outside its own process: ended by Android, restarted with the phone, shrunk.

The scenarios of run.py live in the app's process and die with it. These do not.

    python3 e2e/outside.py             # everything
    python3 e2e/outside.py coming-back # Android ends the app in the background
    python3 e2e/outside.py restart     # the emulator is restarted (a minute each)
    python3 e2e/outside.py release     # the build for Google Play, shrunk, on its first day
"""

import pathlib
import re
import subprocess
import sys
import time

from device import PKG, ROOT, arguments, devices, undisturbed

RELEASE = PKG.removesuffix(".debug")
TESTS = "tech.idct.weighttracker.outside"
SEED = f"{PKG}/tech.idct.weighttracker.debug.DebugSeedReceiver"


def build(kind):
    subprocess.run([str(ROOT / "gradlew"), "-q", f":app:assemble{kind.title()}", f":outside:assemble{kind.title()}"],
                   cwd=ROOT, check=True, timeout=1800)
    return (ROOT / f"app/build/outputs/apk/{kind}/app-{kind}.apk",
            ROOT / f"outside/build/outputs/apk/{kind}/outside-{kind}.apk")


def install(device, apks):
    for apk in apks:
        r = subprocess.run(["adb", "-s", device.serial, "install", "-r", "-t", str(apk)],
                           capture_output=True, text=True, timeout=600)
        if r.returncode:
            sys.exit(f"{apk.name} on {device.serial}: {r.stdout}{r.stderr}")


def run(device, test, app):
    out = device.shell("am", "instrument", "-w", "-e", "class", f"{TESTS}.{test}", "-e", "app", app,
                       f"{TESTS}/androidx.test.runner.AndroidJUnitRunner")
    passed = bool(re.search(r"\nOK \([1-9]", out)) and "FAILURES" not in out
    return passed, out


def coming_back(device):
    install(device, build("debug"))
    return run(device, "ComingBackTest", PKG)


def release(device):
    """Its own app beside the debug one, and gone again afterwards."""
    if f"package:{RELEASE}" in device.shell("pm", "list", "packages", RELEASE).split():
        sys.exit(f"{RELEASE} is installed on {device.serial} already, and this would clear it")
    install(device, build("release"))
    try:
        return run(device, "FirstDayTest", RELEASE)
    finally:
        with undisturbed():
            device.adb("uninstall", RELEASE)


def alarms(device):
    """When the reminder and the change of the day are due."""
    dump = device.shell("dumpsys", "alarm")
    return dict(re.findall(r"tag=\*w?alarm\*:tech\.idct\.weighttracker\.(SHOW_REMINDER|DAY_CHANGED)\s*\n"
                           r"\s*type=RTC\S* origWhen=(\S+ \d\d:\d\d)", dump))


def restart(device):
    """A restart takes every alarm with it. The app has to arm them again without being opened."""
    install(device, build("debug"))
    device.shell("pm", "clear", PKG)
    device.shell("am", "broadcast", "-a", "tech.idct.weighttracker.debug.SEED", "-n", SEED, "--ez", "reminder", "true")
    before = wait_for(lambda: alarms(device), "the alarms before the restart", lambda a: len(a) == 2)
    device.adb("reboot")
    time.sleep(10)
    device.adb("wait-for-device", timeout=300)
    wait_for(lambda: device.shell("getprop", "sys.boot_completed").strip(), "the emulator", lambda v: v == "1", 300)
    after = wait_for(lambda: alarms(device), "the alarms after the restart", lambda a: len(a) == 2, 180)
    return before == after, f"\nbefore: {before}\nafter:  {after}\n"


def wait_for(read, what, good, seconds=60):
    until = time.monotonic() + seconds
    while True:
        value = read()
        if good(value):
            return value
        if time.monotonic() > until:
            sys.exit(f"{what}: still {value!r} after {seconds} s")
        time.sleep(2)


CHECKS = {"coming-back": coming_back, "restart": restart, "release": release}


def main():
    names = arguments(__doc__) or list(CHECKS)
    unknown = [n for n in names if n not in CHECKS]
    if unknown:
        sys.exit(f"unknown: {', '.join(unknown)}. There are {', '.join(CHECKS)}.")
    device = devices()[0]
    failed = 0
    for name in names:
        passed, out = CHECKS[name](device)
        print(f"{name:12} {'PASS' if passed else 'FAIL'}  {device.serial}")
        if not passed:
            failed += 1
            print(out)
    sys.exit(1 if failed else 0)


if __name__ == "__main__":
    main()
