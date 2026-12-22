"""Turns the downloaded paintings into 4K clips for the TV, in art/tv/. Needs ffmpeg with libx265.
Usage: python3 art/render.py [NAME ...]        clips that are already made are skipped; delete one to make it again

Why clips? Most Android TVs draw apps at 1920x1080 and only play video at the panel's full 3840x2160.
"""
import json, os, subprocess, sys
from concurrent.futures import ProcessPoolExecutor
from PIL import Image
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, HERE)
import make, make_home, collection
Image.MAX_IMAGE_PIXELS = None

def wide(n):
    """The home screen fills the whole screen, which only suits wide paintings."""
    w, h = Image.open(os.path.join(HERE, "src", n + ".jpg")).size; l, t, r, b = collection.CROP.get(n, (0, 0, 1, 1))
    return n not in make_home.CUT and w * (r - l) / (h * (b - t)) >= 1.15

def job(a):
    kind, n, title = a
    out = os.path.join(HERE, "tv", kind, n); src = os.path.join(HERE, "src", n + ".jpg"); big = os.path.join(HERE, "src4k", n + ".jpg")
    artist, _, name = title.partition(" - "); crop = collection.CROP.get(n)
    if kind == "videos": im, meta = make.frame(src, crop)
    else: im, meta = make_home.frame(big if os.path.exists(big) else src, crop), {}
    meta.update(title=name, artist=artist)
    im.save(out + ".png", compress_level=1)
    # one 5-second block is encoded, then repeated once: the picture never changes
    subprocess.run(["ffmpeg", "-v", "error", "-y", "-framerate", "10", "-i", out + ".png", "-vf", "format=yuv420p,loop=loop=49:size=1:start=0",
                    "-frames:v", "50", "-c:v", "libx265", "-preset", "medium", "-crf", "14", "-pix_fmt", "yuv420p",
                    "-x265-params", "log-level=error:keyint=50:open-gop=0:pools=4", "-tag:v", "hvc1", "-an", out + ".one.mp4"], check=True)
    subprocess.run(["ffmpeg", "-v", "error", "-y", "-stream_loop", "1", "-i", out + ".one.mp4", "-c", "copy", "-tag:v", "hvc1", out + ".part.mp4"], check=True)
    os.remove(out + ".one.mp4"); os.remove(out + ".png")
    with open(out + ".json", "w", encoding="utf-8") as f: json.dump(meta, f)
    os.replace(out + ".part.mp4", out + ".mp4")
    return kind, name

if __name__ == "__main__":
    only = set(sys.argv[1:]); todo = []
    for d in ("videos", "home"): os.makedirs(os.path.join(HERE, "tv", d), exist_ok=True)
    for line in open(os.path.join(HERE, "list.tsv"), encoding="utf-8"):
        n, _, title = line.rstrip("\n").split("\t")
        if (only and n not in only) or not os.path.exists(os.path.join(HERE, "src", n + ".jpg")): continue
        for kind in ("videos", "home"):
            if (kind == "videos" or wide(n)) and not os.path.exists(os.path.join(HERE, "tv", kind, n + ".mp4")): todo.append((kind, n, title))
    print(len(todo), "clips to make", flush=True)
    with ProcessPoolExecutor(2) as ex:
        for r in ex.map(job, todo): print(*r, flush=True)
