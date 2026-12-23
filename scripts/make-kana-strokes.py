#!/usr/bin/env python3
"""Builds core/src/main/resources/de/niposch/yomitori/japanese/kana-strokes.txt: how each kana is
written, for recognizing kana written by hand (HandwrittenKana).

Usage: scripts/make-kana-strokes.py <kanjivg-20100823.xml> [out.txt]
The file is KanjiVG's as kanjirecog has it (https://github.com/quen/kanjirecog, data/), by Ulrich
Apel, CC BY-SA 3.0.

Left out: small kana, which are their big ones written smaller, and what words aren't written with
(ゝ, ヷ, ゛ alone). Curves are turned into a few points each, in KanjiVG's 109 × 109 box.
"""
import re
import sys
from pathlib import Path

HEADER = """\
# How each kana is written: the kana, a tab, its strokes in order (separated by "|"), each as
# points "x,y" separated by spaces, in a 109 × 109 box.
# Made by scripts/make-kana-strokes.py from KanjiVG (https://kanjivg.tagaini.net):
# Copyright (C) 2009-2010 Ulrich Apel, CC BY-SA 3.0
# (https://creativecommons.org/licenses/by-sa/3.0/). Changed: the curves turned into points.
# This file is under the same licence.
"""
LEFT_OUT = set("ぁぃぅぇぉっゃゅょゎゕゖァィゥェォッャュョヮヵヶ゛゜ゝゞヽヾヷヸヹヺ")
POINTS = 5  # for each curve


def points(path):
    tokens = re.findall(r"[A-Za-z]|-?\d*\.?\d+", path)
    at, out, x, y, control, command = 0, [], 0.0, 0.0, None, None
    while at < len(tokens):
        if tokens[at].isalpha():
            command = tokens[at]
            at += 1
        size = {"M": 2, "L": 2, "S": 4, "C": 6}[command.upper()]
        numbers = [float(n) for n in tokens[at:at + size]]
        at += size
        p = [(a + x, b + y) if command.islower() else (a, b) for a, b in zip(numbers[::2], numbers[1::2])]
        if size == 2:
            out.append(p[0])
            control = None
        else:
            first = p[0] if size == 6 else (2 * x - control[0], 2 * y - control[1]) if control else (x, y)
            control = p[-2]
            for k in range(1, POINTS + 1):
                s = k / POINTS
                r = 1 - s
                out.append(tuple(
                    r ** 3 * a + 3 * r * r * s * b + 3 * r * s * s * c + s ** 3 * d
                    for a, b, c, d in zip((x, y), first, control, p[-1])
                ))
        x, y = p[-1]
    return out


def main():
    source = Path(sys.argv[1]).read_text(encoding="utf-8")
    default = Path(__file__).parent.parent / "core/src/main/resources/de/niposch/yomitori/japanese/kana-strokes.txt"
    out = Path(sys.argv[2]) if len(sys.argv) > 2 else default
    lines = []
    for kana, body in re.findall(r'<kanji midashi="([ぁ-ヿ])"[^>]*>(.*?)</kanji>', source, re.S):
        strokes = [points(path) for path in re.findall(r'<stroke[^>]*path="([^"]+)"', body)]
        if kana in LEFT_OUT or not strokes:
            continue
        lines.append(kana + "\t" + "|".join(" ".join(f"{x:.0f},{y:.0f}" for x, y in s) for s in strokes) + "\n")
    out.write_text(HEADER + "".join(lines), encoding="utf-8", newline="\n")
    print(f"{len(lines)} kana")


main()
