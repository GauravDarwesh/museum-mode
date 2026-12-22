"""The screensaver frame: a painting in a dark mat with a thin bevel, 3840x2160. render.py turns it into a clip."""
import colorsys

import numpy as np
from PIL import Image, ImageDraw, ImageFilter

W, H = 3840, 2160
BEVEL = (78, 74, 66)          # the lit edge of a cut mat
SIDE, TOP, BOTTOM = 200, 150, 330   # mat in 4K pixels; the bottom holds the label


def mat_colour(im):
    """A dark mat that leans towards the painting: navy, green, olive, brown or wine, never pink or purple."""
    a = np.asarray(im.resize((96, 64)).convert("HSV"), dtype=np.float32)
    h, sat, val = a[..., 0] / 255 * 2 * np.pi, a[..., 1] / 255, a[..., 2] / 255
    w = sat * (0.25 + val)
    x, y = float((np.cos(h) * w).sum()), float((np.sin(h) * w).sum())
    deg = np.degrees(np.arctan2(y, x)) % 360
    strength = min(1.0, float(np.hypot(x, y) / a[..., 0].size) / 0.22)     # greyish or many-coloured paintings stay near charcoal
    if 235 < deg < 300: deg = 228
    elif deg >= 300: deg = 8
    r, g, b = colorsys.hls_to_rgb(deg / 360, 0.092, 0.10 + 0.24 * strength)
    k = 23.0 / (255 * (0.30 * r + 0.59 * g + 0.11 * b))                    # same darkness for every hue
    return tuple(int(round(min(40, c * 255 * k))) for c in (r, g, b))


def frame(src, crop=None):
    im = Image.open(src).convert("RGB")
    if crop: im = im.crop(tuple(round(c * s) for c, s in zip(crop, im.size * 2)))
    mat = mat_colour(im)
    bw, bh = W - 2 * SIDE, H - TOP - BOTTOM
    s = min(bw / im.width, bh / im.height)
    pw, ph = round(im.width * s), round(im.height * s)
    im = im.resize((pw, ph), Image.LANCZOS)
    x, y = (W - pw) // 2, TOP + (bh - ph) // 2
    out = Image.new("RGB", (W, H), mat)
    # soft shadow under the painting
    sh = Image.new("L", (W, H), 0)
    ImageDraw.Draw(sh).rectangle([x + 10, y + 14, x + pw + 10, y + ph + 14], fill=150)
    sh = sh.filter(ImageFilter.GaussianBlur(18))
    out.paste(tuple(c // 3 for c in mat), (0, 0), sh)
    d = ImageDraw.Draw(out)
    d.rectangle([x - 6, y - 6, x + pw + 5, y + ph + 5], outline=tuple((b + 3 * c) // 2 for b, c in zip(BEVEL, mat)), width=6)
    out.paste(im, (x, y))
    return out, {"mat": "#%02x%02x%02x" % mat, "x": x, "y": y, "w": pw, "h": ph}

