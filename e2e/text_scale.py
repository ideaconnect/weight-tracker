"""Photographs every screen of the app at every text size a reader might choose.

    python e2e/text_scale.py                 # every scale
    python e2e/text_scale.py --skip-build    # reuse the installed APKs
    python e2e/text_scale.py 1.0 2.0         # only these scales

`e2e/widget_sizing.py` does this for the widgets, across densities and at 1.3x
text, and the reasoning carries over: a layout that fits is a layout that fits at
one size, and the reader's text setting is the one variable the design cannot
see. Type is asked for in sp and the host multiplies it before laying anything
out, so at 2.0x a comfortable row wraps, ellipsises, or pushes its neighbour off
the edge. The app is full of `maxLines = 1` with `TextOverflow.Ellipsis`, which
fails silently: the semantics tree still reports the whole string, so no
assertion can see it. A person looking at the pictures can.

`TextScaleTest` asserts what can be asserted — that each screen still arrives,
which at 2.0x is not nothing, since a row that overflows its constraints crashes
rather than clips. The rest is for the eye, laid out here scale by scale.

The font scale is put back in `finally`, the same as the clock in run.py and the
screen in widget_sizing.py.
"""

import html
import pathlib
import re
import subprocess
import sys
import time

ROOT = pathlib.Path(__file__).resolve().parents[1]
OUT = ROOT / "e2e" / "report" / "text-scale"
PKG = "tech.idct.weighttracker.debug"
RUNNER = f"{PKG}.test/androidx.test.runner.AndroidJUnitRunner"
TEST = "tech.idct.weighttracker.e2e.TextScaleTest"
DEVICE_DIR = f"/storage/emulated/0/Android/data/{PKG}/files/e2e"

# The scale, and what it is there to prove.
SCALES = [
    ("1.0", "as designed"),
    ("1.3", "the setting the widgets are already checked at"),
    ("1.5", "one notch further, where single-line rows start to give"),
    ("2.0", "the largest Android offers without accessibility sizes"),
]


def sh(*args, timeout=900):
    return subprocess.run(
        args, capture_output=True, text=True, timeout=timeout,
        encoding="utf-8", errors="replace",
    ).stdout


def adb(*args, timeout=900):
    return sh("adb", *args, timeout=timeout)


def build_and_install():
    print("building and installing app + test APKs ...")
    gradle = str(ROOT / ("gradlew.bat" if sys.platform == "win32" else "gradlew"))
    r = subprocess.run(
        [gradle, ":app:installDebug", ":app:installDebugAndroidTest", "-q"],
        cwd=ROOT, capture_output=True, text=True, timeout=1800,
    )
    if r.returncode != 0:
        print(r.stdout[-4000:])
        print(r.stderr[-4000:])
        sys.exit("install failed")


def current_scale():
    got = adb("shell", "settings", "get", "system", "font_scale").strip()
    return got if re.fullmatch(r"[\d.]+", got or "") else "1.0"


def run_scale(scale):
    adb("shell", "settings", "put", "system", "font_scale", scale)
    # The setting reaches a process on its next configuration change; a fresh
    # process is simpler to be sure of than a broadcast.
    adb("shell", "am", "force-stop", PKG)
    time.sleep(2)
    adb("shell", "rm", "-rf", DEVICE_DIR)

    out = adb(
        "shell", "am", "instrument", "-w",
        "-e", "class", TEST,
        "-e", "runId", "textscale",
        "-e", "codeSource", "generate",
        RUNNER,
    )
    ok = bool(re.search(r"OK \(\d+ test", out)) and "FAILURES" not in out

    into = OUT / scale
    into.mkdir(parents=True, exist_ok=True)
    for old in into.glob("*.png"):
        old.unlink()
    adb("pull", DEVICE_DIR + "/.", str(into))
    for png in into.glob("*.png"):
        downscale(png)
    shots = sorted(p.name for p in into.glob("*.png"))
    if not ok:
        print("\n".join(out.splitlines()[-25:]))
    return {"scale": scale, "ok": ok, "shots": shots}


