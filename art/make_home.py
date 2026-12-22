"""The home screen frame: the painting fills 3840x2160, darker at the top and bottom where the words go."""
import numpy as np
from PIL import Image, ImageOps

CUT = {"c314445"}     # the riders' heads would be cut off full-screen
W, H = 3840, 2160


def frame(src, crop=None):
    """Full-bleed painting (cropped a touch to lose scan borders) with a soft dark gradient top and bottom."""
    im = Image.open(src).convert("RGB")
    if crop: im = im.crop(tuple(round(c * s) for c, s in zip(crop, im.size * 2)))
    cw, ch = int(im.width * 0.96), int(im.height * 0.96)
    im = im.crop(((im.width - cw) // 2, (im.height - ch) // 2, (im.width + cw) // 2, (im.height + ch) // 2))
    im = ImageOps.fit(im, (W, H), Image.LANCZOS, centering=(0.5, 0.45))
    a = np.asarray(im, dtype=np.float32)
    y = np.arange(H, dtype=np.float32)[:, None]
    x = np.arange(W, dtype=np.float32)[None, :]
    top = 1 - 0.62 * np.clip((H * 0.30 - y) / (H * 0.30), 0, 1) ** 1.4
    bottom = 1 - 0.86 * np.clip((y - H * 0.45) / (H * 0.55), 0, 1) ** 1.25
    corner = 1 - 0.25 * np.clip((W * 0.45 - x) / (W * 0.45), 0, 1) * np.clip((H * 0.35 - y) / (H * 0.35), 0, 1)
    out = a * (top * bottom * corner)[..., None]
    out += np.random.default_rng(7).normal(0, 1.1, out.shape)   # dither so gradients do not band
    return Image.fromarray(np.clip(out, 0, 255).astype(np.uint8))

