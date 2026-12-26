"""Photographs every screen of the app the way different readers have their phone set.

    python3 e2e/screens.py                    # every look
    python3 e2e/screens.py --skip-build       # reuse the installed APKs
    python3 e2e/screens.py text-200 small     # only these looks

A layout that fits is a layout that fits at one size, and the design cannot see the
reader's text setting, screen or theme. The app is full of `maxLines = 1` with an
ellipsis, which fails silently: the semantics tree still reports the whole string, so no
assertion can see it. A person looking at the pictures can. `ScreensTest` takes them, and
this lays them out, one sheet for each look.

`e2e/widget_sizing.py` is the same for the widgets. The display is put back in `finally`.
"""

import sys
import time

from device import (FILES, PKG, ROOT, apply_display, build_and_install, devices, display,
                    share_out)

OUT = ROOT / "e2e" / "report" / "screens"
TEST = "tech.idct.weighttracker.e2e.ScreensTest"
DEVICE_DIR = f"{FILES}/e2e"
TILE, COLUMNS = 300, 9

# name, screen, density, text size, night mode, and what it is there to prove
LOOKS = [
    ("phone", None, None, 1.0, "no", "as designed"),
    ("dark", None, None, 1.0, "yes", "the true black theme"),
    ("text-130", None, None, 1.3, "no", "the setting most people with larger text choose"),
    ("text-200", None, None, 2.0, "no", "the largest Android offers"),
    ("small", "720x1280", 360, 1.0, "no", "320 x 569 dp, the smallest phone still sold"),
    ("small-text-150", "720x1280", 360, 1.5, "no", "both squeezes at once"),
    ("tablet", "1600x2560", 320, 1.0, "no", "800 x 1280 dp"),
    ("tablet-wide", "2560x1600", 320, 1.0, "no",
     "1280 x 800 dp: from Android 16 a large screen ignores the app's request for portrait, "
     "and before that these are the pictures of the look above"),
]


def run_look(device, look):
    name, size, density, font, night, _ = look
    was = display(device)
    was_night = device.shell("cmd", "uimode", "night").strip().rsplit(" ", 1)[-1]
    raw = ROOT / "e2e" / "report" / ".raw" / f"screens-{name}"
    raw.mkdir(parents=True, exist_ok=True)
    for old in raw.glob("*.png"):
        old.unlink()
    started = time.time()
    try:
        apply_display(device, size, density, font)
        device.shell("cmd", "uimode", "night", night)
        device.shell("am", "force-stop", PKG)
        device.shell("rm", "-rf", DEVICE_DIR)
        ok, out = device.instrument(TEST)
        device.adb("pull", "-a", DEVICE_DIR + "/.", str(raw))
    finally:
        device.shell("cmd", "uimode", "night", was_night)
        apply_display(device, *was)
        device.shell("am", "force-stop", PKG)
    shots = sheet(raw, OUT / f"{name}.webp")
    print(f"{name:15s} {'ok  ' if ok else 'FAIL'}  {time.time() - started:.0f}s  {shots} pictures"
          f"  {device.serial}", flush=True)
    if not ok:
        print("\n".join(out.splitlines()[-40:]))
    return ok


def sheet(raw, out):
    """All pictures of one look on one page, each with its name above it."""
    from PIL import Image, ImageDraw

    tiles = []
    for png in sorted(raw.glob("*.png"), key=lambda p: p.stat().st_mtime):
        with Image.open(png) as im:
            tile = im.convert("RGB")
            tile.thumbnail((TILE * tile.width // min(tile.size), TILE * 9), Image.LANCZOS)
        tiles.append((png.stem.split("-", 1)[1], tile))
    if not tiles:
        return 0
    width, height = max(t.width for _, t in tiles) + 10, max(t.height for _, t in tiles) + 26
    columns = max(2, COLUMNS * (TILE + 10) // width)
    page = Image.new("RGB", (columns * width, -(-len(tiles) // columns) * height), "#b8c4d8")
    draw = ImageDraw.Draw(page)
    for i, (name, tile) in enumerate(tiles):
        x, y = i % columns * width + 5, i // columns * height
        draw.text((x, y + 6), name, fill="#000000")
        page.paste(tile, (x, y + 22))
    out.parent.mkdir(parents=True, exist_ok=True)
    page.save(out, quality=55, method=6)
    return len(tiles)


def main():
    names = [a for a in sys.argv[1:] if not a.startswith("--")]
    unknown = [n for n in names if n not in {look[0] for look in LOOKS}]
    if unknown:
        sys.exit(f"no such look: {', '.join(unknown)}")
    targets = devices()
    if "--skip-build" not in sys.argv:
        build_and_install(targets)
    looks = [look for look in LOOKS if not names or look[0] in names]
    ok = share_out(targets, looks, run_look)
    print(f"{sum(ok)}/{len(ok)} looks finished · {OUT}")
    sys.exit(0 if all(ok) else 1)


if __name__ == "__main__":
    main()
