"""Animated project icon: a glossy isometric grass block with a puddle on top. A raindrop falls in,
throws up a splash crown and sends rings across the reflective water.

  python branding/make_icon_anim.py
"""
import math
import os
import random

import numpy as np
from PIL import Image, ImageDraw, ImageFilter

import style

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "fx")
SS = 1024          # supersampled canvas
FRAMES = 40
MS = 50
N = 256            # texture resolution per face (16 texture pixels of 16)
PX = N // 16


def grass_top(rnd):
    t = Image.new("RGB", (16, 16))
    for y in range(16):
        for x in range(16):
            k = rnd.random()
            base = (92, 168, 64) if k > 0.3 else (78, 148, 54) if k > 0.1 else (112, 186, 78)
            t.putpixel((x, y), base)
    return t.resize((N, N), Image.NEAREST)


def grass_side(rnd):
    t = Image.new("RGB", (16, 16))
    for y in range(16):
        for x in range(16):
            k = rnd.random()
            dirt = (134, 96, 66) if k > 0.35 else (114, 80, 54) if k > 0.12 else (150, 110, 78)
            t.putpixel((x, y), dirt)
    for x in range(16):
        depth = 3 + (1 if rnd.random() < 0.45 else 0) + (1 if rnd.random() < 0.2 else 0)
        for y in range(depth):
            k = rnd.random()
            t.putpixel((x, y), (92, 168, 64) if k > 0.3 else (78, 148, 54))
    return t.resize((N, N), Image.NEAREST)


def puddle_mask():
    m = Image.new("L", (N, N), 0)
    d = ImageDraw.Draw(m)
    for cx, cy, r in ((0.5, 0.52, 0.3), (0.36, 0.42, 0.2), (0.62, 0.38, 0.19), (0.66, 0.64, 0.18), (0.38, 0.66, 0.17)):
        d.ellipse([(cx - r) * N, (cy - r) * N, (cx + r) * N, (cy + r) * N], 255)
    m = m.filter(ImageFilter.GaussianBlur(N * 0.02)).point(lambda v: 255 if v > 128 else 0)
    return m


IMPACT = (0.5, 0.5)      # where the drop lands, in top-face texture space
T_HIT = 0.36             # time of impact in the loop


def water_tex(t, mask, top_tex):
    """The puddle surface in texture space: sky reflection, shimmer, rings from the impact and the rain."""
    yy, xx = np.mgrid[0:N, 0:N].astype(np.float32) / N
    # Reflection: bright sky near the back edge, deep blue towards the front, a soft sun streak.
    v = (xx + yy) / 2
    sky_top, sky_low = np.array([150, 220, 255], np.float32), np.array([30, 90, 200], np.float32)
    rgb = sky_top * (1 - v[..., None]) + sky_low * v[..., None]
    streak = np.clip(1 - np.abs((xx - yy) - 0.05) / 0.08, 0, 1) ** 2 * np.clip(1 - v * 1.3, 0, 1)
    rgb += streak[..., None] * 90
    # gentle shimmer
    rgb += (np.sin(xx * 40 + t * 2 * math.pi * 2) * np.sin(yy * 34 - t * 2 * math.pi * 2))[..., None] * 8
    # rings from the main drop
    ring = np.zeros_like(xx)
    if t >= T_HIT:
        g = (t - T_HIT) / (1 - T_HIT)
        r = np.sqrt((xx - IMPACT[0]) ** 2 + (yy - IMPACT[1]) ** 2)
        for lag, strength in ((0.0, 1.0), (0.16, 0.7), (0.32, 0.45)):
            gg = g - lag
            if gg <= 0:
                continue
            rad = 0.03 + gg * 0.45
            ring += np.clip(1 - np.abs(r - rad) / 0.016, 0, 1) * strength * (1 - gg) ** 1.2
    # small rain rings elsewhere
    for k, (cx, cy, ph) in enumerate(((0.36, 0.4, 0.1), (0.64, 0.66, 0.55), (0.66, 0.36, 0.8), (0.4, 0.66, 0.3))):
        gg = (t * 2 + ph) % 1.0
        r = np.sqrt((xx - cx) ** 2 + (yy - cy) ** 2)
        ring += np.clip(1 - np.abs(r - (0.01 + gg * 0.09)) / 0.01, 0, 1) * 0.5 * (1 - gg)
    rgb = rgb * (1 - ring[..., None] * 0.6) + 255 * ring[..., None] * 0.6
    water = Image.fromarray(np.clip(rgb, 0, 255).astype(np.uint8))
    # A darker, damp ring of grass around the edge of the water.
    damp = mask.filter(ImageFilter.MaxFilter(15))
    tex = top_tex.copy()
    dark = Image.eval(top_tex, lambda c: int(c * 0.72))
    tex.paste(dark, (0, 0), damp)
    tex.paste(water, (0, 0), mask)
    # bright rim along the water's edge
    edge = Image.eval(mask.filter(ImageFilter.FIND_EDGES), lambda a: min(255, a * 2))
    tex.paste((210, 240, 255), (0, 0), edge)
    return tex


