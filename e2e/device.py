"""What the runners share: finding emulators, installing, and leaving no trace.

A runner works on every emulator that is up, and splits its work between them, so
a second emulator halves the wait. A physical phone is never picked by itself: a
run clears the app's data, the launcher's layout and the clock. Name it on purpose
(`ANDROID_SERIAL=<serial>`, or a comma-separated list) if that is really wanted.
"""

import contextlib
import functools
import os
import pathlib
import re
import subprocess
import sys
import threading
import time
from concurrent.futures import ThreadPoolExecutor

ROOT = pathlib.Path(__file__).resolve().parents[1]
PKG = "tech.idct.weighttracker.debug"
RUNNER = f"{PKG}.test/androidx.test.runner.AndroidJUnitRunner"
FILES = f"/storage/emulated/0/Android/data/{PKG}/files"
APKS = (
    ROOT / "app/build/outputs/apk/debug/app-debug.apk",
    ROOT / "app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk",
)

# A tap that lands mid-animation lands on nothing, so animations are off while the
# suite runs. Google Password Manager offers to save every password the account
# scenarios submit, in a system sheet that outlives the app: it stayed on screen
# into the next scenario, where a back press dismissed it instead of leaving the
# Account screen.
TEST_SETTINGS = (
    ("global", "window_animation_scale", "0"),
    ("global", "transition_animation_scale", "0"),
    ("global", "animator_duration_scale", "0"),
    ("secure", "autofill_service", "null"),
)


class Device:
    # A folder for what each test reached; only `coverage.py` sets it.
    measure_into = None
    # Where the emulator lives, for `restore_clock`.
    zone = None

    def __init__(self, serial):
        self.serial = serial

    @functools.cached_property
    def has_health_connect(self):
        """Part of Android since version 14, and before that an app somebody installed."""
        app = "com.google.android.apps.healthdata"
        return (int(self.shell("getprop", "ro.build.version.sdk").strip() or 0) >= 34
                or app in self.shell("pm", "list", "packages", app))

    def adb(self, *args, timeout=900):
        # UTF-8, and never the locale's encoding: a test whose failure message
        # quotes the app's own copy sends back a true minus sign or an ellipsis.
        return subprocess.run(
            ["adb", "-s", self.serial, *args], capture_output=True, text=True,
            timeout=timeout, encoding="utf-8", errors="replace",
        ).stdout

    def shell(self, *args, timeout=900):
        return self.adb("shell", *args, timeout=timeout)

    def screenshot(self):
        r = subprocess.run(
            ["adb", "-s", self.serial, "exec-out", "screencap", "-p"],
            capture_output=True, timeout=60,
        )
        return r.stdout if r.returncode == 0 else None

    def instrument(self, test, timeout=900, **extras):
        reached = f"{FILES}/coverage.ec"
        if self.measure_into:
            extras |= {"coverage": "true", "coverageFile": reached}
        args = [x for k, v in extras.items() for x in ("-e", k, str(v))]
        out = self.shell("am", "instrument", "-w", "-e", "class", test, *args, RUNNER,
                         timeout=timeout)
        if self.measure_into:
            name = re.sub(r"\W+", "-", test.rsplit(".", 1)[-1])
            self.adb("pull", reached, str(self.measure_into / f"{name}.ec"))
            self.shell("rm", "-f", reached)
        # JUnit prints "OK (3 tests)" only when every one of them passed, and "OK (0
        # tests)" when the installed APK holds no such test: an old APK is not a pass.
        ran = re.search(r"\nOK \((\d+) test", out)
        return bool(ran and int(ran.group(1))) and "FAILURES" not in out, out

    @contextlib.contextmanager
    def test_settings(self):
        was = {(ns, key): self.shell("settings", "get", ns, key).strip()
               for ns, key, _ in TEST_SETTINGS}
        self.zone = self.shell("getprop", "persist.sys.timezone").strip()
        try:
            for ns, key, value in TEST_SETTINGS:
                self.shell("settings", "put", ns, key, value)
            yield
        finally:
            for (ns, key), value in was.items():
                if value and value != "null":
                    self.shell("settings", "put", ns, key, value)
                else:
                    self.shell("settings", "delete", ns, key)


def devices():
    """The emulators that are up, or exactly what ANDROID_SERIAL names."""
    out = subprocess.run(["adb", "devices"], capture_output=True, text=True, timeout=60).stdout
    up = [line.split()[0] for line in out.splitlines()[1:] if line.endswith("\tdevice")]
    named = [s for s in os.environ.get("ANDROID_SERIAL", "").split(",") if s]
    if named:
        missing = [s for s in named if s not in up]
        if missing:
            sys.exit(f"not connected: {', '.join(missing)}")
        return [Device(s) for s in named]
    found = [Device(s) for s in up if s.startswith("emulator-")]
    if not found:
        sys.exit("no emulator is running; start one, or name a device in ANDROID_SERIAL")
    return found


