"""Draws the charts over a matrix of plans, near and far, early and late.

    python3 e2e/chart_matrix.py                 # build, install, draw
    python3 e2e/chart_matrix.py --skip-build    # reuse the installed APKs

`ChartMatrixTest` holds the plans and draws the home chart and both widget charts for
each. This puts them on one sheet, because whether a chart can be read is a question
for the eye. Run it after touching the framing or the scale of either chart.
"""

import sys

from device import FILES, PKG, ROOT, arguments, build_and_install, devices

OUT = ROOT / "e2e" / "report" / "chart-matrix"
TEST = "tech.idct.weighttracker.e2e.ChartMatrixTest"
DEVICE_DIR = f"{FILES}/chart-matrix"
COLUMNS = 3
TILE = 620


def sheet(pictures, out):
    from PIL import Image

    tiles = []
    for picture in pictures:
        with Image.open(picture) as im:
            tiles.append(im.convert("RGB").resize((TILE, round(im.height * TILE / im.width))))
    height = max(t.height for t in tiles) + 16
    rows = -(-len(tiles) // COLUMNS)
    page = Image.new("RGB", (COLUMNS * (TILE + 16), rows * height), "#cccccc")
    for i, tile in enumerate(tiles):
        page.paste(tile, (i % COLUMNS * (TILE + 16), i // COLUMNS * height))
    page.save(out, optimize=True)


def main():
    arguments(__doc__, "--skip-build")
    device = devices()[0]
    if "--skip-build" not in sys.argv:
        build_and_install([device])
    with device.test_settings():
        device.shell("am", "force-stop", PKG)
        ok, out = device.instrument(TEST)
    if not ok:
        sys.exit("\n".join(out.splitlines()[-40:]))
    raw = ROOT / "e2e" / "report" / ".raw" / "chart-matrix"
    raw.mkdir(parents=True, exist_ok=True)
    for old in raw.glob("*.png"):
        old.unlink()
    device.adb("pull", DEVICE_DIR + "/.", str(raw))
    pictures = sorted(raw.glob("*.png"))
    OUT.mkdir(parents=True, exist_ok=True)
    sheet(pictures, OUT / "sheet.png")
    print(f"{len(pictures)} plans drawn: {OUT / 'sheet.png'}")


if __name__ == "__main__":
    main()
