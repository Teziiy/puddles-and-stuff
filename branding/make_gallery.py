"""Turns the raw capture (./gradlew runClientGameTest with PUDDLES_GALLERY_DIR set) into gallery/.

python branding/make_gallery.py <capture dir> [max_mb]
Stills are copied under readable names; frame folders become GIFs with one shared palette
(built from a montage of frames, so colours stay steady and the file stays small).
"""
import glob
import os
import shutil
import sys

from PIL import Image

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = sys.argv[1]
MAX_MB = float(sys.argv[2]) if len(sys.argv) > 2 else 4.9
OUT = os.path.join(ROOT, "gallery")
os.makedirs(OUT, exist_ok=True)

STILLS = [
    ("noon_clear_puddle0", "01_noon_puddle"),
    ("sunset_clear_puddle0", "02_sunset_puddle"),
    ("morning_rain_puddle0", "03_rain_puddle"),
    ("night_rain_puddle0", "04_night_puddle"),
    ("noon_clear_village", "05_village_after_rain"),
    ("sunset_rain_village", "06_village_rain_sunset"),
    ("noon_clear_puddle1", "07_puddles_in_village"),
    ("morning_clear_puddle0", "08_morning_puddle"),
    ("settings", "09_settings"),
]
for src, dst in STILLS:
    p = os.path.join(SRC, src + ".png")
    if os.path.exists(p):
        shutil.copy(p, os.path.join(OUT, dst + ".png"))


def frames(*folders):
    out = []
    for f in folders:
        out += sorted(glob.glob(os.path.join(SRC, f, "*.png")))
    return out


def gif(name, files, width, step=1, ms=66, crop=None):
    while True:
        ims = []
        for f in files[::step]:
            im = Image.open(f).convert("RGB")
            if crop:
                w, h = im.size
                cw, ch = int(w * crop), int(h * crop)
                im = im.crop(((w - cw) // 2, (h - ch) // 2, (w + cw) // 2, (h + ch) // 2))
            ims.append(im.resize((width, width * 9 // 16), Image.LANCZOS))
        sample = ims[:: max(1, len(ims) // 8)]
        montage = Image.new("RGB", (ims[0].width, ims[0].height * len(sample)))
        for i, im in enumerate(sample):
            montage.paste(im, (0, i * ims[0].height))
        pal = montage.quantize(colors=255, method=Image.Quantize.MEDIANCUT, kmeans=3)
        q = [im.quantize(palette=pal, dither=Image.Dither.NONE) for im in ims]
        path = os.path.join(OUT, name + ".gif")
        q[0].save(path, save_all=True, append_images=q[1:], duration=ms * step, loop=0, optimize=True)
        mb = os.path.getsize(path) / 1e6
        print(name, width, f"{mb:.2f} MB", len(q), "frames")
        if mb <= MAX_MB or width <= 480:
            return
        width -= 80


# Main GIF: jumping into the big puddle (cropped in a little so the puddle fills the frame).
jump = frames("jump_before", "jump", "jump_land")
gif("jump", jump, 800, crop=0.7)
gif("rain_ripples", frames("rain"), 800, crop=0.7)
