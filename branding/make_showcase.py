"""Builds the extra Modrinth page art: feature cards, the day-to-night strip and
section headers, all from real in-game screenshots in gallery/.

Run from the project folder:  python branding/make_showcase.py
"""
import os

from PIL import Image, ImageDraw, ImageEnhance, ImageFilter

import make_branding as mb

HERE = mb.HERE
ROOT = mb.ROOT
BG = (26, 27, 31)  # Modrinth's dark card colour, so rounded corners blend in


def shot(name):
    fx = os.path.join(HERE, "fx", name)
    return Image.open(fx if os.path.exists(fx) else os.path.join(ROOT, "gallery", name)).convert("RGB")


def crop_to(img, w, h, fx=0.5, fy=0.5):
    """Crop to w:h around (fx, fy) and resize to w x h."""
    iw, ih = img.size
    scale = max(w / iw, h / ih)
    cw, ch = int(w / scale), int(h / scale)
    x = int((iw - cw) * fx)
    y = int((ih - ch) * fy)
    return img.crop((x, y, x + cw, y + ch)).resize((w, h), Image.LANCZOS)


def rounded(img, r):
    mask = Image.new("L", img.size, 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, img.width - 1, img.height - 1], r, fill=255)
    out = Image.new("RGBA", img.size, BG + (0,))
    out.paste(img, (0, 0), mask)
    return out


def card(img, label, w, h, colour):
    """A screenshot tile with a dark fade at the bottom and a pixel label on it."""
    tile = crop_to(img, w, h)
    tile = ImageEnhance.Color(tile).enhance(1.1).convert("RGBA")
    fade = Image.new("L", (w, h), 0)
    fd = ImageDraw.Draw(fade)
    for y in range(h):
        t = max(0.0, (y - h * 0.45) / (h * 0.55))
        fd.line([(0, y), (w, y)], int(215 * t ** 1.4))
    tile.alpha_composite(Image.merge("RGBA", (*[Image.new("L", (w, h), 8)] * 3, fade)))
    import style
    f = style.font(style.TITLE_FONT, 46)
    while f.getlength(label) > w - 40:
        f = style.font(style.TITLE_FONT, f.size - 2)
    d0 = ImageDraw.Draw(tile)
    d0.text((w // 2 + 3, h - 26 + 4), label, font=f, fill=(0, 0, 0, 160), anchor="ms", stroke_width=5, stroke_fill=(0, 0, 0, 160))
    d0.text((w // 2, h - 26), label, font=f, fill=colour + (255,), anchor="ms", stroke_width=5, stroke_fill=style.OUTLINE + (255,))
    # thin bright frame
    d = ImageDraw.Draw(tile)
    d.rounded_rectangle([0, 0, w - 1, h - 1], 18, outline=(255, 255, 255, 60), width=2)
    return rounded(tile.convert("RGB"), 18)


def grid(items, cols, w, h, gap, name):
    rows = (len(items) + cols - 1) // cols
    W = cols * w + (cols - 1) * gap
    H = rows * h + (rows - 1) * gap
    out = Image.new("RGBA", (W, H), BG + (0,))
    for i, (img, label, colour) in enumerate(items):
        c = card(img, label, w, h, colour)
        out.alpha_composite(c, ((i % cols) * (w + gap), (i // cols) * (h + gap)))
    path = os.path.join(HERE, name)
    out.save(path, optimize=True)
    return path


BLUE = (92, 190, 245)
SUN = (255, 170, 80)
MOON = (170, 160, 255)
DAWN = (255, 214, 120)
WHITE = (255, 255, 255)


def features():
    return grid([
        (shot("cine_golden_low1.jpg"), "REFLECTIONS", SUN),
        (shot("cine_night_lanterns_low0.jpg"), "NIGHT LIGHTS", DAWN),
        (shot("cine_dusk_rain_low0.jpg"), "RAINY DUSK", BLUE),
        (shot("cine_noon_low1.jpg"), "EVERY SHAPE", WHITE),
    ], 2, 720, 405, 20, "cards_features.png")


def day_night():
    return grid([
        (shot("cine_morning_low0.jpg"), "MORNING", DAWN),
        (shot("cine_noon_low0.jpg"), "NOON", BLUE),
        (shot("cine_golden_low0.jpg"), "SUNSET", SUN),
        (shot("cine_night_lanterns_low0.jpg"), "NIGHT", MOON),
    ], 4, 360, 480, 14, "cards_day_night.png")


if __name__ == "__main__":
    print(features())
    print(day_night())
