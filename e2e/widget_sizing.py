"""Renders every section 8 widget at every grid cell, at several densities.

    python3 e2e/widget_sizing.py                 # the whole matrix
    python3 e2e/widget_sizing.py --skip-build    # reuse the installed APKs
    python3 e2e/widget_sizing.py mdpi-240        # one density

`WidgetSizingTest` composes each widget at an explicit dp cell and paints it over
magenta, so anything the widget fails to cover shows up as magenta. That answers
what a launcher grid does to the composition. It does not answer what a *device*
does to it: dp become pixels at the display's density, the bitmaps the widgets
draw are sized in pixels, and `Render`'s pixel budget only bites on a dense
screen. So the same cells are rendered again at each density below, and the
uncovered fraction of every PNG is measured rather than eyeballed.

Screens are put back the way they were found, in `finally`, the same as the
clock in run.py.
"""

import re
import sys
import time

from device import FILES, PKG, ROOT, build_and_install, devices, downscale, share_out

OUT = ROOT / "e2e" / "report" / "widget-sizing"
TEST = "tech.idct.weighttracker.e2e.WidgetSizingTest"
DEVICE_DIR = f"{FILES}/widget-sizing"

# name, size, density (None = the device's own), font scale, what it is there to prove.
PROFILES = [
    ("native", None, None, 1.0,
     "the device as shipped"),
    ("xxxhdpi-560", "1440x3200", 560, 1.0,
     "3.5x: the densest screen sold, and the only one where Render's pixel budget bites"),
    ("xxhdpi-480", "1080x2400", 480, 1.0,
     "3.0x, the round number every layout is first looked at in"),
    ("xhdpi-420", "1080x2400", 420, 1.0,
     "2.625x, the commonest phone density there is"),
    ("hdpi-320-text130", "1080x2400", 320, 1.3,
     "2.0x with the reader's text at 1.3x: both squeezes at once"),
    ("mdpi-240", "720x1600", 240, 1.0,
     "1.5x: the fewest pixels any of this has to work in"),
]

# Anything above this much magenta is the widget failing to fill the cell it was
# given, which is the whole fault the harness exists to catch. Rounded corners
# are the honest part of it: a 110x40 strip is nearly a fifth corner by area.
UNCOVERED_LIMIT = 0.06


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


def uncovered(path):
    """The fraction of the cell the widget left showing the wallpaper."""
    from PIL import Image

    with Image.open(path) as im:
        im = im.convert("RGB")
        pixels = im.width * im.height
        counts = im.getcolors(pixels * 2) or []
        magenta = sum(n for n, c in counts if c == (255, 0, 255))
        return magenta / pixels, im.size


def run(device, profile):
    name, size, density, font, note = profile
    was = display(device)
    started = time.time()
    raw = ROOT / "e2e" / "report" / ".raw" / name
    raw.mkdir(parents=True, exist_ok=True)
    for old in raw.glob("*.png"):
        old.unlink()
    try:
        apply_display(device, size, density, font)
        device.shell("am", "force-stop", PKG)
        device.shell("rm", "-rf", DEVICE_DIR)
        ran, out = device.instrument(TEST)
        device.adb("pull", DEVICE_DIR + "/.", str(raw))
    finally:
        apply_display(device, *was)

    shots = OUT / name
    shots.mkdir(parents=True, exist_ok=True)
    for old in shots.glob("*.png"):
        old.unlink()
    metrics = re.search(r"density=(\S+) fontScale=(\S+)", out)
    cells = []
    for png in sorted(raw.glob("*.png")):
        frac, dims = uncovered(png)
        downscale(png, shots / png.name, width=560)
        cells.append({
            "file": png.name,
            "px": f"{dims[0]}x{dims[1]}",
            "uncovered": frac,
            "ok": frac <= UNCOVERED_LIMIT,
        })

    bad = sum(1 for c in cells if not c["ok"])
    ok = ran and bool(cells) and not bad
    duration = time.time() - started
    print(f"{name:18s} {'PASS' if ok else 'FAIL'}  {duration:.0f}s  {len(cells)} cells"
          + (f"  {bad} not filling the cell" if bad else "") + f"  {device.serial}", flush=True)
    return {
        "profile": name, "note": note,
        "size": size or "device", "density": f"{density} dpi" if density else "device",
        "font": font, "reported": metrics.group(0) if metrics else "",
        "ok": ok, "duration": duration, "cells": cells,
        "log": "" if ran else "\n".join(out.splitlines()[-30:]),
    }


