"""Close-up showcase clips for the page, from ShowcaseCapture's frames.

  python branding/make_showcase_fx.py <capture folder>

Every clip is graded, cropped to a wide cinematic frame and gets a small pixel-font tag. Also makes
the animated dry -> soaked wipes and the new section headers.
"""
import glob
import math
import os
import sys

import numpy as np
from PIL import Image, ImageDraw, ImageFilter

import make_branding as mb
import make_fx as fx
import style

OUT = fx.OUT
WIDTH = 900
ASPECT = 2.0  # width / height of the cinematic crop


def frames_of(folder, start=0, end=None, step=1):
    return sorted(glob.glob(os.path.join(folder, "*.png")))[start:end:step]


def cine_crop(im, focus=0.5):
    """Crop to the wide frame; focus picks where the band sits vertically (0 top, 1 bottom)."""
    w, h = im.size
    ch = int(w / ASPECT)
    top = int((h - ch) * focus)
    return im.crop((0, top, w, top + ch))


def tag(text):
    word = mb.render_word(text, 4, [(255, 255, 255)] * len(text), outline_px=2, depth_px=2)
    return word


def badge(frame, text, t, rec=False):
    """A pill label in the top-left corner; a blinking red dot for the time-lapse, a blue one otherwise."""
    if rec:
        dot = (240, 70, 70, 255) if int(t * 4) % 2 == 0 else (90, 30, 30, 255)
    else:
        dot = (110, 210, 255, 255)
    frame.alpha_composite(style.pill(text, 28, dot=dot), (16, 14))