def downscale(path, width=380):
    """Four scales side by side needs each of them narrow."""
    try:
        from PIL import Image
    except ImportError:
        return
    try:
        with Image.open(path) as im:
            if im.width <= width:
                return
            im = im.convert("RGB")
            im.thumbnail((width, width * 4), Image.LANCZOS)
            im.save(path, "PNG", optimize=True)
    except Exception:
        pass


def screen_name(filename):
    """"03-plan.png" -> "plan"."""
    return re.sub(r"^\d+-", "", filename)[:-4]


def render(runs):
    scales = [r["scale"] for r in runs]
    by_screen = {}
    for run in runs:
        for shot in run["shots"]:
            by_screen.setdefault(screen_name(shot), {})[run["scale"]] = f"{run['scale']}/{shot}"

    why = dict(SCALES)
    head = "".join(
        f"<th>{html.escape(s)}x<div class=note>{html.escape(why.get(s, ''))}</div></th>"
        for s in scales
    )
    rows = []
    for screen, shots in by_screen.items():
        cells = "".join(
            f"<td>{f'<img src=\"{shots[s]}\" loading=\"lazy\">' if s in shots else '—'}</td>"
            for s in scales
        )
        rows.append(f"<tr><th class=screen>{html.escape(screen)}</th>{cells}</tr>")

    failed = [r["scale"] for r in runs if not r["ok"]]
    banner = (
        f'<p class="bad">{", ".join(failed)}x did not finish — the screens below are '
        f'whatever was reached.</p>' if failed else
        '<p class="good">Every screen arrived at every size.</p>'
    )
    (OUT / "index.html").write_text(f"""<!doctype html>
<meta charset="utf-8"><title>Text scale</title>
<style>
 body {{ font: 14px/1.5 system-ui, sans-serif; margin: 24px; color: #121212; }}
 h1 {{ font-size: 20px; margin: 0 0 4px; }}
 p {{ color: #6b6b6b; max-width: 60em; }}
 .good {{ color: #257a4b; font-weight: 600; }}
 .bad {{ color: #91620d; font-weight: 600; }}
 table {{ border-collapse: collapse; margin-top: 18px; }}
 th, td {{ border: 1px solid #e4e4e4; padding: 8px; vertical-align: top; text-align: left; }}
 th.screen {{ position: sticky; left: 0; background: #fafafa; white-space: nowrap; }}
 .note {{ font-weight: 400; color: #6b6b6b; font-size: 12px; max-width: 16em; }}
 img {{ display: block; width: 380px; height: auto; border-radius: 6px; }}
</style>
<h1>Every screen at every text size</h1>
<p>Type is asked for in sp and the host multiplies it before laying anything out,
so the reader's text setting is the one variable the design cannot see. The app
uses <code>maxLines = 1</code> with an ellipsis in a good many rows, which fails
silently — the semantics tree still reports the whole string — so what is left is
to look. Generated by <code>e2e/text_scale.py</code>.</p>
{banner}
<table><tr><th class=screen>screen</th>{head}</tr>
{"".join(rows)}
</table>
""", encoding="utf-8")


def main():
    wanted = [a for a in sys.argv[1:] if not a.startswith("--")]
    scales = [s for s, _ in SCALES if not wanted or s in wanted]
    if not scales:
        sys.exit(f"no scale matches {wanted}; known: {', '.join(s for s, _ in SCALES)}")

    if "--skip-build" not in sys.argv:
        build_and_install()
    for setting in ("window_animation_scale", "transition_animation_scale", "animator_duration_scale"):
        adb("shell", "settings", "put", "global", setting, "0")

    was = current_scale()
    runs = []
    try:
        for scale in scales:
            print(f"{scale}x … ", end="", flush=True)
            run = run_scale(scale)
            runs.append(run)
            print(("ok  " if run["ok"] else "FAIL") + f"  {len(run['shots'])} screens")
    finally:
        adb("shell", "settings", "put", "system", "font_scale", was)
        adb("shell", "am", "force-stop", PKG)

    render(runs)
    good = sum(1 for r in runs if r["ok"])
    print(f"\n{good}/{len(runs)} scales · {OUT / 'index.html'}")
    sys.exit(0 if good == len(runs) else 1)


if __name__ == "__main__":
    main()
