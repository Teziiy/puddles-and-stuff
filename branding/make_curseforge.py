"""Builds branding/curseforge.html (the CurseForge description) from MODRINTH.md."""
import os, re, markdown
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
md = open(os.path.join(ROOT, "MODRINTH.md"), encoding="utf-8").read()
# On CurseForge, leave out the Modrinth badge.
md = re.sub(r'<a href="https://modrinth\.com[^\n]*\n', "", md)
md += ("\n---\n\n*Made with AI assistance: the code, icon, banner, puddle shapes and description were generated with Claude, "
       "an AI coding assistant. The ideas, design and in-game testing are by Teziiy. The mod doesn't use AI while it runs.*\n")
# A heading wrapped in a centred <div> (for Modrinth) becomes a centred heading here.
md = re.sub(r'<div align="center">\s*\n# (.+?)\n\s*</div>', r'<h1 style="text-align: center;">\1</h1>', md)
html = markdown.markdown(md, extensions=["tables"])
html = html.replace('<p align="center">', '<p style="text-align: center;">')
html = re.sub(r'<p><img alt="Puddles &amp; Stuff" src="([^"]+)" /></p>',
              r'<p style="text-align: center;"><img src="\1" alt="Puddles &amp; Stuff" width="100%" /></p>', html)
open(os.path.join(ROOT, "branding", "curseforge.html"), "w", encoding="utf-8").write(html)
print(len(html)); print(html[:900])
