"""Cinematic post-processing and animated page art for Puddles & Stuff.

  python branding/make_fx.py <capture folder>

Takes the shader-pack captures (see GalleryCapture's cinematic mode), grades them
(bloom, teal/orange split tone, vignette, light grain), and builds:
  - an animated banner (rain falling, title glints twinkling)
  - graded stills and GIFs for the page
  - animated section headers with a light sweep
"""
import glob
import os
import random
import sys

import numpy as np
from PIL import Image, ImageDraw, ImageFilter

import make_branding as mb

HERE = mb.HERE
ROOT = mb.ROOT
OUT = os.path.join(HERE, "fx")


def to_np(img):
    return np.asarray(img.convert("RGB"), dtype=np.float32) / 255.0


def to_img(a):
    return Image.fromarray((np.clip(a, 0, 1) * 255 + 0.5).astype(np.uint8))


def grade(img, warm=0.5, bloom=0.55, vignette=0.45, grain=0.018, seed=0):
    a = to_np(img)
    h, w, _ = a.shape
    # bloom: blurred highlights added back (screen)
    lum = a @ np.array([0.2126, 0.7152, 0.0722], np.float32)
    hi = np.clip((lum - 0.62) / 0.38, 0, 1)[..., None] * a
    hi_img = to_img(hi)
    b1 = to_np(hi_img.filter(ImageFilter.GaussianBlur(w / 160)))
    b2 = to_np(hi_img.filter(ImageFilter.GaussianBlur(w / 45)))
    glow = (b1 * 0.6 + b2 * 0.9) * bloom
    a = 1 - (1 - a) * (1 - glow)
    # gentle S-curve contrast
    a = a + 0.18 * (a - 0.5) * (1 - np.abs(2 * a - 1))
    # split tone: teal shadows, warm highlights
    lum = (a @ np.array([0.2126, 0.7152, 0.0722], np.float32))[..., None]
    shadow = np.array([0.0, 0.045, 0.07], np.float32) * (1 - lum) * 0.9
    light = np.array([0.06, 0.025, -0.03], np.float32) * lum * warm
    a = a + shadow + light
    # saturation
    lum = (a @ np.array([0.2126, 0.7152, 0.0722], np.float32))[..., None]
    a = lum + (a - lum) * 1.18
    # vignette
    yy, xx = np.mgrid[0:h, 0:w].astype(np.float32)
    d = np.sqrt(((xx - w / 2) / (w / 2)) ** 2 + ((yy - h / 2) / (h / 2)) ** 2)
    a = a * (1 - vignette * np.clip(d - 0.55, 0, 1) ** 1.6)[..., None]
    # grain
    rng = np.random.default_rng(seed)
    a = a + rng.normal(0, grain, (h, w, 1)).astype(np.float32)
    return to_img(a)


def rain_layer(w, h, drops, t, seed, angle=0.18, length=(18, 42), alpha=(40, 95)):
    """One frame of falling rain streaks; t in [0,1) loops seamlessly."""
    rnd = random.Random(seed)
    layer = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    for _ in range(drops):
        x0 = rnd.uniform(-0.2 * w, w)
        y0 = rnd.uniform(0, h)
        speed = rnd.choice((1, 2))
        ln = rnd.uniform(*length)
        y = (y0 + t * h * speed) % (h + ln) - ln
        x = x0 + (y - y0) * angle
        a = rnd.randint(*alpha)
        d.line([(x, y), (x + ln * angle, y + ln)], (210, 225, 255, a), width=2 if speed == 2 else 1)
    return layer


def save_gif(frames, path, ms):
    pal = [f.convert("RGB").quantize(colors=192, method=Image.Quantize.MEDIANCUT, dither=Image.Dither.NONE) for f in frames]
    pal[0].save(path, save_all=True, append_images=pal[1:], duration=ms, loop=0, optimize=True, disposal=1)
    return path


