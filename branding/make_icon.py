"""Draws the mod icon: a rain puddle on a grass block, in Minecraft-style pixel art.

Run from the project folder:  python branding/make_icon.py
Writes src/main/resources/assets/puddles/icon.png (128 px) and modrinth_icon.png (512 px).
"""
import os
import random

from PIL import Image

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
N = 32
rnd = random.Random(4)
img = Image.new("RGBA", (N, N), (0, 0, 0, 0))
px = img.load()


def jitter(c, a=10):
    return tuple(max(0, min(255, v + rnd.randint(-a, a))) for v in c) + (255,)


# Isometric-ish grass block seen from above at an angle: top face, then dirt sides.
top_y0, top_y1 = 6, 20
for y in range(N):
    for x in range(N):
        if 2 <= x < 30 and top_y0 <= y < top_y1:
            px[x, y] = jitter((96, 166, 64), 14)
        elif 2 <= x < 30 and top_y1 <= y < 28:
            if y < top_y1 + 2 or (y < top_y1 + 4 and rnd.random() < 0.45):
                px[x, y] = jitter((84, 148, 56), 12)
            else:
                px[x, y] = jitter((134, 96, 67), 14)
# Puddle: an irregular blob on the top face.
cx, cy = 15.5, 13.0
for y in range(top_y0 + 1, top_y1 - 1):
    for x in range(4, 28):
        dx, dy = (x - cx) / 10.5, (y - cy) / 5.2
        wob = 0.12 * ((x * 7 + y * 13) % 5) / 4
        d = dx * dx + dy * dy
        if d < 0.92 - wob:
            t = (y - top_y0) / (top_y1 - top_y0)
            base = (70 + int(60 * t), 140 + int(50 * t), 220 - int(20 * t))
            if d > 0.62 - wob:
                base = (52, 104, 170)  # darker rim where the water is shallow
            px[x, y] = jitter(base, 6)
# Sky reflection highlights and ripple rings.
for (x, y) in [(10, 10), (11, 10), (12, 10), (9, 11), (20, 15), (21, 15), (22, 15), (23, 16)]:
    px[x, y] = (214, 236, 255, 255)
for (x, y) in [(16, 12), (17, 11), (18, 12), (17, 13)]:
    px[x, y] = (180, 214, 252, 255)
# Rain drops falling in.
for (x, y0) in [(7, 0), (17, 2), (25, 0), (12, 3)]:
    for k in range(3):
        if 0 <= y0 + k < N:
            px[x, y0 + k] = (150, 190, 255, 255 - k * 50)

img.resize((128, 128), Image.NEAREST).save(os.path.join(ROOT, "src/main/resources/assets/puddles/icon.png"))
img.resize((512, 512), Image.NEAREST).save(os.path.join(ROOT, "modrinth_icon.png"))
print("ok")
