"""Builds README.md from MODRINTH.md: the same page, with images from the repo and the developer notes added."""
import os
import re

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
REPO = "https://github.com/Teziiy/puddles-and-stuff"
RAW = "https://raw.githubusercontent.com/Teziiy/puddles-and-stuff/main/"


def badge(href, label, message, color, logo):
    src = (f"https://img.shields.io/badge/{label}-{message.replace(' ', '%20')}-{color}"
           f"?style=for-the-badge&logo={logo}&logoColor=white&labelColor=3a3a3a")
    return f'<a href="{href}"><img src="{src}" alt="{label} {message}"></a>'


BADGES = '<p align="center">\n' + "\n".join([
    badge(REPO + "/releases/latest", "GitHub", "Latest release", "6e40c9", "github"),
    badge("https://modrinth.com/user/Teziiy", "Modrinth", "Teziiy", "1bd96a", "modrinth"),
    badge("https://www.curseforge.com/minecraft/mc-mods/puddles-stuff", "CurseForge", "Download", "f16436", "curseforge"),
    badge(REPO + "/issues", "Issues", "Report a bug", "e5534b", "github"),
]) + "\n</p>"

DEV = """
<p align="center"><img src="branding/fx/hd_building.webp" alt="Building"></p>

Requires Java 25.

```
./gradlew build
```

The mod jar is written to `build/libs/`.

`./gradlew runClient` starts a test game. `./gradlew runClientGameTest` finds a village, lets it rain and captures the gallery screenshots and clip frames by itself (the capture code is in `src/gametest` and isn't part of the released mod). The scripts in `branding/` turn those frames into the art on this page, and `branding/make_readme.py` builds this README.

<p align="center"><img src="branding/fx/hd_licence.webp" alt="Licence"></p>

[MIT](LICENSE): free to use, change and share, as long as the copyright notice is kept.
"""

md = open(os.path.join(ROOT, "MODRINTH.md"), encoding="utf-8").read()
md, n = re.subn(r'<p align="center">\n<a href="https://modrinth\.com.*?</p>', lambda _: BADGES, md, count=1, flags=re.S)
assert n == 1, "badge row not found"
md = re.sub(re.escape(RAW) + r'([^"?]+)\?v=\d+', r"\1", md)
md = md.rstrip() + "\n" + DEV
missing = [p for p in re.findall(r'src="(branding/[^"]+)"', md) if not os.path.exists(os.path.join(ROOT, p))]
assert not missing, missing
open(os.path.join(ROOT, "README.md"), "w", encoding="utf-8", newline="\n").write(md)
print("README.md", len(md))