def title_layer(size):
    w, h = size
    top = mb.render_word("PUDDLES", 26, mb.WATER, outline_px=7, depth_px=10)
    bottom = mb.render_word("& STUFF", 17, [(255, 255, 255)] * 7, outline_px=6, depth_px=8)
    gap = 14
    y0 = (h - (top.height + gap + bottom.height)) // 2 - 4
    tp = ((w - top.width) // 2, y0)
    bp = ((w - bottom.width) // 2, y0 + top.height + gap)
    layer = Image.new("RGBA", size, (0, 0, 0, 0))
    shadow = Image.new("RGBA", size, (0, 0, 0, 0))
    for im, p in ((top, tp), (bottom, bp)):
        a = im.getchannel("A").point(lambda v: 140 if v else 0)
        shadow.paste(Image.new("RGBA", im.size, (5, 8, 30, 255)), (p[0] + 6, p[1] + 10), a)
    layer.alpha_composite(shadow.filter(ImageFilter.GaussianBlur(12)))
    layer.alpha_composite(top, tp)
    layer.alpha_composite(bottom, bp)
    return layer, [(top, tp), (bottom, bp)]


def glints(words, n, seed):
    rnd = random.Random(seed)
    pts = []
    for im, p in words:
        alpha = im.getchannel("A")
        tries = 0
        while len(pts) < n * (words.index((im, p)) + 1) and tries < 9000:
            tries += 1
            x, y = rnd.randrange(im.width), rnd.randrange(im.height)
            if alpha.getpixel((x, y)) == 255 and sum(im.getpixel((x, y))[:3]) > 330:
                pts.append((p[0] + x, p[1] + y, rnd.uniform(0, 1), rnd.randint(4, 8)))
    return pts


def banner(src, frames=24):
    bg = Image.open(src).convert("RGB")
    w, h = bg.size
    ch = int(w / 3)
    top = int((h - ch) * 0.62)
    bg = bg.crop((0, top, w, top + ch)).resize((1500, 500), Image.LANCZOS)
    bg = grade(bg.filter(ImageFilter.GaussianBlur(1.4)), warm=0.7, bloom=0.7, vignette=0.6)
    layer, words = title_layer(bg.size)
    pts = glints(words, 9, 3)
    out = []
    for i in range(frames):
        t = i / frames
        f = bg.convert("RGBA")
        f.alpha_composite(rain_layer(1500, 500, 160, t, 5))
        f.alpha_composite(layer)
        d = ImageDraw.Draw(f)
        for x, y, ph, r in pts:
            s = max(0.0, np.sin((t + ph) * 2 * np.pi))
            if s > 0.05:
                mb.sparkle(d, x, y, max(1, int(r * s)), int(255 * s))
        out.append(f)
    out[0].convert("RGB").save(os.path.join(OUT, "banner_still.png"), optimize=True)
    return save_gif(out, os.path.join(OUT, "banner.gif"), 70)


def header_sweep(text, name, frames=18):
    """The pixel section header with a bright light band sweeping across it, then a pause."""
    img = Image.open(mb.header(text, "tmp")).convert("RGBA")
    os.remove(os.path.join(HERE, "header_tmp.png"))
    w, h = img.size
    alpha = np.asarray(img.getchannel("A"), np.float32) / 255
    base = np.asarray(img, np.float32)
    out = []
    for i in range(frames):
        pos = -0.3 + 1.6 * i / (frames * 0.6)
        xx = np.arange(w, dtype=np.float32)[None, :] / w
        yy = np.arange(h, dtype=np.float32)[:, None] / h
        band = np.clip(1 - np.abs((xx + yy * 0.25) - pos) / 0.07, 0, 1) * 0.75
        a = base.copy()
        a[..., :3] = a[..., :3] + (255 - a[..., :3]) * (band * alpha)[..., None]
        f = Image.fromarray(a.astype(np.uint8), "RGBA")
        out.append(f)
    durs = [45] * frames
    durs[-1] = 1800
    # Transparent GIF (the pixel art has hard edges), so it sits on any page colour.
    pal = []
    for f in out:
        q = f.convert("RGB").quantize(colors=95)
        idx = np.asarray(q).copy()
        idx[np.asarray(f.getchannel("A")) < 128] = 95
        p = q.getpalette()[:95 * 3] + [0, 255, 0]
        img = Image.fromarray(idx.astype(np.uint8), "P")
        img.putpalette(p)
        img.info["transparency"] = 95
        pal.append(img)
    path = os.path.join(OUT, f"h_{name}.gif")
    pal[0].save(path, save_all=True, append_images=pal[1:], duration=durs, loop=0, transparency=95, disposal=2)
    return path


def gif_from_frames(folder, name, width, step=1, ms=60, rain=False, crop=None, warm=0.5):
    files = sorted(glob.glob(os.path.join(folder, "*.png")))[::step]
    out = []
    for i, f in enumerate(files):
        im = Image.open(f).convert("RGB")
        if crop:
            im = im.crop(crop)
        im = im.resize((width, int(im.height * width / im.width)), Image.LANCZOS)
        g = grade(im, warm=warm, grain=0.0, seed=i).convert("RGBA")
        if rain:
            g.alpha_composite(rain_layer(g.width, g.height, 60, i / len(files), 9, alpha=(25, 60)))
        out.append(g)
    return save_gif(out, os.path.join(OUT, name), ms)


def fireflies(w, h, n, t, seed):
    """Soft glowing motes drifting upward; t in [0,1) loops."""
    rnd = random.Random(seed)
    layer = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    for _ in range(n):
        x0, y0 = rnd.uniform(0, w), rnd.uniform(0, h)
        sp, ph, r = rnd.uniform(0.5, 1.0), rnd.uniform(0, 1), rnd.uniform(2, 5)
        y = (y0 - t * h * sp * 0.35) % h
        x = x0 + np.sin((t + ph) * 2 * np.pi) * 14
        a = int(150 * (0.5 + 0.5 * np.sin((t * 2 + ph) * 2 * np.pi)))
        d.ellipse([x - r, y - r, x + r, y + r], (255, 226, 160, a))
    return layer.filter(ImageFilter.GaussianBlur(2.2))


def banner2(src, frames=30):
    bg = Image.open(src).convert("RGB")
    w, h = bg.size
    ch = int(w / 3)
    top = int((h - ch) * 0.5)
    bg = bg.crop((0, top, w, top + ch)).resize((1500, 500), Image.LANCZOS)
    bg = grade(bg.filter(ImageFilter.GaussianBlur(1.0)), warm=0.8, bloom=0.8, vignette=0.65, grain=0.0)
    layer, words = title_layer(bg.size)
    pts = glints(words, 9, 3)
    out = []
    for i in range(frames):
        t = i / frames
        f = bg.convert("RGBA")
        f.alpha_composite(fireflies(1500, 500, 38, t, 4))
        f.alpha_composite(layer)
        d = ImageDraw.Draw(f)
        for x, y, ph, r in pts:
            s = max(0.0, float(np.sin((t + ph) * 2 * np.pi)))
            if s > 0.05:
                mb.sparkle(d, x, y, max(1, int(r * s)), int(255 * s))
        out.append(f)
    out[0].convert("RGB").save(os.path.join(OUT, "banner_still.png"), optimize=True)
    return save_gif(out, os.path.join(OUT, "banner.gif"), 80)


def ping_pong(folder, name, width, start=0, step=2, ms=70, warm=0.7):
    files = sorted(glob.glob(os.path.join(folder, "*.png")))[start::step]
    frames = []
    for i, f in enumerate(files):
        im = Image.open(f).convert("RGB").resize((width, int(900 * width / 1600)), Image.LANCZOS)
        frames.append(grade(im, warm=warm, grain=0.0))
    seq = frames + frames[-2:0:-1]
    return save_gif(seq, os.path.join(OUT, name), ms)


if __name__ == "__main__":
    os.makedirs(OUT, exist_ok=True)
    cap = sys.argv[1]
    for f in sorted(glob.glob(os.path.join(cap, "cine_*.png"))):
        name = os.path.basename(f)
        warm = 0.2 if "night" in name else 0.8 if "golden" in name or "dusk" in name else 0.5
        img = Image.open(f).convert("RGB")
        if "night" in name:
            a = to_np(img)
            img = to_img(a ** 0.8 * 1.15)  # lift the dark night shots
        grade(img, warm=warm, seed=len(name)).save(os.path.join(OUT, name.replace(".png", ".jpg")), quality=90)
    print(banner2(os.path.join(cap, "cine_golden_low1.png")))
    print(ping_pong(os.path.join(cap, "orbit"), "orbit.gif", 800))
    print(gif_from_frames(os.path.join(cap, "cine_rain"), "rain.gif", 800, rain=True, warm=0.6))
    jump = sorted(glob.glob(os.path.join(cap, "cine_jump_before", "*.png")))[-3:] + \
        sorted(glob.glob(os.path.join(cap, "cine_jump", "*.png"))) + sorted(glob.glob(os.path.join(cap, "cine_jump_land", "*.png")))[:26]
    tmp = os.path.join(cap, "_jump")
    os.makedirs(tmp, exist_ok=True)
    for i, f in enumerate(jump):
        Image.open(f).save(os.path.join(tmp, f"{i:04d}.png"))
    print(gif_from_frames(tmp, "jump.gif", 800, crop=(400, 260, 1200, 710), warm=0.7))
    for text, n in [("AT A GLANCE", "glance"), ("REFLECTIONS", "reflections"), ("DAY & NIGHT", "day_night"),
                    ("SPLASH", "splash"), ("A WET WORLD", "wet_world"), ("SNOW & SAND", "snow_sand"),
                    ("SHADERS", "shaders"), ("SETTINGS", "settings"), ("REQUIREMENTS", "requirements")]:
        print(header_sweep(text, n))
