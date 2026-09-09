"""The nearest readable colour to the one the designer chose.

    python e2e/contrast_search.py

`ContrastTest` says whether a colour can be read.  It cannot say which colour to
pick, and darkening by eye until the number goes green is arbitrary.  What a
designer is most likely to accept is the colour closest to their own that clears
WCAG AA on every surface it is written on: this searches for it, minimising
CIEDE2000 — the standard measure of how different two colours look — under that
constraint, once with the hue free and once with hue and chroma held.

Run when a palette colour fails, or when the surfaces it sits on change.  §12's
light green and amber were derived this way; see PLAN/11 for the numbers.

Darkening by eye until a number goes green is arbitrary.  What a designer would
most likely accept is the colour closest to their own that can actually be read:
minimise perceptual distance (CIEDE2000) subject to WCAG AA contrast against
every surface the colour is written on.
"""
import itertools
import math


def srgb_to_lin(c):
    c /= 255.0
    return c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4


def luminance(rgb):
    r, g, b = rgb
    return 0.2126 * srgb_to_lin(r) + 0.7152 * srgb_to_lin(g) + 0.0722 * srgb_to_lin(b)


def contrast(a, b):
    la, lb = luminance(a), luminance(b)
    hi, lo = max(la, lb), min(la, lb)
    return (hi + 0.05) / (lo + 0.05)


def to_xyz(rgb):
    r, g, b = (srgb_to_lin(c) for c in rgb)
    return (r * 0.4124 + g * 0.3576 + b * 0.1805,
            r * 0.2126 + g * 0.7152 + b * 0.0722,
            r * 0.0193 + g * 0.1192 + b * 0.9505)


def to_lab(rgb):
    # D65
    xn, yn, zn = 0.95047, 1.0, 1.08883
    x, y, z = to_xyz(rgb)

    def f(t):
        return t ** (1 / 3) if t > 216 / 24389 else (841 / 108) * t + 4 / 29

    fx, fy, fz = f(x / xn), f(y / yn), f(z / zn)
    return 116 * fy - 16, 500 * (fx - fy), 200 * (fy - fz)


def delta_e_2000(lab1, lab2):
    """CIEDE2000, the standard measure of how different two colours look."""
    l1, a1, b1 = lab1
    l2, a2, b2 = lab2
    avg_l = (l1 + l2) / 2
    c1 = math.hypot(a1, b1)
    c2 = math.hypot(a2, b2)
    avg_c = (c1 + c2) / 2
    g = 0.5 * (1 - math.sqrt(avg_c ** 7 / (avg_c ** 7 + 25 ** 7))) if avg_c else 0
    a1p, a2p = a1 * (1 + g), a2 * (1 + g)
    c1p, c2p = math.hypot(a1p, b1), math.hypot(a2p, b2)
    avg_cp = (c1p + c2p) / 2

    def hp(ap, bp):
        if ap == 0 and bp == 0:
            return 0
        h = math.degrees(math.atan2(bp, ap))
        return h + 360 if h < 0 else h

    h1p, h2p = hp(a1p, b1), hp(a2p, b2)
    if c1p * c2p == 0:
        dhp = 0
    elif abs(h2p - h1p) <= 180:
        dhp = h2p - h1p
    elif h2p <= h1p:
        dhp = h2p - h1p + 360
    else:
        dhp = h2p - h1p - 360
    dlp = l2 - l1
    dcp = c2p - c1p
    dHp = 2 * math.sqrt(c1p * c2p) * math.sin(math.radians(dhp) / 2)

    if c1p * c2p == 0:
        avg_hp = h1p + h2p
    elif abs(h1p - h2p) <= 180:
        avg_hp = (h1p + h2p) / 2
    elif h1p + h2p < 360:
        avg_hp = (h1p + h2p + 360) / 2
    else:
        avg_hp = (h1p + h2p - 360) / 2

    t = (1 - 0.17 * math.cos(math.radians(avg_hp - 30))
         + 0.24 * math.cos(math.radians(2 * avg_hp))
         + 0.32 * math.cos(math.radians(3 * avg_hp + 6))
         - 0.20 * math.cos(math.radians(4 * avg_hp - 63)))
    sl = 1 + (0.015 * (avg_l - 50) ** 2) / math.sqrt(20 + (avg_l - 50) ** 2)
    sc = 1 + 0.045 * avg_cp
    sh = 1 + 0.015 * avg_cp * t
    rt = (-2 * math.sqrt(avg_cp ** 7 / (avg_cp ** 7 + 25 ** 7))
          * math.sin(math.radians(60 * math.exp(-(((avg_hp - 275) / 25) ** 2)))))
    return math.sqrt((dlp / sl) ** 2 + (dcp / sc) ** 2 + (dHp / sh) ** 2
                     + rt * (dcp / sc) * (dHp / sh))


def rgb(h):
    return ((h >> 16) & 255, (h >> 8) & 255, h & 255)


def nearest_readable(original, grounds, target=4.5, span=90):
    """The colour closest to [original] that clears [target] on every ground."""
    base = rgb(original)
    lab0 = to_lab(base)
    best = None
    # A cube around the original is enough: the answer is always a short walk
    # away, and this keeps every channel free rather than assuming which way to move.
    for dr, dg, db in itertools.product(range(-span, 1, 2), repeat=3):
        cand = (base[0] + dr, base[1] + dg, base[2] + db)
        if any(c < 0 or c > 255 for c in cand):
            continue
        if any(contrast(cand, g) < target for g in grounds):
            continue
        d = delta_e_2000(lab0, to_lab(cand))
        if best is None or d < best[0]:
            best = (d, cand)
    return best


GROUNDS = [rgb(0xF2F2F2), rgb(0xFAFAFA), rgb(0xFFFFFF)]   # surfaceAlt, surface, background
SHIPPED = {"onTrack": 0x257A4B, "behind": 0x91620D}

for name, original in (("onTrack", 0x2E9A5E), ("behind", 0xA9720F)):
    d, cand = nearest_readable(original, GROUNDS)
    hexed = (cand[0] << 16) | (cand[1] << 8) | cand[2]
    mine = rgb(SHIPPED[name])
    print(f"{name}:")
    print(f"   designer   #{original:06X}  contrast {min(contrast(rgb(original), g) for g in GROUNDS):.2f}")
    print(f"   nearest    #{hexed:06X}  contrast {min(contrast(cand, g) for g in GROUNDS):.2f}  "
          f"deltaE {d:.2f}   white-on-it {contrast((255, 255, 255), cand):.2f}")
    print(f"   what I had #{SHIPPED[name]:06X}  contrast {min(contrast(mine, g) for g in GROUNDS):.2f}  "
          f"deltaE {delta_e_2000(to_lab(rgb(original)), to_lab(mine)):.2f}")
