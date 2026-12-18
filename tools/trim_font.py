"""
Trims the bundled Google Sans Flex to what Earnest draws with, so the app ships ~0.5 MB of font
instead of ~3.9 MB.

    pip install fonttools
    python tools/trim_font.py <GoogleSansFlex[...].ttf> app/src/main/res/font/google_sans_flex.ttf

The upstream variable font has five axes. Earnest only ever varies weight (see Type.kt), and
Android sets no other axis on its own, so width, roundness and slant always sit at their
defaults: this pins them there. Weight and optical size keep their full ranges, and every glyph,
feature and kerning pair is kept, so text renders exactly as before.
"""
import sys

from fontTools.ttLib import TTFont
from fontTools.varLib import instancer

SOURCE, OUT = sys.argv[1], sys.argv[2]

font = TTFont(SOURCE)
axes = {a.axisTag: a.defaultValue for a in font["fvar"].axes}
pinned = {tag: axes[tag] for tag in ("wdth", "ROND", "slnt") if tag in axes}
instancer.instantiateVariableFont(font, pinned, inplace=True)
font.save(OUT)
print(f"Pinned {pinned}; kept {[a.axisTag for a in font['fvar'].axes]}")