def affine_to(tex, origin, ex, ey, size, shade=1.0):
    """Map a square texture onto the parallelogram origin + u*ex + v*ey (u, v in [0, 1])."""
    a, b = ex[0] / N, ey[0] / N
    c, d = ex[1] / N, ey[1] / N
    det = a * d - b * c
    ia, ib, ic, id_ = d / det, -b / det, -c / det, a / det
    ox, oy = origin
    data = (ia, ib, -(ia * ox + ib * oy), ic, id_, -(ic * ox + id_ * oy))
    img = tex.transform(size, Image.AFFINE, data, resample=Image.NEAREST)
    if shade != 1.0:
        img = Image.eval(img, lambda v: int(min(255, v * shade)))
    mask = Image.new("L", size, 0)
    pts = [origin, (ox + ex[0], oy + ex[1]), (ox + ex[0] + ey[0], oy + ex[1] + ey[1]), (ox + ey[0], oy + ey[1])]
    ImageDraw.Draw(mask).polygon(pts, 255)
    return img, mask, pts


def to_screen(T, R, L, u, v):
    return (T[0] + (R[0] - T[0]) * u + (L[0] - T[0]) * v, T[1] + (R[1] - T[1]) * u + (L[1] - T[1]) * v)


def main():
    rnd = random.Random(3)
    top_tex, side_tex = grass_top(rnd), grass_side(rnd)
    mask = puddle_mask()
    S = SS
    s = S * 0.44               # cube edge
    hw, hh = s * 0.866, s * 0.5
    cx, y0 = S / 2, S * 0.075
    T = (cx, y0)
    R = (cx + hw, y0 + hh)
    B = (cx, y0 + 2 * hh)
    L = (cx - hw, y0 + hh)
    down = (0, s)

    # Background: deep stormy blue, a soft glow behind the block, faint rain.
    yy, xx = np.mgrid[0:S, 0:S].astype(np.float32) / S
    d = np.sqrt((xx - 0.5) ** 2 + (yy - 0.5) ** 2)
    c_in, c_out = np.array([40, 120, 210], np.float32), np.array([8, 16, 42], np.float32)
    k = np.clip(d / 0.72, 0, 1)[..., None]
    bg = Image.fromarray((c_in * (1 - k) + c_out * k).astype(np.uint8)).convert("RGBA")

    # Block outline + glow (static).
    solid = Image.new("L", (S, S), 0)
    ImageDraw.Draw(solid).polygon([T, R, (R[0], R[1] + s), (B[0], B[1] + s), (L[0], L[1] + s), L], 255)
    ring = style.grow(solid, int(S * 0.018))
    glow = style.grow(solid, int(S * 0.03)).filter(ImageFilter.GaussianBlur(S * 0.04))
    left, lmask, _ = affine_to(side_tex, L, (B[0] - L[0], B[1] - L[1]), down, (S, S), 0.78)
    right, rmask, _ = affine_to(side_tex, B, (R[0] - B[0], R[1] - B[1]), down, (S, S), 0.58)

    impact = to_screen(T, R, L, *IMPACT)
    drop_start = (impact[0], -S * 0.05)
    out = []
    for i in range(FRAMES):
        t = i / FRAMES
        f = bg.copy()
        # rain streaks
        rl = Image.new("RGBA", (S, S), (0, 0, 0, 0))
        rd = ImageDraw.Draw(rl)
        rr = random.Random(11)
        for _ in range(26):
            x0, ph = rr.uniform(0, S), rr.random()
            y = ((ph + t * 2) % 1.0) * (S * 1.2) - S * 0.1
            rd.line([(x0 + y * 0.08, y), (x0 + (y + S * 0.06) * 0.08, y + S * 0.06)], (180, 215, 255, 70), width=3)
        f.alpha_composite(rl)
        pulse = 0.55 + 0.15 * math.sin(2 * math.pi * t)
        f.alpha_composite(Image.merge("RGBA", (*Image.new("RGB", (S, S), (90, 190, 255)).split(), glow.point(lambda v: int(v * pulse)))))
        f.paste(Image.new("RGBA", (S, S), style.OUTLINE + (255,)), (0, 0), ring)
        f.paste(left.convert("RGBA"), (0, 0), lmask)
        f.paste(right.convert("RGBA"), (0, 0), rmask)
        tex = water_tex(t, mask, top_tex)
        top, tmask, _ = affine_to(tex, T, (R[0] - T[0], R[1] - T[1]), (L[0] - T[0], L[1] - T[1]), (S, S))
        f.paste(top.convert("RGBA"), (0, 0), tmask)
        # bevel: light along the top edges, shade on the vertical front edge
        bd = ImageDraw.Draw(f)
        bd.line([L, T, R], (230, 255, 200, 160), width=int(S * 0.008))
        bd.line([B, (B[0], B[1] + s)], (20, 30, 20, 90), width=int(S * 0.006))

        fx = Image.new("RGBA", (S, S), (0, 0, 0, 0))
        dd = ImageDraw.Draw(fx)
        if t < T_HIT:
            g = t / T_HIT
            y = drop_start[1] + (impact[1] - drop_start[1]) * g * g
            r = S * 0.058
            stretch = 1.2 + g * 0.8
            dd.line([(impact[0], y - r * (3 + 6 * g)), (impact[0], y - r)], (200, 235, 255, int(120 * g)), width=int(r * 0.5))
            col = (150, 220, 255, 255)
            dd.polygon([(impact[0] - r * 0.92, y - r * 0.3), (impact[0] + r * 0.92, y - r * 0.3), (impact[0], y - r * (1.2 + stretch))], col)
            dd.ellipse([impact[0] - r, y - r, impact[0] + r, y + r], col)
            dd.ellipse([impact[0] - r * 0.5, y - r * 0.55, impact[0] - r * 0.1, y - r * 0.1], (255, 255, 255, 230))
            dd.ellipse([impact[0] - r * 1.05, y - r * 1.05, impact[0] + r * 1.05, y + r * 1.05], outline=style.OUTLINE + (255,), width=int(S * 0.006))
        else:
            g = (t - T_HIT) / (1 - T_HIT)
            if g < 0.45:
                c = g / 0.45
                for j in range(9):
                    ang = math.pi * (0.08 + 0.84 * j / 8)
                    dx = math.cos(ang) * S * 0.16 * c
                    dy = -math.sin(ang) * S * 0.2 * c + S * 0.26 * c * c
                    rr_ = S * (0.024 * (1 - c) + 0.009)
                    dd.ellipse([impact[0] + dx - rr_, impact[1] + dy - rr_, impact[0] + dx + rr_, impact[1] + dy + rr_], (220, 248, 255, int(255 * (1 - c * 0.7))))
                # a little column of water jumping back up
                hcol = S * 0.13 * math.sin(c * math.pi)
                dd.rounded_rectangle([impact[0] - S * 0.018, impact[1] - hcol, impact[0] + S * 0.018, impact[1]], radius=int(S * 0.018), fill=(200, 240, 255, 230))
        f.alpha_composite(fx)
        # twinkling glints on the water
        gd = ImageDraw.Draw(f)
        for k_, (u, v, ph) in enumerate(((0.3, 0.45, 0.0), (0.7, 0.5, 0.4), (0.55, 0.3, 0.7))):
            a = max(0.0, math.sin((t * 2 + ph) * 2 * math.pi))
            if a > 0.2:
                px, py = to_screen(T, R, L, u, v)
                r = S * 0.018 * a
                gd.line([(px - r, py), (px + r, py)], (255, 255, 255, int(255 * a)), width=int(S * 0.005))
                gd.line([(px, py - r), (px, py + r)], (255, 255, 255, int(255 * a)), width=int(S * 0.005))
        out.append(f)

    os.makedirs(OUT, exist_ok=True)
    big = [o.resize((512, 512), Image.LANCZOS) for o in out]
    big[0].convert("RGB").save(os.path.join(OUT, "icon_still.png"), optimize=True)
    big[int(FRAMES * 0.45)].convert("RGB").save(os.path.join(OUT, "icon_splash.png"), optimize=True)
    for size in (256,):
        fr = [o.resize((size, size), Image.LANCZOS).convert("RGB") for o in out]
        webp = os.path.join(OUT, f"icon_{size}.webp")
        fr[0].save(webp, save_all=True, append_images=fr[1:], duration=MS, loop=0, quality=85, method=6)
        pal = [x.quantize(colors=128, method=Image.Quantize.MEDIANCUT, dither=Image.Dither.NONE) for x in fr]
        gif = os.path.join(OUT, f"icon_{size}.gif")
        pal[0].save(gif, save_all=True, append_images=pal[1:], duration=MS, loop=0, optimize=True, disposal=1)
        print(size, "webp", os.path.getsize(webp) // 1024, "KB", "gif", os.path.getsize(gif) // 1024, "KB")


if __name__ == "__main__":
    main()