def render(runs):
    stamp = time.strftime("%Y-%m-%d %H:%M")
    passed = sum(1 for r in runs if r["ok"])
    worst = max((c["uncovered"] for r in runs for c in r["cells"]), default=0)

    rows = "\n".join(
        f'<tr><td><a href="#{r["profile"]}">{r["profile"]}</a></td>'
        f'<td>{r["size"]}</td><td>{r["density"]}</td><td>{r["font"]}x</td>'
        f'<td class="{"pass" if r["ok"] else "fail"}">{"PASS" if r["ok"] else "FAIL"}</td>'
        f'<td>{len(r["cells"])}</td><td>{r["duration"]:.0f}s</td><td>{r["note"]}</td></tr>'
        for r in runs
    )

    sections = []
    for r in runs:
        figures = "".join(
            f'<figure class="{"" if c["ok"] else "bad"}">'
            f'<img src="{r["profile"]}/{c["file"]}" loading="lazy">'
            f'<figcaption>{c["file"][:-4].replace("_", " &middot; ")}<br>'
            f'<span class="px">{c["px"]} px &middot; {c["uncovered"] * 100:.1f}% uncovered</span>'
            f'</figcaption></figure>'
            for c in r["cells"]
        )
        sections.append(
            f'<section id="{r["profile"]}">'
            f'<h2>{r["profile"]} '
            f'<span class="{"pass" if r["ok"] else "fail"}">{"PASS" if r["ok"] else "FAIL"}</span></h2>'
            f'<p>{r["note"]} &mdash; {r["size"]} at {r["density"]}, text {r["font"]}x. '
            f'<em>{r["reported"]}</em></p>'
            + (f'<pre>{r["log"]}</pre>' if r["log"] else "")
            + f'<div class="shots">{figures}</div></section>'
        )

    html = f"""<!doctype html>
<meta charset="utf-8">
<title>Weight Tracker &middot; widget sizing</title>
<style>
 body {{ font: 15px/1.5 system-ui, sans-serif; margin: 40px auto; max-width: 1180px; padding: 0 20px; color: #222; }}
 h1 {{ font-weight: 300; font-size: 34px; }} h2 {{ margin-top: 48px; }}
 table {{ border-collapse: collapse; width: 100%; }}
 td, th {{ border-bottom: 1px solid #e4e4e4; padding: 8px 10px; text-align: left; vertical-align: top; }}
 .pass {{ color: #257a4b; font-weight: 600; }} .fail {{ color: #91620d; font-weight: 600; }}
 .shots {{ display: flex; flex-wrap: wrap; gap: 16px; align-items: flex-end; }}
 figure {{ margin: 0; max-width: 280px; }}
 figure.bad img {{ outline: 3px solid #91620d; }}
 img {{ max-width: 280px; border: 1px solid #e4e4e4; border-radius: 10px; background: #101010; }}
 figcaption {{ font-size: 12px; color: #6b6b6b; text-align: center; }}
 .px {{ font-size: 11px; color: #9a9a9a; }}
 pre {{ background: #f6f6f6; border: 1px solid #e4e4e4; border-radius: 8px; padding: 12px; overflow-x: auto; font-size: 12px; }}
 .meta {{ color: #6b6b6b; }}
</style>
<h1>Weight Tracker &middot; widget sizing</h1>
<p class="meta">{stamp} &middot; {passed}/{len(runs)} profiles passed &middot; worst uncovered cell
{worst * 100:.1f}% (limit {UNCOVERED_LIMIT * 100:.0f}%, and rounded corners are most of it).<br>
Every widget composed at an explicit dp cell and painted over magenta, so whatever the widget did not
cover is visible as magenta. The same cells are rendered at each density below: dp become
pixels at the display's density, so density decides how large every bitmap the widgets draw actually is.</p>
<table><tr><th>Run</th><th>Resolution</th><th>Density</th><th>Text</th><th>Result</th>
<th>Cells</th><th>Time</th><th>What it adds</th></tr>{rows}</table>
{"".join(sections)}
"""
    OUT.mkdir(parents=True, exist_ok=True)
    (OUT / "index.html").write_text(html, encoding="utf-8")


def main():
    wanted = [a for a in sys.argv[1:] if not a.startswith("--")]
    chosen = [p for p in PROFILES if not wanted or p[0] in wanted]
    if not chosen:
        sys.exit(f"no profile matches {wanted}; known: {', '.join(p[0] for p in PROFILES)}")

    targets = devices()
    if "--skip-build" not in sys.argv:
        build_and_install(targets)
    runs = share_out(targets, chosen, run)

    render(runs)
    passed = sum(1 for r in runs if r["ok"])
    print(f"\n{passed}/{len(runs)} profiles passed - sheet: e2e/report/widget-sizing/index.html")
    sys.exit(0 if passed == len(runs) else 1)


if __name__ == "__main__":
    main()
