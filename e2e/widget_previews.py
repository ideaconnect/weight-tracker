"""Draws the pictures the launcher shows in its own list of widgets.

    python3 e2e/widget_previews.py                 # on the first device
    python3 e2e/widget_previews.py --skip-build    # reuse the installed APKs

The widgets draw them, on the worked example of section 5: `WidgetPreviewArtTest`
paints each by day and by night, and this puts them into `res/drawable-xxhdpi` and
`res/drawable-night-xxhdpi`. Run it after a change to how a widget looks. The same
test fails while the pictures show something else than the widgets do.
"""

import sys
import tempfile
from pathlib import Path

from PIL import Image

from device import FILES, ROOT, arguments, build_and_install, devices

TEST = "tech.idct.weighttracker.e2e.WidgetPreviewArtTest"
RES = ROOT / "app" / "src" / "main" / "res"
FOLDERS = {"day": "drawable-xxhdpi", "night": "drawable-night-xxhdpi"}


def main():
    arguments(__doc__, "--skip-build")
    targets = devices()[:1]
    if "--skip-build" not in sys.argv:
        build_and_install(targets)
    device = targets[0]
    ran, out = device.instrument(f"{TEST}#paintThePreviews")
    if not ran:
        sys.exit(out)
    with tempfile.TemporaryDirectory(dir=ROOT / "app" / "build") as raw:
        device.adb("pull", f"{FILES}/widget-previews/.", raw)
        for png in sorted(Path(raw).glob("*.png")):
            look, name = png.stem.split("-", 1)
            folder = RES / FOLDERS[look]
            folder.mkdir(exist_ok=True)
            target = folder / f"{name}.webp"
            with Image.open(png) as image:
                image.save(target, lossless=True, quality=100, method=6)
            print(f"{target.relative_to(ROOT)}  {target.stat().st_size / 1024:.0f} kB")


if __name__ == "__main__":
    main()
