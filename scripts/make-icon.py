#!/usr/bin/env python3
"""Writes the app's icon, a bird with よ on its belly (yomi-tori: tori is also 鳥, bird), as Android vector drawables, and docs/icon.svg for the README. よ is from Noto Sans JP Bold (SIL Open Font License). Needs fontTools
and skia-pathops.

Usage: scripts/make-icon.py path/to/NotoSansJP-Bold.ttf   (or .otf, or NotoSansCJK-Bold.ttc)
"""
import sys

import pathops
from fontTools.pens.boundsPen import BoundsPen
from fontTools.pens.svgPathPen import SVGPathPen
from fontTools.pens.transformPen import TransformPen
from fontTools.ttLib import TTCollection, TTFont

RES = "app/src/main/res"
NOTE = "The bird, its よ from Noto Sans JP Bold (SIL Open Font License); made by scripts/make-icon.py"
SIZE = 108  # the adaptive icon's viewport; its middle 66 units are always visible
MIDDLE = (54.75, 54.5)  # the bird's
BACKGROUND = "#FFC43D"
RED, INK, CREAM, WHITE = "#C8321F", "#2B2118", "#FFF6E0", "#FFFFFF"

if len(sys.argv) != 2:
    sys.exit(__doc__)
if sys.argv[1].endswith(".ttc"):
    font = next(f for f in TTCollection(sys.argv[1]).fonts if "JP" in f["name"].getDebugName(1))
else:
    font = TTFont(sys.argv[1])


def glyph(char, height, cx, cy):
    """[char] as path data, [height] high, its middle at [cx], [cy]"""
    glyphs = font.getGlyphSet()
    name = font.getBestCmap()[ord(char)]
    bounds = BoundsPen(glyphs)
    glyphs[name].draw(bounds)
    x_min, y_min, x_max, y_max = bounds.bounds
    scale = height / (y_max - y_min)
    svg = SVGPathPen(glyphs, ntos=lambda v: f"{v:.2f}".rstrip("0").rstrip("."))
    # Font units have y going up; the vector's goes down
    # The font's strokes overlap, which would leave holes where they cross: made one shape
    outline = pathops.Path()
    glyphs[name].draw(outline.getPen(glyphSet=glyphs))
    outline.simplify(fix_winding=True)
    outline.draw(TransformPen(svg, (scale, 0, 0, -scale, cx - (x_min + x_max) / 2 * scale, cy + (y_min + y_max) / 2 * scale)))
    return svg.getCommands()


def circle(x, y, r):
    return f"M{x - r} {y}A{r} {r} 0 1 1 {x + r} {y}A{r} {r} 0 1 1 {x - r} {y}Z"


BEAK = "M75.4 44.2L84 49.6L75.8 55Z"
# The round body and head, with the tail up at the left
BODY = "M25.5 40.5C31 41 35.5 44.5 38.3 49C41 38 48.5 31 58 31C69 31 77 39.3 77 50.5C77 67.5 67 78 53 78C39 78 30 69 29.2 57C28.8 51 28 45.8 25.5 40.5Z"
BELLY = circle(52.5, 62, 13)
YO = glyph("よ", 18, 52.5, 62)
EYE = circle(66, 43.5, 3.5)
COLOURED = [(BEAK, INK), (BODY, RED), (BELLY, CREAM), (YO, INK), (EYE, WHITE), (circle(66.9, 43.5, 1.9), INK)]
# In one colour (the quick settings tile, Android's themed icons): the belly and the eye are holes
ONE_COLOUR = [(BODY + BELLY + YO + EYE, WHITE), ("M78.2 46L84 49.6L77.6 53.6C78.3 51 78.4 48.4 78.2 46Z", WHITE)]


def vector(paths, size, scale):
    """[paths] as a vector drawable of [size] dp, [scale] times as big round the bird's middle"""
    shapes = "".join(
        f'        <path\n            android:fillColor="{colour}"\n            android:fillType="evenOdd"\n            android:pathData="{data}" />\n'
        for data, colour in paths
    )
    return f"""<?xml version="1.0" encoding="utf-8"?>
<!-- {NOTE} -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="{size}dp"
    android:height="{size}dp"
    android:viewportWidth="{SIZE}"
    android:viewportHeight="{SIZE}">
    <group
        android:scaleX="{scale}"
        android:scaleY="{scale}"
        android:translateX="{SIZE / 2 - MIDDLE[0] * scale:g}"
        android:translateY="{SIZE / 2 - MIDDLE[1] * scale:g}">
{shapes}    </group>
</vector>
"""


def write(path, text):
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        f.write(text)
    print(path)


write(f"{RES}/drawable/ic_launcher_foreground.xml", vector(COLOURED, SIZE, 1))
write(f"{RES}/drawable/ic_launcher_monochrome.xml", vector(ONE_COLOUR, SIZE, 1))
# Without the margins launchers cut off
write(f"{RES}/drawable/ic_button.xml", vector(COLOURED, 24, 1.7))
write(f"{RES}/drawable/ic_tile.xml", vector(ONE_COLOUR, 24, 1.7))
write(f"{RES}/values/colors.xml", f"""<?xml version="1.0" encoding="utf-8"?>
<!-- The app's own colours, the icon's; written by scripts/make-icon.py -->
<resources>
    <color name="brand_yellow">{BACKGROUND}</color>
    <color name="brand_red">{RED}</color>
    <color name="brand_ink">{INK}</color>
    <color name="brand_cream">{CREAM}</color>
    <color name="ic_launcher_background">@color/brand_yellow</color>
</resources>
""")
shapes = "".join(f'<path fill="{c}" fill-rule="evenodd" d="{d}"/>' for d, c in COLOURED)
write("docs/icon.svg", f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="18 18 72 72" width="144" height="144"><!-- {NOTE} --><rect x="18" y="18" width="72" height="72" rx="18" fill="{BACKGROUND}"/><g transform="translate({SIZE / 2 - MIDDLE[0] * 1:g} {SIZE / 2 - MIDDLE[1] * 1:g}) scale(1)">{shapes}</g></svg>\n')
