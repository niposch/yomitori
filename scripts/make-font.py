"""
Makes the app's font from Zen Maru Gothic (SIL Open Font License): only its letters, no Japanese, for
which Android's own font steps in, with lines as high as in Android's font and digits all as wide.
Usage: make-font.py <folder with ZenMaruGothic-Medium.ttf and -Bold.ttf> <res/font folder>   (needs fontTools)
The files: https://github.com/google/fonts/tree/main/ofl/zenmarugothic
"""
import sys

from fontTools import subset
from fontTools.ttLib import TTFont

LETTERS = [*range(0x20, 0x7F), *range(0xA0, 0x250), *range(0x1E00, 0x1F00), *range(0x2010, 0x2028), 0x2030, 0x2039, 0x203A, 0x20AC, 0x2122, 0x2190, 0x2191, 0x2192, 0x2193, 0x2212]
# Roboto's, in parts of the font's size
ASCENT, DESCENT = 0.927, 0.244

source, target = sys.argv[1:]
for weight in 'Medium', 'Bold':
    font = TTFont(f'{source}/ZenMaruGothic-{weight}.ttf')
    options = subset.Options(layout_features=['kern', 'mark', 'mkmk', 'ccmp', 'locl', 'liga', 'tnum'], hinting=False, name_IDs=['*'])
    cut = subset.Subsetter(options)
    cut.populate(unicodes=LETTERS)
    cut.subset(font)
    em = font['head'].unitsPerEm
    up, down = round(ASCENT * em), round(DESCENT * em)
    font['hhea'].ascent, font['hhea'].descent, font['hhea'].lineGap = up, -down, 0
    os2 = font['OS/2']
    os2.sTypoAscender, os2.sTypoDescender, os2.sTypoLineGap = up, -down, 0
    os2.usWinAscent, os2.usWinDescent = up, down
    # Digits all as wide, so that a running time stands still
    glyphs, metrics, letters = font['glyf'], font['hmtx'], font.getBestCmap()
    digits = [letters[ord(digit)] for digit in '0123456789']
    width = max(metrics[digit][0] for digit in digits)
    for digit in digits:
        move = (width - metrics[digit][0]) // 2
        glyph = glyphs[digit]
        glyph.coordinates.translate((move, 0))
        glyph.recalcBounds(glyphs)
        metrics[digit] = (width, metrics[digit][1] + move)
    font.save(f'{target}/zen_maru_{weight.lower()}.ttf')
