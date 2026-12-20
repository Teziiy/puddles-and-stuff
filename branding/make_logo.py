"""Animated logo for the page: the title letters are glass tanks with water sloshing inside,
drops swell under the words and fall into a puddle that mirrors the whole title, and rain
rings spread across it.

  python branding/make_logo.py [background image]
"""
import math
import os
import random
import sys

import numpy as np
from PIL import Image, ImageChops, ImageDraw, ImageFilter

import make_branding as mb
import make_fx as fx

W, H = 1400, 620
FRAMES = 44
MS = 55
SURFACE = 452  # y of the puddle's surface


def word_parts(text, cell, outline_px, depth_px, glass):
    """Static parts of a word: the shell (outline + extrusion + dark glass face) and the face mask."""
    shell = mb.render_word(text, cell, [glass] * len(text), outline_px, depth_px)
    pad = outline_px + depth_px + 2
    letters, _ = mb.text_cells(text)
    face = Image.new("L", shell.size, 0)
    for ch, xo in letters:
        if ch != " ":
            face.paste(255, (xo * cell, 0), mb.letter_mask(ch, cell, pad))
    return shell, face, pad


def water_fill(size, face, pad, cell, t, seed, level, colours):
    """The water inside the letters for time t: a sloshing surface line, foam, bubbles, a moving sheen."""
    w, h = size
    top, bottom = pad, pad + 7 * cell
    xs = np.arange(w, dtype=np.float32)
    ph = 2 * math.pi * t
    # Water line: two travelling waves plus a slow tilt that rocks back and forth.
    line = (top + (bottom - top) * level
            + cell * 0.8 * np.sin(xs / (cell * 2.6) - ph * 2 + seed)
            + cell * 0.25 * np.sin(xs / (cell * 1.1) + ph * 3 + seed * 2)
            + cell * 1.4 * math.sin(ph + seed) * (xs / w - 0.5) * 2)
    yy = np.arange(h, dtype=np.float32)[:, None]
    below = yy >= line[None, :]
    depth = np.clip((yy - line[None, :]) / (bottom - top), 0, 1)
    c0, c1 = np.array(colours[0], np.float32), np.array(colours[1], np.float32)
    rgb = c0[None, None, :] * (1 - depth[..., None]) + c1[None, None, :] * depth[..., None]
    # Caustic shimmer under the surface.
    caus = (np.sin(xs[None, :] / (cell * 0.7) + yy / (cell * 0.9) + ph * 2)
            * np.sin(xs[None, :] / (cell * 1.3) - yy / (cell * 0.6) - ph * 2))
    rgb += (np.clip(caus, 0, 1) ** 3 * 70)[..., None] * (1 - depth[..., None] * 0.6)
    alpha = np.where(below, 255, 0).astype(np.float32)
    # Foam: a bright band right on the surface.
    foam = np.clip(1 - np.abs(yy - line[None, :] - 1.5) / 3.2, 0, 1)
    rgb = rgb * (1 - foam[..., None]) + np.array([235, 250, 255], np.float32) * foam[..., None]
    alpha = np.maximum(alpha, foam * 255)
    img = Image.fromarray(np.dstack([np.clip(rgb, 0, 255), alpha]).astype(np.uint8), "RGBA")
    # Bubbles drifting up through the water.
    rnd = random.Random(seed * 101)
    d = ImageDraw.Draw(img)
    for _ in range(int(w / cell * 2.2)):
        bx = rnd.uniform(0, w)
        sp = rnd.choice((1, 2))
        by = bottom - ((rnd.random() + t * sp) % 1.0) * (bottom - top)
        if by < line[int(min(w - 1, max(0, bx)))] + 3:
            continue
        r = rnd.uniform(1.5, cell * 0.16)
        bx += math.sin((t * sp + rnd.random()) * 2 * math.pi) * 3
        d.ellipse([bx - r, by - r, bx + r, by + r], outline=(225, 248, 255, 200), width=2)
    img.putalpha(ImageChops.multiply(img.getchannel("A"), face))
    return img


