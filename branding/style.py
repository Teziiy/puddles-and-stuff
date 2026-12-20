"""Shared look for the page art: liquid-filled lettering, animated headers, framed clips, pill labels.

Fonts: Gill Sans Ultra Bold Condensed for titles and headers (chunky and round, room for the water
inside), Segoe UI Black for small labels. Both ship with Windows.
"""
import math
import os
import random

import numpy as np
from PIL import Image, ImageChops, ImageDraw, ImageFilter, ImageFont

FONTS = "C:/Windows/Fonts/"
TITLE_FONT = FONTS + "GILLUBCD.TTF"
UI_FONT = FONTS + "seguibl.ttf"

OUTLINE = (14, 20, 46)


def font(path, size):
    return ImageFont.truetype(path, size)


def text_mask(text, size, path=TITLE_FONT, pad=0, tracking=0):
    """Antialiased mask of the text, cropped to its ink plus pad on every side."""
    f = font(path, size)
    widths = [f.getlength(c) for c in text]
    w = int(sum(widths) + tracking * (len(text) - 1)) + size
    h = int(size * 1.6)
    m = Image.new("L", (w, h), 0)
    d = ImageDraw.Draw(m)
    x = size * 0.3
    for c, cw in zip(text, widths):
        d.text((x, size * 0.15), c, font=f, fill=255)
        x += cw + tracking
    box = m.getbbox()
    m = m.crop(box)
    out = Image.new("L", (m.width + pad * 2, m.height + pad * 2), 0)
    out.paste(m, (pad, pad))
    return out


def grow(mask, px):
    """Round dilation by px (blur + threshold, much faster than a big MaxFilter)."""
    if px <= 0:
        return mask
    b = mask.filter(ImageFilter.GaussianBlur(px * 0.55))
    a = np.asarray(b, np.float32)
    a = np.clip((a - 8) * 6, 0, 255)
    return Image.fromarray(a.astype(np.uint8))


def shift(mask, dx, dy):
    out = Image.new("L", mask.size, 0)
    out.paste(mask, (dx, dy))
    return out


