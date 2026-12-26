"""Renders every section 8 widget at every grid cell, at several densities.

    python3 e2e/widget_sizing.py                 # the whole matrix
    python3 e2e/widget_sizing.py --skip-build    # reuse the installed APKs
    python3 e2e/widget_sizing.py mdpi-240        # one density

`WidgetSizingTest` composes each widget at an explicit dp cell and paints it over
magenta, so anything the widget fails to cover shows up as magenta. That answers
what a launcher grid does to the composition. It does not answer what a *device*
does to it: dp become pixels at the display's density, the bitmaps the widgets
draw are sized in pixels, and `Render`'s pixel budget only bites on a dense
screen. So the same cells are rendered again at each density below, in every kind of
layout a widget has and in pounds, and the uncovered fraction of every PNG is measured
rather than eyeballed. The test itself fails on a text that is cut or covered.

Screens are put back the way they were found, in `finally`, the same as the
clock in run.py.
"""

import re
import sys
import time

from device import (FILES, PKG, ROOT, apply_display, arguments, build_and_install, contact_sheet,
                    devices, display, share_out)

OUT = ROOT / "e2e" / "report" / "widget-sizing"
TEST = "tech.idct.weighttracker.e2e.WidgetSizingTest#renderEveryWidgetAtEveryGridDensity"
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
    ("xhdpi-420-text200", "1080x2400", 420, 2.0,
     "2.625x with the reader's text at 2.0x: which figures are kept, and which make way"),
]

# Anything above this much magenta is the widget failing to fill the cell it was
# given, which is the whole fault the harness exists to catch. Rounded corners
# are the honest part of it: a 110x40 strip is nearly a fifth corner by area.
UNCOVERED_LIMIT = 0.06

# Pixels on the sheet for a dp of the widget: enough to read the smallest figure of a chart.
SHEET_SCALE = 1.5


def uncovered(im):
    """The fraction of the cell the widget left showing the wallpaper."""
    pixels = im.width * im.height
    counts = im.getcolors(pixels * 2) or []
    return sum(n for n, c in counts if c == (255, 0, 255)) / pixels


def tile(im, cell):
    """The picture of a cell at the same size on every sheet, whatever the density was."""
    from PIL import Image

    width, height = (round(int(dp) * SHEET_SCALE) for dp in cell.rsplit("-", 1)[1].split("x"))
    return im.resize((width, height), Image.LANCZOS)


def run(device, profile):
    from PIL import Image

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

    metrics = re.search(r"density=(\S+) fontScale=(\S+)", out)
    cells, tiles = [], []
    for png in sorted(raw.glob("*.png")):
        with Image.open(png) as im:
            im = im.convert("RGB")
        frac = uncovered(im)
        cells.append({"cell": png.stem, "uncovered": frac, "ok": frac <= UNCOVERED_LIMIT})
        tiles.append((png.stem if frac <= UNCOVERED_LIMIT else f"{png.stem}  NOT FILLED", tile(im, png.stem)))
    if tiles:
        # cells of one height side by side, or the sheet is mostly gaps
        tiles.sort(key=lambda named: (named[1].height, named[0]))
        contact_sheet(tiles, OUT / f"{name}.webp", width=3600)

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
        bare = ", ".join(f'{c["cell"]} ({c["uncovered"] * 100:.1f}%)' for c in r["cells"] if not c["ok"])
        sections.append(
            f'<section id="{r["profile"]}">'
            f'<h2>{r["profile"]} '
            f'<span class="{"pass" if r["ok"] else "fail"}">{"PASS" if r["ok"] else "FAIL"}</span></h2>'
            f'<p>{r["note"]} &mdash; {r["size"]} at {r["density"]}, text {r["font"]}x. '
            f'<em>{r["reported"]}</em></p>'
            + (f'<pre>{r["log"]}</pre>' if r["log"] else "")
            + (f'<p class="fail">Not filled: {bare}</p>' if bare else "")
            + f'<a href="{r["profile"]}.webp"><img src="{r["profile"]}.webp" loading="lazy"></a></section>'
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
 img {{ width: 100%; border: 1px solid #e4e4e4; }}
 pre {{ background: #f6f6f6; border: 1px solid #e4e4e4; border-radius: 8px; padding: 12px; overflow-x: auto; font-size: 12px; }}
 .meta {{ color: #6b6b6b; }}
</style>
<h1>Weight Tracker &middot; widget sizing</h1>
<p class="meta">{stamp} &middot; {passed}/{len(runs)} profiles passed &middot; worst uncovered cell
{worst * 100:.1f}% (limit {UNCOVERED_LIMIT * 100:.0f}%, and rounded corners are most of it).
Open a sheet to see it at full size.<br>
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
    wanted = arguments(__doc__, "--skip-build")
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
