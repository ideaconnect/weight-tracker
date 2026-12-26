"""Says which code neither a unit test nor a scenario ever runs.

    python3 e2e/coverage.py                  # everything, about as long as a full run
    python3 e2e/coverage.py on-track pounds  # unit tests and these scenarios
    python3 e2e/coverage.py --report         # only print again what was measured last

It builds the app with JaCoCo in it, runs the unit tests and the scenarios of `run.py`,
and prints for every file how many of its lines ran, and the numbers of those that did
not. A line that ran is not a line that is checked, so this finds what is missing and
proves nothing about the rest. The measured build stays installed; the next `run.py`
replaces it.
"""

import pathlib
import shutil
import subprocess
import sys
import xml.etree.ElementTree as ET

import run
from device import ROOT, Device, arguments, build_and_install, devices

INTO = ROOT / "app/build/coverage"


def spans(numbers):
    """[3, 4, 5, 9] -> "3-5, 9"."""
    out = []
    for n in numbers:
        if out and n == out[-1][1] + 1:
            out[-1][1] = n
        else:
            out.append([n, n])
    return ", ".join(str(a) if a == b else f"{a}-{b}" for a, b in out)


def show():
    files = []
    for package in ET.parse(INTO / "report.xml").getroot().iter("package"):
        for source in package.iter("sourcefile"):
            lines = [(int(x.get("nr")), int(x.get("ci"))) for x in source.iter("line")]
            if lines:
                missed = [nr for nr, ran in lines if not ran]
                folder = package.get("name").split("weighttracker", 1)[1].strip("/")
                files.append((len(missed), len(lines), f"{folder}/{source.get('name')}", missed))
    for missed, total, name, numbers in sorted(files, reverse=True):
        print(f"{100 * (total - missed) // total:4d}%  {missed:4d} of {total:4d} not run  {name}"
              + (f"\n       {spans(numbers)}" if numbers else ""))
    missed, total = sum(f[0] for f in files), sum(f[1] for f in files)
    print(f"\n{100 * (total - missed) / total:.1f}% of {total} lines ran")


def gradle(*tasks):
    r = subprocess.run([str(ROOT / "gradlew"), *tasks, "-Pcoverage", "-q"], cwd=ROOT,
                       capture_output=True, text=True, timeout=1800)
    if r.returncode != 0:
        sys.exit(f"{r.stdout[-4000:]}{r.stderr[-4000:]}")


def main():
    names = arguments(__doc__, "--report")
    if "--report" not in sys.argv:
        chosen = [s for s in run.SCENARIOS if not names or s[0] in names]
        shutil.rmtree(INTO, ignore_errors=True)
        INTO.mkdir(parents=True)
        targets = devices()
        build_and_install(targets, "-Pcoverage")
        gradle(":app:testDebugUnitTest")
        Device.measure_into = pathlib.Path(INTO)
        run.run_on(targets, chosen, run.SUBSET, full=not names)
    gradle(":app:coverageReport")
    show()


if __name__ == "__main__":
    main()
