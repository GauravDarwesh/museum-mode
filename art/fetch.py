"""Downloads the paintings in list.tsv from the museums that give them away.
Usage: python3 art/fetch.py [--4k] [NAME ...]

Art Institute of Chicago: up to 3000 pixels wide, which is the most they serve. Cleveland Museum of Art: 3400
pixels, or with --4k also the full-size original for the home screen (45 paintings, almost 7 GB of downloads, kept as
smaller 5200-pixel copies). Wikimedia Commons: 3840 pixels. Goes gently, one at a time, and carries on where it stopped.
"""
import json, os, subprocess, sys, time, urllib.parse
from PIL import Image
Image.MAX_IMAGE_PIXELS = None
HERE = os.path.dirname(os.path.abspath(__file__))
AGENT = "museum-mode/1.0 (open-source art TV)"

def curl(url, out=None, t=120):
    r = subprocess.run(["curl", "-sfL", "-m", str(t), "-A", AGENT, "-H", "AIC-User-Agent: " + AGENT, *(["-o", out] if out else []), url], capture_output=True)
    if r.returncode: raise OSError(f"curl {r.returncode}")
    return r.stdout

def save(url, path):
    curl(url, path + ".part"); Image.open(path + ".part").verify(); os.replace(path + ".part", path)

def get(name, source, big):
    src, src4k = (os.path.join(HERE, d, name + ".jpg") for d in ("src", "src4k"))
    where, _, key = source.partition(":")
    if where == "artic":
        if os.path.exists(src): return "have"
        base = "https://www.artic.edu/iiif/2/" + key
        save(f"{base}/full/{min(3000, json.loads(curl(base + '/info.json'))['width'])},/0/default.jpg", src)
    elif where == "commons":
        if os.path.exists(src): return "have"
        url = "https://commons.wikimedia.org/wiki/Special:FilePath/" + urllib.parse.quote(key)
        try: save(url + "?width=3840", src)
        except OSError: time.sleep(3); save(url, src)          # the original is smaller than that
    else:
        need4k = big and not os.path.exists(src4k)
        if os.path.exists(src) and not need4k: return "have"
        images = json.loads(curl("https://openaccess-api.clevelandart.org/api/artworks/" + key))["data"]["images"]
        if not os.path.exists(src): save(images["print"]["url"], src)
        if need4k and Image.open(src).width > Image.open(src).height and int(images["full"].get("filesize") or 0) < 400e6:
            tif = src4k + ".tif"
            try:
                curl(images["full"]["url"], tif, 1200)
                im = Image.open(tif).convert("RGB"); w = min(5200, im.width)
                im.resize((w, round(im.height * w / im.width)), Image.LANCZOS, reducing_gap=2).save(src4k + ".part", "JPEG", quality=95)
                os.replace(src4k + ".part", src4k)
            finally:
                if os.path.exists(tif): os.remove(tif)
    time.sleep(1); return "ok"

if __name__ == "__main__":
    big = "--4k" in sys.argv; only = set(sys.argv[1:]) - {"--4k"}; bad = []
    for d in ("src", "src4k"): os.makedirs(os.path.join(HERE, d), exist_ok=True)
    for line in open(os.path.join(HERE, "list.tsv"), encoding="utf-8"):
        name, source, title = line.rstrip("\n").split("\t")
        if only and name not in only: continue
        try: print(get(name, source, big), title, flush=True)
        except Exception as e: bad.append(name); print("FAILED", name, title, e, flush=True); time.sleep(5)
    if bad: sys.exit("Not downloaded (run this again later): " + " ".join(bad))
