"""Builds the Modrinth banner and section headers for Puddles & Stuff.

Run from the project folder:  python branding/make_branding.py
Uses an in-game screenshot from gallery/ as the banner background and an
original blocky pixel font drawn below.
"""
import colorsys
import os
import random

from PIL import Image, ImageDraw, ImageEnhance, ImageFilter

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)

# 5x7 blocky font. '#' = filled cell.
FONT = {
    "A": [".###.", "#...#", "#...#", "#####", "#...#", "#...#", "#...#"],
    "B": ["####.", "#...#", "#...#", "####.", "#...#", "#...#", "####."],
    "C": [".####", "#....", "#....", "#....", "#....", "#....", ".####"],
    "D": ["###..", "#..#.", "#...#", "#...#", "#...#", "#..#.", "###.."],
    "E": ["#####", "#....", "#....", "####.", "#....", "#....", "#####"],
    "F": ["#####", "#....", "#....", "####.", "#....", "#....", "#...."],
    "G": [".####", "#....", "#....", "#.###", "#...#", "#...#", ".####"],
    "H": ["#...#", "#...#", "#...#", "#####", "#...#", "#...#", "#...#"],
    "I": ["#####", "..#..", "..#..", "..#..", "..#..", "..#..", "#####"],
    "K": ["#...#", "#..#.", "#.#..", "##...", "#.#..", "#..#.", "#...#"],
    "L": ["#....", "#....", "#....", "#....", "#....", "#....", "#####"],
    "M": ["#...#", "##.##", "#.#.#", "#.#.#", "#...#", "#...#", "#...#"],
    "N": ["#...#", "##..#", "#.#.#", "#.#.#", "#..##", "#...#", "#...#"],
    "O": [".###.", "#...#", "#...#", "#...#", "#...#", "#...#", ".###."],
    "P": ["####.", "#...#", "#...#", "####.", "#....", "#....", "#...."],
    "Q": [".###.", "#...#", "#...#", "#...#", "#.#.#", "#..#.", ".##.#"],
    "R": ["####.", "#...#", "#...#", "####.", "#.#..", "#..#.", "#...#"],
    "S": [".####", "#....", "#....", ".###.", "....#", "....#", "####."],
    "T": ["#####", "..#..", "..#..", "..#..", "..#..", "..#..", "..#.."],
    "U": ["#...#", "#...#", "#...#", "#...#", "#...#", "#...#", ".###."],
    "V": ["#...#", "#...#", "#...#", "#...#", "#...#", ".#.#.", "..#.."],
    "W": ["#...#", "#...#", "#...#", "#.#.#", "#.#.#", "##.##", "#...#"],
    "X": ["#...#", "#...#", ".#.#.", "..#..", ".#.#.", "#...#", "#...#"],
    "Y": ["#...#", "#...#", ".#.#.", "..#..", "..#..", "..#..", "..#.."],
    "J": ["..###", "...#.", "...#.", "...#.", "...#.", "#..#.", ".##.."],
    "Z": ["#####", "....#", "...#.", "..#..", ".#...", "#....", "#####"],
    "&": [".##...", "#..#..", "#..#..", ".##..#", "#..##.", "#...#.", ".###.#"],
    "-": [".....", ".....", ".....", "####.", ".....", ".....", "....."],
    " ": ["...", "...", "...", "...", "...", "...", "..."],
}

OUTLINE = (24, 22, 48, 255)


def text_cells(text):
    """Returns a list of (letter, x_offset_cells) and the total width in cells."""
    out, x = [], 0
    for ch in text:
        glyph = FONT[ch]
        out.append((ch, x))
        x += len(glyph[0]) + 1
    return out, x - 1