def glass_shine(size, face, t, angle=0.45):
    """A diagonal light sweep across the glass, once per loop, plus a fixed soft highlight band."""
    w, h = size
    yy, xx = np.mgrid[0:h, 0:w].astype(np.float32)
    pos = (t * 1.6 - 0.3) * (w + h)
    band = np.clip(1 - np.abs(xx + yy * angle * 2 - pos) / 26, 0, 1) ** 1.5
    fixed = np.clip(1 - np.abs(yy - h * 0.3) / (h * 0.08), 0, 1) * 0.18
    a = np.clip(band * 0.75 + fixed, 0, 1) * (np.asarray(face, np.float32) / 255)
    img = Image.new("RGBA", size, (255, 255, 255, 0))
    img.putalpha(Image.fromarray((a * 255).astype(np.uint8)))
    return img


def drop_shape(d, x, y, r, stretch, col):
    """A teardrop: round bottom, pointed top."""
    d.ellipse([x - r, y - r, x + r, y + r], col)
    d.polygon([(x - r * 0.92, y - r * 0.3), (x + r * 0.92, y - r * 0.3), (x, y - r * (1.2 + stretch))], col)


def main(bg_path):
    bg = Image.open(bg_path).convert("RGB")
    bw, bh = bg.size
    ch = int(bw * H / W)
    top = max(0, int((bh - ch) * 0.45))
    bg = bg.crop((0, top, bw, top + ch)).resize((W, H), Image.LANCZOS)
    bg = fx.grade(bg.filter(ImageFilter.GaussianBlur(3.2)), warm=0.6, bloom=0.9, vignette=0.85, grain=0.0)
    a = fx.to_np(bg)
    a = a * 0.78  # a little darker, so the glowing water pops
    bg = fx.to_img(a)

    glass = (22, 40, 74)
    t_shell, t_face, t_pad = word_parts("PUDDLES", 25, 7, 11, glass)
    b_shell, b_face, b_pad = word_parts("& STUFF", 15, 6, 8, (60, 64, 92))
    gap = 6
    ty = 36
    tp = ((W - t_shell.width) // 2, ty)
    bp = ((W - b_shell.width) // 2, ty + t_shell.height + gap)
    words_bottom = bp[1] + b_shell.height

    # Drops hang under these columns of "& STUFF" and the outer legs of PUDDLES.
    b_alpha = np.asarray(b_face)
    cols = []
    for frac in (0.13, 0.43, 0.6, 0.86):
        x = int(b_shell.width * frac)
        ys = np.nonzero(b_alpha[:, x])[0]
        if len(ys):
            cols.append((bp[0] + x, bp[1] + int(ys.max()) + 2))
    t_alpha = np.asarray(t_face)
    for frac in (0.035, 0.965):
        x = int(t_shell.width * frac)
        ys = np.nonzero(t_alpha[:, x])[0]
        if len(ys):
            cols.append((tp[0] + x, tp[1] + int(ys.max()) + 2))
    rnd = random.Random(7)
    drips = [(x, y, rnd.random(), rnd.choice((1, 1, 2))) for x, y in cols]
    rain_rings = [(rnd.uniform(60, W - 60), rnd.uniform(SURFACE + 14, H - 30), rnd.random()) for _ in range(16)]

    shadow = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    for shell, p in ((t_shell, tp), (b_shell, bp)):
        m = shell.getchannel("A").point(lambda v: 170 if v else 0)
        shadow.paste(Image.new("RGBA", shell.size, (2, 6, 24, 255)), (p[0] + 8, p[1] + 14), m)
    shadow = shadow.filter(ImageFilter.GaussianBlur(16))

    # Soft glow behind the words, pulsing gently.
    glow_mask = Image.new("L", (W, H), 0)
    glow_mask.paste(t_face, tp, t_face)
    glow_mask.paste(b_face, bp, b_face)
    glow_mask = glow_mask.filter(ImageFilter.GaussianBlur(34))

    # The puddle's outline: overlapping ovals, soft edged, widest in the middle.
    surf_h = H - SURFACE
    pm = Image.new("L", (W, surf_h), 0)
    pd = ImageDraw.Draw(pm)
    for cx, cy, rx, ry in ((W * 0.5, surf_h * 0.75, W * 0.47, surf_h * 0.85), (W * 0.2, surf_h * 0.9, W * 0.2, surf_h * 0.6),
                           (W * 0.8, surf_h * 0.95, W * 0.22, surf_h * 0.62), (W * 0.36, surf_h * 0.5, W * 0.2, surf_h * 0.52),
                           (W * 0.66, surf_h * 0.55, W * 0.21, surf_h * 0.5)):
        pd.ellipse([cx - rx, cy - ry, cx + rx, cy + ry], 255)
    ramp = np.clip(np.arange(surf_h, dtype=np.float32) / 26.0, 0, 1)[:, None]
    puddle_mask = Image.fromarray((np.asarray(pm.filter(ImageFilter.GaussianBlur(10)), np.float32) * ramp).astype(np.uint8))

    out = []
    for i in range(FRAMES):
        t = i / FRAMES
        frame = bg.convert("RGBA")
        pulse = 0.55 + 0.2 * math.sin(2 * math.pi * t)
        frame.alpha_composite(Image.merge(
            "RGBA", (*Image.new("RGB", (W, H), (60, 170, 255)).split(), glow_mask.point(lambda v: int(v * pulse)))))
        frame.alpha_composite(shadow)

        title = Image.new("RGBA", (W, H), (0, 0, 0, 0))
        for shell, face, pad, cell, p, lvl, cols_, seed in (
            (t_shell, t_face, t_pad, 25, tp, 0.47, ((140, 232, 255), (24, 92, 210)), 1.0),
            (b_shell, b_face, b_pad, 15, bp, 0.5, ((170, 240, 255), (40, 120, 225)), 2.3),
        ):
            word = shell.copy()
            word.alpha_composite(water_fill(shell.size, face, pad, cell, t, seed, lvl, cols_))
            word.alpha_composite(glass_shine(shell.size, face, (t + seed * 0.13) % 1.0))
            title.alpha_composite(word, p)
        frame.alpha_composite(title)

        # ---- the puddle: mirrored title, rippled
        surf_h = H - SURFACE
        water = Image.new("RGBA", (W, surf_h), (8, 26, 48, 215))
        grad = np.linspace(0.55, 1.0, surf_h, dtype=np.float32)[:, None]
        wa = np.asarray(water).astype(np.float32)
        wa[..., 3] *= grad
        water = Image.fromarray(wa.astype(np.uint8), "RGBA")
        mirror_src = Image.new("RGBA", (W, H), (0, 0, 0, 0))
        mirror_src.alpha_composite(title)
        crop_top = max(0, words_bottom - surf_h * 2)
        mirror = mirror_src.crop((0, crop_top, W, words_bottom)).transpose(Image.FLIP_TOP_BOTTOM)
        mirror = mirror.resize((W, surf_h), Image.LANCZOS)
        m = np.asarray(mirror).copy()
        rows = np.arange(surf_h)
        shift = (np.sin(rows / 9.0 - t * 2 * math.pi * 3) * (1.0 + rows / surf_h * 5)
                 + np.sin(rows / 3.1 + t * 2 * math.pi * 5) * (rows / surf_h * 1.6)).astype(int)
        for r in range(surf_h):
            m[r] = np.roll(m[r], shift[r], axis=0)
        m = m.astype(np.float32)
        m[..., 3] *= np.linspace(0.75, 0.15, surf_h)[:, None]
        m[..., :3] = m[..., :3] * np.array([0.75, 0.9, 1.05])
        water.alpha_composite(Image.fromarray(np.clip(m, 0, 255).astype(np.uint8), "RGBA"))
        wd = ImageDraw.Draw(water)
        # highlight line along the near edge of the surface
        
        water.putalpha(ImageChops.multiply(water.getchannel("A"), puddle_mask))
        frame.alpha_composite(water, (0, SURFACE))

        # ---- rain rings across the puddle
        rings = Image.new("RGBA", (W, H), (0, 0, 0, 0))
        rd = ImageDraw.Draw(rings)
        for x, y, ph in rain_rings:
            k = (t * 2 + ph) % 1.0
            persp = 0.5 + 0.5 * (y - SURFACE) / surf_h
            rx = 6 + k * 70 * persp
            ry = rx * 0.26
            al = int(200 * (1 - k) ** 1.4)
            rd.ellipse([x - rx, y - ry, x + rx, y + ry], outline=(200, 240, 255, al), width=2)
            if k > 0.18:
                r2 = rx * 0.55
                rd.ellipse([x - r2, y - r2 * 0.26, x + r2, y + r2 * 0.26], outline=(200, 240, 255, al // 2), width=1)

        # ---- drips: swell, let go, fall, splash
        for x, y0, ph, sp in drips:
            k = (t * sp + ph) % 1.0
            fall_dist = SURFACE + 22 - y0
            if k < 0.45:  # swelling
                g = k / 0.45
                r = 2.5 + g * 7.5
                drop_shape(rd, x, y0 + r * 0.9, r, g * 1.6, (170, 235, 255, 235))
                rd.ellipse([x - r * 0.4, y0 + r * 0.4, x - r * 0.05, y0 + r * 0.8], (255, 255, 255, 220))
            elif k < 0.7:  # falling, speeding up
                g = (k - 0.45) / 0.25
                yy = y0 + 8 + fall_dist * g * g
                stretch = 1.0 + g * 2.0
                drop_shape(rd, x, yy, 9, stretch, (170, 235, 255, 240))
                rd.line([(x, yy - 8 - 30 * g), (x, yy - 8)], (200, 240, 255, int(110 * g)), width=3)
            else:  # rings and a little crown on the surface
                g = (k - 0.7) / 0.3
                sy = SURFACE + 22
                for n, lag in enumerate((0.0, 0.25, 0.5)):
                    gg = g - lag
                    if gg <= 0:
                        continue
                    rx = 8 + gg * 120
                    rd.ellipse([x - rx, sy - rx * 0.24, x + rx, sy + rx * 0.24],
                               outline=(215, 245, 255, int(230 * (1 - gg) ** 1.3)), width=3 - n)
                if g < 0.45:
                    c = g / 0.45
                    for j in range(7):
                        ang = math.pi * (0.12 + 0.76 * j / 6)
                        dx = math.cos(ang) * 34 * c
                        dy = -math.sin(ang) * 46 * c + 70 * c * c
                        rr = 3.2 * (1 - c) + 1
                        rd.ellipse([x + dx - rr, sy + dy - rr, x + dx + rr, sy + dy + rr], (220, 248, 255, int(240 * (1 - c))))
        frame.alpha_composite(rings)

        # ---- light rain over everything, and sparkles on the water line of the title
        frame.alpha_composite(fx.rain_layer(W, H, 110, t, 9, angle=0.12, length=(16, 36), alpha=(30, 80)))
        out.append(frame)

    os.makedirs(fx.OUT, exist_ok=True)
    out[0].convert("RGB").save(os.path.join(fx.OUT, "logo_still.png"), optimize=True)
    rgb = [f.convert("RGB") for f in out]
    webp = os.path.join(fx.OUT, "logo.webp")
    rgb[0].save(webp, save_all=True, append_images=rgb[1:], duration=MS, loop=0, quality=85, method=5)
    print(webp, os.path.getsize(webp) // 1024, "KB")
    small = [f.resize((1100, int(H * 1100 / W)), Image.LANCZOS) for f in out]
    pal = [f.convert("RGB").quantize(colors=256, method=Image.Quantize.MEDIANCUT, dither=Image.Dither.NONE) for f in small]
    path = os.path.join(fx.OUT, "logo.gif")
    pal[0].save(path, save_all=True, append_images=pal[1:], duration=MS, loop=0, optimize=True, disposal=1)
    print(path, os.path.getsize(path) // 1024, "KB")


if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) > 1 else os.path.join(fx.OUT, "cine_golden_low1.jpg"))