class LiquidText:
    """Text drawn as thick glass letters with water sloshing inside; call frame(t) for t in [0, 1)."""

    def __init__(self, text, size, outline=None, depth=None, level=0.5, seed=0.0, path=TITLE_FONT,
                 tracking=0, water=((150, 236, 255), (26, 98, 214)), glass=(18, 34, 70), glow=0):
        self.outline = outline if outline is not None else max(3, size // 18)
        self.depth = depth if depth is not None else max(2, size // 14)
        pad = self.outline + self.depth + 4 + glow
        self.face = text_mask(text, size, path, pad, tracking)
        self.size = self.face.size
        self.level, self.seed, self.water, self.glass = level, seed, water, glass
        w, h = self.size
        fa = np.asarray(self.face, np.float32) / 255
        ys = np.nonzero(fa.max(axis=1) > 0.5)[0]
        self.top, self.bottom = int(ys.min()), int(ys.max())
        # Extrusion straight down, getting darker with depth.
        self.base = Image.new("RGBA", self.size, (0, 0, 0, 0))
        solid = self.face.copy()
        for s in range(1, self.depth + 1):
            solid = ImageChops.lighter(solid, shift(self.face, 0, s))
        ring = grow(solid, self.outline)
        self.base.paste(Image.new("RGBA", self.size, OUTLINE + (255,)), (0, 0), ring)
        for s in range(self.depth, 0, -1):
            k = 0.35 + 0.25 * (1 - s / self.depth)
            col = tuple(int(c * k) for c in water[1])
            self.base.paste(Image.new("RGBA", self.size, col + (255,)), (0, s), self.face)
        # Glass interior: dark, a touch lighter at the top.
        g = np.zeros((h, w, 4), np.float32)
        yy = np.arange(h, dtype=np.float32)[:, None]
        v = np.clip((yy - self.top) / max(1, self.bottom - self.top), 0, 1)
        g[..., 0] = glass[0] * (1.25 - 0.45 * v)
        g[..., 1] = glass[1] * (1.25 - 0.45 * v)
        g[..., 2] = glass[2] * (1.25 - 0.45 * v)
        g[..., 3] = 255
        glass_img = Image.fromarray(np.clip(g, 0, 255).astype(np.uint8), "RGBA")
        self.base.paste(glass_img, (0, 0), self.face)
        # Bevel: bright rim along the top edges of every letter, shade along the bottom.
        top_edge = ImageChops.subtract(self.face, shift(self.face, 0, max(2, size // 40)))
        bot_edge = ImageChops.subtract(self.face, shift(self.face, 0, -max(2, size // 40)))
        self.rim = Image.new("RGBA", self.size, (255, 255, 255, 0))
        self.rim.putalpha(top_edge.point(lambda a: int(a * 0.85)))
        self.shade = Image.new("RGBA", self.size, (0, 0, 20, 0))
        self.shade.putalpha(bot_edge.point(lambda a: int(a * 0.5)))
        # A soft glossy band across the upper third of the glass.
        gl = np.clip(1 - np.abs(yy - (self.top + (self.bottom - self.top) * 0.22)) / ((self.bottom - self.top) * 0.12), 0, 1) * 0.22
        gl = np.repeat(gl, w, axis=1) * fa
        self.gloss = Image.new("RGBA", self.size, (255, 255, 255, 0))
        self.gloss.putalpha(Image.fromarray((gl * 255).astype(np.uint8)))
        rnd = random.Random(int(seed * 1000) + 7)
        self.bubbles = [(rnd.uniform(0, w), rnd.random(), rnd.choice((1, 2)), rnd.uniform(1.5, max(2.5, size / 26)), rnd.random())
                        for _ in range(int(w / max(8, size / 4)))]

    def water_layer(self, t):
        w, h = self.size
        top, bottom = self.top, self.bottom
        span = bottom - top
        xs = np.arange(w, dtype=np.float32)
        ph = 2 * math.pi * t
        s = self.seed
        line = (top + span * self.level
                + span * 0.07 * np.sin(xs / (span * 0.55) - ph * 2 + s)
                + span * 0.035 * np.sin(xs / (span * 0.21) + ph * 3 + s * 2)
                + span * 0.12 * math.sin(ph + s) * (xs / w - 0.5) * 2)
        yy = np.arange(h, dtype=np.float32)[:, None]
        depth = np.clip((yy - line[None, :]) / np.maximum(1, bottom - line[None, :]), 0, 1)
        c0, c1 = np.array(self.water[0], np.float32), np.array(self.water[1], np.float32)
        rgb = c0 * (1 - depth[..., None]) + c1 * depth[..., None]
        caus = (np.sin(xs[None, :] / (span * 0.09) + yy / (span * 0.11) + ph * 2)
                * np.sin(xs[None, :] / (span * 0.16) - yy / (span * 0.08) - ph * 2))
        rgb = rgb + (np.clip(caus, 0, 1) ** 3 * 60)[..., None] * (1 - depth[..., None] * 0.6)
        alpha = (yy >= line[None, :]).astype(np.float32) * 255
        foam = np.clip(1 - np.abs(yy - line[None, :] - 1.0) / max(2.0, span * 0.025), 0, 1)
        rgb = rgb * (1 - foam[..., None]) + np.array([240, 252, 255], np.float32) * foam[..., None]
        alpha = np.maximum(alpha, foam * 255)
        img = Image.fromarray(np.dstack([np.clip(rgb, 0, 255), alpha]).astype(np.uint8), "RGBA")
        d = ImageDraw.Draw(img)
        for bx, ph0, sp, r, wob in self.bubbles:
            by = bottom - ((ph0 + t * sp) % 1.0) * span
            x = bx + math.sin((t * sp + wob) * 2 * math.pi) * r
            if by < line[int(min(w - 1, max(0, x)))] + r + 1:
                continue
            d.ellipse([x - r, by - r, x + r, by + r], outline=(230, 250, 255, 210), width=max(1, int(r / 2.5)))
        img.putalpha(ImageChops.multiply(img.getchannel("A"), self.face))
        return img

    def sweep(self, t):
        w, h = self.size
        yy, xx = np.mgrid[0:h, 0:w].astype(np.float32)
        pos = (t * 1.7 - 0.35) * (w + h * 0.5)
        band = np.clip(1 - np.abs(xx + yy * 0.5 - pos) / max(10, h * 0.12), 0, 1) ** 1.5 * 0.7
        img = Image.new("RGBA", self.size, (255, 255, 255, 0))
        img.putalpha(Image.fromarray((band * np.asarray(self.face, np.float32)).astype(np.uint8)))
        return img

    def frame(self, t, sweep=True):
        img = self.base.copy()
        img.alpha_composite(self.water_layer(t))
        img.alpha_composite(self.gloss)
        img.alpha_composite(self.shade)
        img.alpha_composite(self.rim)
        if sweep:
            img.alpha_composite(self.sweep(t))
        return img


def save_webp(frames, path, ms, quality=82, lossless=False):
    frames[0].save(path, save_all=True, append_images=frames[1:], duration=ms, loop=0, quality=quality,
                   method=5, lossless=lossless)
    print(os.path.basename(path), len(frames), "frames", os.path.getsize(path) // 1024, "KB")
    return path


def ripple_divider(width, height, t, color=(120, 210, 255)):
    """A thin line that fades out at both ends, with rings spreading from two points along it."""
    img = Image.new("RGBA", (width, height), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    cy = height // 2
    for x in range(width):
        f = 1 - abs(x / width * 2 - 1)
        d.line([(x, cy - 1), (x, cy + 1)], color + (int(230 * f ** 0.7),))
    for i, cx in enumerate((width * 0.12, width * 0.88)):
        for lag in (0.0, 0.33, 0.66):
            k = (t + lag + i * 0.17) % 1.0
            rx = 4 + k * width * 0.07
            ry = rx * 0.28
            d.ellipse([cx - rx, cy - ry, cx + rx, cy + ry], outline=(200, 240, 255, int(255 * (1 - k) ** 1.3)), width=2)
    return img


def header(text, path, frames=24, ms=90, size=74, width=900):
    """Animated section header: liquid lettering over a ripple divider, with a soft glow."""
    lt = LiquidText(text, size, level=0.48, seed=len(text) * 0.7, glow=14)
    w, h = lt.size
    H = h + 26
    glow_mask = grow(lt.face, 6).filter(ImageFilter.GaussianBlur(14))
    out = []
    for i in range(frames):
        t = i / frames
        img = Image.new("RGBA", (width, H), (0, 0, 0, 0))
        img.alpha_composite(ripple_divider(width, 40, t), (0, H - 30))
        x = (width - w) // 2
        pulse = 0.5 + 0.15 * math.sin(2 * math.pi * t)
        glow = Image.merge("RGBA", (*Image.new("RGB", lt.size, (60, 170, 255)).split(), glow_mask.point(lambda v: int(v * pulse))))
        img.alpha_composite(glow, (x, 0))
        img.alpha_composite(lt.frame(t), (x, 0))
        out.append(img)
    return save_webp(out, path, ms, quality=78)


def pill(text, size=22, dot=None, fg=(255, 255, 255), bg=(10, 16, 34, 185), border=(120, 210, 255, 200)):
    """A rounded label: dark translucent pill, thin water-blue border, bold text."""
    f = font(UI_FONT, size)
    tw = int(f.getlength(text))
    padx, h = int(size * 0.75), int(size * 1.7)
    dw = int(size * 0.9) if dot else 0
    w = tw + padx * 2 + dw
    img = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    d.rounded_rectangle([0, 0, w - 1, h - 1], radius=h // 2, fill=bg, outline=border, width=2)
    x = padx
    if dot:
        r = size * 0.28
        d.ellipse([x, h / 2 - r, x + r * 2, h / 2 + r], dot)
        x += dw
    d.text((x, h / 2), text, font=f, fill=fg, anchor="lm")
    return img


def framed(img, t, radius=22, border=4, margin=14):
    """Rounded corners, a gradient border with a light running around it, and a soft outer glow."""
    w, h = img.size
    W, H = w + margin * 2, h + margin * 2
    out = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    rect = Image.new("L", (W, H), 0)
    ImageDraw.Draw(rect).rounded_rectangle([margin - border, margin - border, margin + w + border - 1, margin + h + border - 1],
                                           radius=radius + border, fill=255)
    glow = rect.filter(ImageFilter.GaussianBlur(margin * 0.45)).point(lambda v: int(v * 0.55))
    out.alpha_composite(Image.merge("RGBA", (*Image.new("RGB", (W, H), (40, 150, 255)).split(), glow)))
    # Border: hue sweeps from cyan to deep blue around the frame, with a bright spot travelling along it.
    yy, xx = np.mgrid[0:H, 0:W].astype(np.float32)
    ang = (np.arctan2(yy - H / 2, (xx - W / 2) * H / W) / (2 * np.pi) + 0.5)
    c0, c1 = np.array([120, 230, 255], np.float32), np.array([40, 90, 230], np.float32)
    mix = 0.5 + 0.5 * np.sin(ang * 2 * np.pi * 2)
    col = c0 * mix[..., None] + c1 * (1 - mix[..., None])
    spot = np.clip(1 - np.abs(((ang - t) + 0.5) % 1.0 - 0.5) / 0.07, 0, 1) ** 2
    col = col + (255 - col) * spot[..., None]
    border_img = Image.fromarray(np.dstack([np.clip(col, 0, 255), np.full((H, W), 255, np.float32)]).astype(np.uint8), "RGBA")
    out.paste(border_img, (0, 0), rect)
    inner = Image.new("L", (W, H), 0)
    ImageDraw.Draw(inner).rounded_rectangle([margin, margin, margin + w - 1, margin + h - 1], radius=radius, fill=255)
    out.paste(img.convert("RGBA"), (margin, margin), inner.crop((margin, margin, margin + w, margin + h)))
    # A faint glassy highlight along the top inside edge.
    hl = Image.new("RGBA", (W, H), (255, 255, 255, 0))
    hd = ImageDraw.Draw(hl)
    hd.rounded_rectangle([margin, margin, margin + w - 1, margin + h - 1], radius=radius, outline=(255, 255, 255, 60), width=2)
    out.alpha_composite(hl)
    return out


SNOW = {"top": (255, 255, 255), "bottom": (196, 222, 246), "fall": (255, 255, 255), "glass": (26, 40, 70)}
SAND = {"top": (252, 222, 150), "bottom": (200, 138, 66), "fall": (240, 205, 140), "glass": (54, 36, 22)}


def material_fill(lt, t, mat, seed, xmask=None):
    """A heap of snow or sand inside the glass letters: lumpy surface, grain, glints, and flakes or
    grains falling through the empty glass above it."""
    w, h = lt.size
    top, bottom = lt.top, lt.bottom
    span = bottom - top
    rnd = np.random.default_rng(int(seed * 100))
    xs = np.arange(w, dtype=np.float32)
    line = (top + span * 0.42
            + span * 0.06 * np.sin(xs / (span * 0.33) + seed)
            + span * 0.03 * np.sin(xs / (span * 0.12) + seed * 3)
            + span * 0.015 * math.sin(2 * math.pi * t) * np.sin(xs / (span * 0.5)))
    yy = np.arange(h, dtype=np.float32)[:, None]
    depth = np.clip((yy - line[None, :]) / np.maximum(1, bottom - line[None, :]), 0, 1)
    c0, c1 = np.array(mat["top"], np.float32), np.array(mat["bottom"], np.float32)
    rgb = c0 * (1 - depth[..., None]) + c1 * depth[..., None]
    grain = rnd.normal(0, 9 if mat is SAND else 4, (h, w, 1)).astype(np.float32)
    rgb = rgb + grain
    if mat is SAND:
        # wind ripples across the dune
        rip = np.sin((xs[None, :] * 0.35 + yy * 1.1) / (span * 0.05))
        rgb = rgb - ((np.clip(rip, 0.7, 1) - 0.7) * 50)[..., None]
    # crisp lit rim on the surface
    rim = np.clip(1 - np.abs(yy - line[None, :] - 1.5) / 2.5, 0, 1)
    rgb = rgb * (1 - rim[..., None] * 0.6) + 255 * rim[..., None] * 0.6
    alpha = (yy >= line[None, :]).astype(np.float32) * 255
    img = Image.fromarray(np.dstack([np.clip(rgb, 0, 255), alpha]).astype(np.uint8), "RGBA")
    d = ImageDraw.Draw(img)
    r2 = random.Random(int(seed * 77))
    # falling flakes / grains in the empty glass
    for _ in range(int(w / max(6, span * 0.18))):
        fx0, ph, sp = r2.uniform(0, w), r2.random(), r2.choice((1, 2))
        y = top + ((ph + t * sp) % 1.0) * span
        x = fx0 + (math.sin((t * sp + ph) * 2 * math.pi) * span * 0.05 if mat is SNOW else 0)
        xi = int(min(w - 1, max(0, x)))
        if y > line[xi] - 1:
            continue
        r = r2.uniform(1.2, max(1.6, span * 0.035)) if mat is SNOW else r2.uniform(0.8, 1.4)
        d.ellipse([x - r, y - r, x + r, y + r], mat["fall"] + (240,))
    # twinkling glints on the heap
    for _ in range(int(w / max(10, span * 0.45))):
        gx, ph = r2.uniform(0, w), r2.random()
        gxi = int(min(w - 1, max(0, gx)))
        gy = line[gxi] + r2.uniform(2, span * 0.35)
        k = max(0.0, math.sin((t * 2 + ph) * 2 * math.pi))
        if k > 0.3:
            rr = 1 + k * max(2, span * 0.05)
            d.line([(gx - rr, gy), (gx + rr, gy)], (255, 255, 255, int(255 * k)), width=1)
            d.line([(gx, gy - rr), (gx, gy + rr)], (255, 255, 255, int(255 * k)), width=1)
    m = lt.face if xmask is None else ImageChops.multiply(lt.face, xmask)
    img.putalpha(ImageChops.multiply(img.getchannel("A"), m))
    return img


def material_header(path, frames=24, ms=90, size=84, width=900):
    """SNOW & SAND: the first word filled with snow, the last with sand, the ampersand split down the middle."""
    parts = [("SNOW", SNOW), ("&", None), ("SAND", SAND)]
    lts = []
    for text, mat in parts:
        glass = mat["glass"] if mat else (40, 38, 46)
        lts.append(LiquidText(text, size, seed=len(text), glow=14, glass=glass,
                              water=((200, 200, 200), (90, 110, 150) if mat is SNOW or mat is None else (150, 100, 50))))
    gap = -10
    total = sum(l.size[0] for l in lts) + gap * 2
    H = max(l.size[1] for l in lts) + 26
    amp = lts[1]
    half = Image.new("L", amp.size, 0)
    ImageDraw.Draw(half).polygon([(0, 0), (amp.size[0] * 0.62, 0), (amp.size[0] * 0.38, amp.size[1]), (0, amp.size[1])], 255)
    other = ImageChops.invert(half)
    glows = [grow(l.face, 6).filter(ImageFilter.GaussianBlur(14)) for l in lts]
    glow_cols = [(200, 230, 255), (230, 220, 200), (255, 190, 110)]
    out = []
    for i in range(frames):
        t = i / frames
        img = Image.new("RGBA", (width, H), (0, 0, 0, 0))
        img.alpha_composite(ripple_divider(width, 40, t, color=(220, 200, 170)), (0, H - 30))
        x = (width - total) // 2
        for k, (l, (text, mat)) in enumerate(zip(lts, parts)):
            pulse = 0.45 + 0.12 * math.sin(2 * math.pi * t + k)
            img.alpha_composite(Image.merge("RGBA", (*Image.new("RGB", l.size, glow_cols[k]).split(), glows[k].point(lambda v: int(v * pulse)))), (x, 0))
            word = l.base.copy()
            if mat is None:
                word.alpha_composite(material_fill(l, t, SNOW, 5, half))
                word.alpha_composite(material_fill(l, t, SAND, 6, other))
            else:
                word.alpha_composite(material_fill(l, t, mat, k + 1))
            word.alpha_composite(l.gloss)
            word.alpha_composite(l.shade)
            word.alpha_composite(l.rim)
            word.alpha_composite(l.sweep(t))
            img.alpha_composite(word, (x, 0))
            x += l.size[0] + gap
        out.append(img)
    return save_webp(out, path, ms, quality=80)