def letter_mask(ch, cell, pad):
    glyph = FONT[ch]
    w, h = len(glyph[0]) * cell + pad * 2, 7 * cell + pad * 2
    m = Image.new("L", (w, h), 0)
    d = ImageDraw.Draw(m)
    for y, row in enumerate(glyph):
        for x, c in enumerate(row):
            if c == "#":
                d.rectangle([pad + x * cell, pad + y * cell,
                             pad + (x + 1) * cell - 1, pad + (y + 1) * cell - 1], 255)
    return m


def shade(rgb, f):
    return tuple(max(0, min(255, int(c * f))) for c in rgb)


def render_word(text, cell, colours, outline_px, depth_px):
    """Draws blocky 3D-style text. colours: one RGB per character."""
    pad = outline_px + depth_px + 2
    letters, wcells = text_cells(text)
    W, H = wcells * cell + pad * 2, 7 * cell + pad * 2
    img = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    for (ch, xo), col in zip(letters, colours):
        if ch == " ":
            continue
        m = letter_mask(ch, cell, pad)
        ox = xo * cell
        # extruded side, stepped down-right in darker colour
        side = Image.new("RGBA", m.size, shade(col, 0.45) + (255,))
        for s in range(depth_px, 0, -1):
            img.paste(side, (ox + s, s), m)
        # outline around face + extrusion
        full = Image.new("L", m.size, 0)
        for s in range(depth_px + 1):
            full.paste(255, (s, s), m)
        ring = full.filter(ImageFilter.MaxFilter(outline_px * 2 + 1))
        img.paste(Image.new("RGBA", m.size, OUTLINE), (ox, 0), ring)
        for s in range(depth_px, 0, -1):
            img.paste(side, (ox + s, s), m)
        # face: vertical gradient, light on top
        face = Image.new("RGBA", m.size)
        fd = ImageDraw.Draw(face)
        for y in range(m.size[1]):
            t = (y - pad) / max(1, 7 * cell)
            fd.line([(0, y), (m.size[0], y)], shade(col, 1.18 - 0.38 * t) + (255,))
        img.paste(face, (ox, 0), m)
        # bevel: highlight on top edge of every cell column, shadow on bottom
        hl = Image.new("RGBA", m.size, (255, 255, 255, 0))
        hd = ImageDraw.Draw(hl)
        g = FONT[ch]
        b = max(2, cell // 6)
        for y, row in enumerate(g):
            for x, c in enumerate(row):
                if c != "#":
                    continue
                x0, y0 = pad + x * cell, pad + y * cell
                if y == 0 or g[y - 1][x] != "#":
                    hd.rectangle([x0, y0, x0 + cell - 1, y0 + b - 1], (255, 255, 255, 120))
                if y == 6 or g[y + 1][x] != "#":
                    hd.rectangle([x0, y0 + cell - b, x0 + cell - 1, y0 + cell - 1], (0, 0, 0, 70))
        img.alpha_composite(hl, (ox, 0))
    return img


def sparkle(draw, x, y, r, alpha=255):
    c = (255, 255, 255, alpha)
    draw.rectangle([x - r, y - r // 3, x + r, y + r // 3], c)
    draw.rectangle([x - r // 3, y - r, x + r // 3, y + r], c)


def add_sparkles(img, word_img, pos, count, seed, rmin, rmax):
    """Puts little plus-shaped glints on the letter faces."""
    rnd = random.Random(seed)
    alpha = word_img.getchannel("A")
    d = ImageDraw.Draw(img)
    placed = 0
    tries = 0
    while placed < count and tries < 5000:
        tries += 1
        x = rnd.randrange(word_img.width)
        y = rnd.randrange(word_img.height)
        px = word_img.getpixel((x, y))
        if alpha.getpixel((x, y)) == 255 and sum(px[:3]) > 330:
            sparkle(d, pos[0] + x, pos[1] + y, rnd.randint(rmin, rmax), rnd.randint(200, 255))
            placed += 1


WATER = [(64, 150, 232), (72, 168, 238), (82, 186, 240), (92, 202, 236),
         (82, 186, 240), (72, 168, 238), (64, 150, 232)]
BANNER_SOURCE = os.environ.get("BANNER_SOURCE", "gallery/01_noon_puddle.png")


def banner():
    bg = Image.open(os.path.join(ROOT, BANNER_SOURCE)).convert("RGB")
    w, h = bg.size
    ch = w // 3
    top = (h - ch) // 2
    bg = bg.crop((0, top, w, top + ch)).resize((1500, 500), Image.LANCZOS)
    bg = bg.filter(ImageFilter.GaussianBlur(2.2))
    bg = ImageEnhance.Color(bg).enhance(1.15)
    bg = bg.convert("RGBA")
    # soft dark vignette so the title pops
    vig = Image.new("L", bg.size, 0)
    vd = ImageDraw.Draw(vig)
    for i in range(60):
        vd.rectangle([i * 2, i * 2, bg.width - i * 2, bg.height - i * 2], outline=int(90 * (1 - i / 60)))
    vig = vig.filter(ImageFilter.GaussianBlur(30))
    bg.alpha_composite(Image.merge("RGBA", (*[Image.new("L", bg.size, 10)] * 3, vig)))

    top = render_word("PUDDLES", 26, WATER, outline_px=7, depth_px=10)
    bottom = render_word("& STUFF", 17, [(255, 255, 255)] * 7, outline_px=6, depth_px=8)
    gap = 14
    total_h = top.height + gap + bottom.height
    y0 = (bg.height - total_h) // 2 - 4
    tp = ((bg.width - top.width) // 2, y0)
    bp = ((bg.width - bottom.width) // 2, y0 + top.height + gap)
    # drop shadow behind the whole title
    shadow = Image.new("RGBA", bg.size, (0, 0, 0, 0))
    for im, p in ((top, tp), (bottom, bp)):
        a = im.getchannel("A").point(lambda v: 110 if v else 0)
        shadow.paste(Image.new("RGBA", im.size, (10, 10, 40, 255)), (p[0] + 6, p[1] + 10), a)
    bg.alpha_composite(shadow.filter(ImageFilter.GaussianBlur(10)))
    bg.alpha_composite(top, tp)
    bg.alpha_composite(bottom, bp)
    add_sparkles(bg, top, tp, 14, 7, 4, 7)
    add_sparkles(bg, bottom, bp, 6, 11, 3, 5)
    out = os.path.join(HERE, "banner.png")
    bg.convert("RGB").save(out, optimize=True)
    return out


def header(text, name):
    word = render_word(text, 7, [(255, 255, 255)] * len(text), outline_px=3, depth_px=3)
    dash = render_word("-", 7, [(255, 255, 255)], outline_px=3, depth_px=3)
    dash = dash.crop((0, 0, dash.width - 7, dash.height))
    sp = 18
    W = dash.width * 2 + word.width + sp * 2
    img = Image.new("RGBA", (W, word.height), (0, 0, 0, 0))
    img.alpha_composite(dash, (0, 0))
    img.alpha_composite(word, (dash.width + sp, 0))
    img.alpha_composite(dash, (dash.width + sp * 2 + word.width, 0))
    # thin water-blue underline under the word
    d = ImageDraw.Draw(img)
    x0, x1 = dash.width + sp, dash.width + sp + word.width - 6
    y = word.height - 4
    for x in range(x0, x1):
        h = (x - x0) / max(1, x1 - x0) * 0.8
        r, g, b = colorsys.hsv_to_rgb(0.55 + h * 0.08, 0.7, 1.0)
        d.line([(x, y - 3), (x, y)], (int(r * 255), int(g * 255), int(b * 255), 255))
    out = os.path.join(HERE, f"header_{name}.png")
    img.save(out, optimize=True)
    return out


if __name__ == "__main__":
    print(banner())
    for text, name in [("DESCRIPTION", "description"), ("FEATURES", "features"),
                       ("SETTINGS", "settings"),
                       ("REQUIREMENTS", "requirements")]:
        print(header(text, name))