def build_and_install(targets, *options):
    print("building the app and test APKs ...")
    r = subprocess.run(
        [str(ROOT / "gradlew"), ":app:assembleDebug", ":app:assembleDebugAndroidTest", "-q", *options],
        cwd=ROOT, capture_output=True, text=True, timeout=1800,
    )
    if r.returncode != 0:
        print(r.stdout[-4000:])
        print(r.stderr[-4000:])
        sys.exit("build failed")

    def install(device):
        for apk in APKS:
            r = subprocess.run(
                ["adb", "-s", device.serial, "install", "-r", "-t", str(apk)],
                capture_output=True, text=True, timeout=600,
            )
            if r.returncode != 0:
                return f"install failed on {device.serial}: {r.stdout}{r.stderr}"
        return None

    with ThreadPoolExecutor(len(targets)) as pool:
        failures = [f for f in pool.map(install, targets) if f]
    if failures:
        sys.exit("\n".join(failures))
    print(f"installed on {', '.join(d.serial for d in targets)}")


def share_out(targets, jobs, work, fits=lambda device, job: True):
    """Runs `work(device, job)` for every job, each device taking the next one that `fits`
    it as it becomes free. Results come back in the order the jobs were given, without the
    jobs that fit no device."""
    waiting = list(enumerate(jobs))
    taking = threading.Lock()
    results = {}
    errors = []

    def take(device):
        with taking:
            item = next((i for i in waiting if fits(device, i[1])), None)
            if item:
                waiting.remove(item)
            return item

    def serve(device):
        while not errors:
            item = take(device)
            if not item:
                return
            index, job = item
            try:
                results[index] = work(device, job)
            except Exception as e:  # noqa: BLE001 - re-raised on the main thread
                errors.append(e)

    threads = [threading.Thread(target=serve, args=(d,)) for d in targets]
    for t in threads:
        t.start()
    for t in threads:
        t.join()
    if errors:
        raise errors[0]
    return [results[i] for i in sorted(results)]


def restore_clock(device):
    """The temporal scenarios move the emulator's clock and put it back themselves,
    but only if their process lives long enough to. Doing it again here means a
    crash mid-time-travel cannot leave the next scenario — or the developer's
    emulator — living three weeks in the future."""
    device.shell("cmd", "alarm", "set-time", str(int(time.time() * 1000)), timeout=60)
    device.shell("settings", "put", "global", "auto_time", "1", timeout=60)
    if device.zone and device.shell("getprop", "persist.sys.timezone").strip() != device.zone:
        device.shell("cmd", "alarm", "set-timezone", device.zone, timeout=60)
        device.shell("settings", "put", "global", "auto_time_zone", "1", timeout=60)


ASKED_FOR = tuple(f"android.permission.{name}" for name in (
    "POST_NOTIFICATIONS", "health.READ_WEIGHT", "health.WRITE_WEIGHT",
    "health.READ_HEALTH_DATA_IN_BACKGROUND"))


def as_installed(device):
    """Every permission as a new install has it. A grant outlives the scenario that asked for
    it, and the next one must not depend on which that was. Android ends the app when a grant
    is taken back, so a test cannot do this for itself."""
    device.shell("; ".join((
        f"am force-stop {PKG}",
        *(f"pm revoke {PKG} {p}; pm clear-permission-flags {PKG} {p} user-set user-fixed"
          for p in ASKED_FOR),
        f"appops set {PKG} SCHEDULE_EXACT_ALARM default",
    )))


def display(device):
    """What the screen is now, so it can be given back exactly: the override if one
    is set, or None for the panel's own."""
    size = re.search(r"Override size: (\S+)", device.shell("wm", "size"))
    density = re.search(r"Override density: (\d+)", device.shell("wm", "density"))
    font = device.shell("settings", "get", "system", "font_scale").strip()
    return (
        size and size.group(1), density and density.group(1),
        font if font and font != "null" else "1.0",
    )


def apply_display(device, size, density, font):
    device.shell("wm", "size", size or "reset")
    device.shell("wm", "density", str(density or "reset"))
    device.shell("settings", "put", "system", "font_scale", str(font))
    # A resize restarts the system UI; the instrumentation has to start in a
    # process that already believes the new configuration, not race it.
    for _ in range(40):
        if device.shell("getprop", "sys.boot_completed").strip() == "1":
            if not density or str(density) in device.shell("wm", "density"):
                return
        time.sleep(0.25)


def downscale(src, dst=None, width=540):
    """A full-resolution phone screenshot is ~500 KB and a report holds sixty of
    them; every committed run used to add megabytes to the repository for ever."""
    from PIL import Image

    with Image.open(src) as im:
        if im.width <= width and dst is None:
            return
        im = im.convert("RGB")
        if im.width > width:
            im.thumbnail((width, width * 4), Image.LANCZOS)
        im.save(dst or src, "PNG", optimize=True)