def to_gif(frames, name, ms, quality=78):
    """Saves an animated WebP (much smaller than GIF at full colour and 20 fps)."""
    name = name.replace(".gif", ".webp")
    path = os.path.join(OUT, name)
    rgb = [f if f.mode == "RGBA" else f.convert("RGB") for f in frames]
    rgb[0].save(path, save_all=True, append_images=rgb[1:], duration=ms, loop=0, quality=quality, method=5)
    print(name, len(frames), "frames", os.path.getsize(path) // 1024, "KB")
    return path


def clip(files, name, label, ms=50, focus=0.5, warm=0.5, zoom=1.0, lift=1.0, rain=False, rec=False, hold_last=0):
    out = []
    n = len(files)
    for i, f in enumerate(files):
        im = Image.open(f).convert("RGB")
        if zoom != 1.0:
            w, h = im.size
            zw, zh = int(w / zoom), int(h / zoom)
            im = im.crop(((w - zw) // 2, (h - zh) // 2, (w + zw) // 2, (h + zh) // 2))
        im = cine_crop(im, focus).resize((WIDTH, int(WIDTH / ASPECT)), Image.LANCZOS)
        if lift != 1.0:
            im = fx.to_img(fx.to_np(im) ** (1 / lift) * min(1.25, lift))
        g = fx.grade(im, warm=warm, bloom=0.6, vignette=0.5, grain=0.0, seed=i).convert("RGBA")
        if rain:
            g.alpha_composite(fx.rain_layer(g.width, g.height, 55, i / n, 5, alpha=(25, 55)))
        badge(g, label, i / n * (n * ms / 1000), rec)
        out.append(style.framed(g, i / n))
    out += [out[-1]] * hold_last
    return to_gif(out, name, ms)


def wipe(before, after, name, label_a="DRY", label_b="SOAKED", focus=0.5, warm=0.5, frames=46, ms=60):
    """Animated before/after: a glowing line sweeps across, the soaked side follows it, then back."""
    def prep(p):
        im = cine_crop(Image.open(p).convert("RGB"), focus).resize((WIDTH, int(WIDTH / ASPECT)), Image.LANCZOS)
        return fx.grade(im, warm=warm, bloom=0.6, vignette=0.5, grain=0.0).convert("RGBA")
    a, b = prep(before), prep(after)
    w, h = a.size
    ta, tb = style.pill(label_a, 28, dot=(200, 170, 120, 255)), style.pill(label_b, 28, dot=(110, 210, 255, 255))
    out = []
    for i in range(frames):
        t = i / frames
        # ease in-out from left to right and back, pausing at each end
        k = 0.5 - 0.5 * math.cos(2 * math.pi * t)
        k = min(1.0, max(0.0, (k - 0.08) / 0.84))
        x = int(w * k)
        f = a.copy()
        if x > 0:
            f.paste(b.crop((0, 0, x, h)), (0, 0))
        glow = Image.new("RGBA", (w, h), (0, 0, 0, 0))
        gd = ImageDraw.Draw(glow)
        gd.rectangle([x - 6, 0, x + 6, h], (150, 220, 255, 120))
        glow = glow.filter(ImageFilter.GaussianBlur(6))
        f.alpha_composite(glow)
        ImageDraw.Draw(f).line([(x, 0), (x, h)], (235, 250, 255, 255), width=2)
        f.alpha_composite(tb, (14, h - tb.height - 12))
        f.alpha_composite(ta, (w - ta.width - 14, h - ta.height - 12))
        out.append(style.framed(f, t))
    return to_gif(out, name, ms)


def main(cap, jump_dir=None):
    os.makedirs(OUT, exist_ok=True)
    j = lambda *p: os.path.join(cap, *p)

    # Hero: the tracking shot of feet splashing through the puddle.
    clip(frames_of(j("feet_walk"), 0, 27), "sc_feet.gif", "STEP IN", ms=50, focus=0.62, warm=0.85)
    clip(frames_of(j("feet_run"), 0, 19), "sc_run.gif", "SPRINT", ms=60, focus=0.62, warm=0.85)
    jd = jump_dir or cap
    jump = frames_of(os.path.join(jd, "jump_close_before"))[-3:] + frames_of(os.path.join(jd, "jump_close")) + \
        frames_of(os.path.join(jd, "jump_close2"))[:42]
    clip(jump, "sc_jump.gif", "JUMP", ms=50, focus=0.6, warm=0.85, zoom=1.35)
    # Rain hitting the surface.
    clip(frames_of(j("rain_macro"), 0, 60), "sc_rain.gif", "RAIN", ms=50, focus=0.7, warm=0.6, rain=True)
    clip(frames_of(j("rain_night"), 0, 60), "sc_rain_night.gif", "NIGHT RAIN", ms=50, focus=0.7, warm=0.2, lift=1.35, rain=True)
    # Bark, walls and edges.
    clip(frames_of(j("bark"), 0, 90), "sc_bark.gif", "BARK", ms=50, focus=0.45, warm=0.5)
    clip(frames_of(j("bark_wide"), 0, 70), "sc_canopy.gif", "CANOPY", ms=50, focus=0.55, warm=0.5)
    clip(frames_of(j("wall"), 0, 90), "sc_wall.gif", "WALLS", ms=50, focus=0.5, warm=0.5, rain=True)
    clip(frames_of(j("edge"), 0, 60), "sc_edge.gif", "EDGES", ms=50, focus=0.6, warm=0.5)
    # Time-lapse of puddles forming.
    clip(frames_of(j("forming"), 0, None, 2), "sc_forming.gif", "TIME LAPSE", ms=110, focus=0.6, warm=0.5, rec=True, hold_last=8)
    # Dry -> soaked.
    wipe(j("form_dry.png"), j("form_wet.png"), "sc_wipe.gif", focus=0.6)
    # Night still.
    if os.path.exists(j("night_lanterns.png")):
        im = Image.open(j("night_lanterns.png")).convert("RGB")
        im = fx.to_img(fx.to_np(im) ** 0.8 * 1.15)
        fx.grade(im, warm=0.2).save(os.path.join(OUT, "sc_night.jpg"), quality=90)

    for text, n in [("STEP IN IT", "step"), ("WATCH IT POOL", "pool"), ("RAIN ON WATER", "rain"),
                    ("DRIP DRIP DRIP", "drip"), ("SOAKED EDGES", "edges"), ("AFTER DARK", "dark"),
                    ("SNOW & SAND", "snow_sand"), ("SHADERS", "shaders"), ("SETTINGS", "settings"),
                    ("REQUIREMENTS", "requirements")]:
        style.header(text, os.path.join(OUT, f"hd_{n}.webp"), size=84)


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2] if len(sys.argv) > 2 else None)


def snow_sand(cap):
    """Clips for the snow & sand section (from ShowcaseCapture's PUDDLES_SHOWCASE_ONLY=snowsand run)."""
    j = lambda *p: os.path.join(cap, *p)
    for m, warm in (("snow", 0.15), ("sand", 0.85)):
        label = m.upper()
        clip(frames_of(j(f"{m}_walk"), 0, 30), f"sc_{m}_walk.gif", f"{label} - WADE IN", ms=50, focus=0.62, warm=warm)
        clip(frames_of(j(f"{m}_run"), 0, 22), f"sc_{m}_run.gif", f"{label} - SPRINT", ms=55, focus=0.62, warm=warm)
        clip(frames_of(j(f"{m}_macro"), 0, 60), f"sc_{m}_macro.gif", label, ms=50, focus=0.65, warm=warm)
        im = cine_crop(Image.open(j(f"{m}_tracks.png")).convert("RGB"), 0.6).resize((WIDTH, int(WIDTH / ASPECT)), Image.LANCZOS)
        im = fx.grade(im, warm=warm, bloom=0.6, vignette=0.5, grain=0.0).convert("RGBA")
        badge(im, f"{label} - TRACKS", 0)
        style.framed(im, 0.3).save(os.path.join(OUT, f"sc_{m}_tracks.webp"), quality=86)
