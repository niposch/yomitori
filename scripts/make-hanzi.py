#!/usr/bin/env python3
"""Builds the Chinese characters' data in core/src/main/resources/de/niposch/yomitori/language/, each file
as its Japanese twin next to it in japanese/ is (kanji-levels.txt, kanji-parts.txt…):

- hanzi-levels.txt: HSK levels, strokes, how common a character is, and its traditional form
- hanzi-parts.txt: what each is built from (cards' "Parts" and "Used in")
- hanzi-strokes.txt: the strokes in the order they're written, and the tree of parts
- hanzi-radicals.txt: the parts to find characters by
- hanzi-written.xml: where each stroke starts and ends, for handwriting

Usage: scripts/make-hanzi.py <folder with the four files below> [out folder]
- dictionary.txt and graphics.txt: https://github.com/skishore/makemeahanzi (LGPL-3.0-or-later, from
  Unihan and CJKlib; Arphic Public License, from Arphic's fonts)
- hsk30-chars.csv: https://github.com/ivankra/hsk30 (MIT; the levels of 2021, HSK 3.0)
- ids.txt: https://github.com/cjkvi/cjkvi-ids (GPL-2.0-or-later)
How common a character is comes from app/src/main/assets/frequency/zh.zip (wordfreq, CC BY-SA 4.0): the words with it.
"""
import csv
import json
import math
import re
import sys
import zipfile
from collections import Counter
from pathlib import Path

SOURCE = "# Made by scripts/make-hanzi.py from "
MMAH = "Make Me a Hanzi (https://github.com/skishore/makemeahanzi)"
TAG = re.compile(r"\[([A-Z]+)\]$")
IDC = set(chr(c) for c in range(0x2FF0, 0x3000)) | {"㇯"}
THREE = set("⿲⿳")

# Parts and the characters they're forms of, as KanjiParts.FORMS has them
FORMS = {
    "亻": "人", "𠆢": "人", "氵": "水", "扌": "手", "龵": "手", "忄": "心", "㣺": "心", "艹": "艸", "辶": "辵", "刂": "刀", "⺈": "刀", "礻": "示",
    "衤": "衣", "犭": "犬", "飠": "食", "饣": "食", "釒": "金", "钅": "金", "糹": "糸", "纟": "糸", "訁": "言", "讠": "言", "灬": "火", "爫": "爪",
    "罒": "网", "攵": "攴", "⺌": "小", "⺍": "小", "⺮": "竹", "⺶": "羊", "⺷": "羊", "𧾷": "足", "耂": "老", "牜": "牛", "⺧": "牛", "丬": "爿",
    "⺼": "肉", "⺗": "心",
}

# A radical is one this many characters have, so that the list stays one to look through
COMMON = 40

# How far a stroke may be from the original's middle line, in KanjiVG's box of 109 by 109
OFF = 0.7

# Parts of up to this many strokes are whole: 口 isn't 冂 and 一 to anyone
WHOLE = 4


def number(x):
    """In whole hundredths of the box: nobody sees more, and the file is half as big"""
    return str(round(x))


def simpler(points):
    """[points] without those that are hardly off the line through the others (Douglas-Peucker)"""
    if len(points) < 3:
        return points
    (x0, y0), (x1, y1) = points[0], points[-1]
    length = math.hypot(x1 - x0, y1 - y0)

    def off(p):
        return abs((x1 - x0) * (p[1] - y0) - (y1 - y0) * (p[0] - x0)) / length if length else math.hypot(p[0] - x0, p[1] - y0)

    far = max(range(1, len(points) - 1), key=lambda i: off(points[i]))
    if off(points[far]) < OFF:
        return [points[0], points[-1]]
    return simpler(points[:far + 1])[:-1] + simpler(points[far:])


def path(points):
    """A line through [points], smooth but for its corners"""
    points = simpler(points)
    out = "M" + ",".join(map(number, points[0]))
    for i in range(1, len(points) - 1):
        a, b, c = points[i - 1], points[i], points[i + 1]
        turn = abs(math.atan2(c[1] - b[1], c[0] - b[0]) - math.atan2(b[1] - a[1], b[0] - a[0]))
        turn = min(turn, 2 * math.pi - turn)
        if turn > math.radians(50):
            out += "L" + ",".join(map(number, b))
        else:
            out += "Q" + ",".join(map(number, b)) + " " + ",".join(number((p + q) / 2) for p, q in zip(b, c))
    return out + "L" + ",".join(map(number, points[-1]))


def ranges(strokes):
    """1-3.5 for 1, 2, 3, 5"""
    out = []
    for s in sorted(strokes):
        if out and out[-1][1] == s - 1:
            out[-1][1] = s
        else:
            out.append([s, s])
    return ".".join(str(a) if a == b else f"{a}-{b}" for a, b in out)


def leaves(description):
    """The parts of an Ideographic Description Sequence, each with its place in the tree, as "matches" has them"""
    out = []

    def read(i, place):
        c = description[i]
        i += 1
        if c in IDC:
            for n in range(3 if c in THREE else 2):
                i = read(i, place + (n,))
        else:
            out.append((c, place))
        return i

    read(0, ())
    return out


def main():
    if len(sys.argv) < 2:
        sys.exit(__doc__)
    source = Path(sys.argv[1])
    out = Path(sys.argv[2]) if len(sys.argv) > 2 else Path(__file__).resolve().parent.parent / "core/src/main/resources/de/niposch/yomitori/language"
    entries = {e["character"]: e for e in map(json.loads, (source / "dictionary.txt").read_text(encoding="utf-8").splitlines())}
    medians = {e["character"]: e["medians"] for e in map(json.loads, (source / "graphics.txt").read_text(encoding="utf-8").splitlines())}
    known = [c for c in medians if ord(c) >= 0x3400]

    def write(name, header, lines):
        (out / name).write_text("".join(f"# {h}\n" for h in header[:-1]) + SOURCE + header[-1] + "\n" + "\n".join(lines) + "\n", encoding="utf-8", newline="\n")
        print(name, len(lines), (out / name).stat().st_size // 1024, "KB")

    # Levels: the simplified characters, then the traditional forms that aren't simplified characters too
    level, common, traditional = {}, {}, {}
    with open(source / "hsk30-chars.csv", encoding="utf-8-sig", newline="") as f:
        for row in csv.DictReader(f):
            c = row["Hanzi"]
            level[c] = row["Level"][0]
            traditional[c] = [t for t in re.split(r"[|/,; ]*", row["Traditional"]) if t and t != c]
    # A word's use falls about as its rank grows (Zipf's law)
    with zipfile.ZipFile(Path(__file__).resolve().parent.parent / "app/src/main/assets/frequency/zh.zip") as z:
        for word, _, value in json.loads(z.read("term_meta_bank_1.json")):
            for c in set(word):
                common[c] = common.get(c, 0) + 1 / value
    common = {c: common.get(c, 0) for c in level}
    rank = {c: i + 1 for i, c in enumerate(sorted(common, key=lambda c: (-common[c], level[c], c)))}
    of = {}
    for c, forms in traditional.items():
        for t in forms:
            if t not in level:
                of.setdefault(t, c)
    lines = [f"{c}\t{level[c]}\t\t{len(medians.get(c, [])) or ''}\t{rank[c]}" for c in level]
    lines += [f"{t}\t{level[c]}\t\t{len(medians.get(t, [])) or ''}\t{rank[c]}\t{c}" for t, c in of.items()]
    write("hanzi-levels.txt", [
        "Chinese characters: the character, its HSK level (7 for 7-9), nothing, its strokes, how common it is,",
        "and for a traditional form the simplified character",
        "hsk30 (https://github.com/ivankra/hsk30, MIT), the strokes " + MMAH + ", how common from wordfreq (https://github.com/rspeer/wordfreq, CC BY-SA 4.0)"], lines)

    # Parts: China's description where there are several
    ids = {}
    for line in (source / "ids.txt").read_text(encoding="utf-8-sig").splitlines():
        fields = line.split("\t")
        if line.startswith("#") or len(fields) < 3:
            continue
        said = [d for d in fields[2:] if (m := TAG.search(d)) and "G" in m.group(1)] or [d for d in fields[2:] if not TAG.search(d)] or fields[2:]
        d = TAG.sub("", said[0])
        if d != fields[1]:
            ids[fields[1]] = d
    drawn = set(medians)

    def expand(description, depth=0):
        """[description] with the parts phones' fonts don't have written as their own parts, where known"""
        return "".join(
            p if p in IDC or ord(p) <= 0xFFFF or p in drawn else expand(ids[p], depth + 1) if p in ids and depth < 5 else "\u2460"
            for p in description)

    ids = {c: expand(d) for c, d in ids.items()}
    kept = {c for c in ids if c in drawn}
    todo = list(kept)
    while todo:
        for p in ids[todo.pop()]:
            if p not in IDC and p in ids and p not in kept:
                kept.add(p)
                todo.append(p)

    def tier(c):
        if c not in drawn or ord(c) < 0x3400:
            return ""
        l = level.get(c) or level.get(of.get(c))
        return 3 if l is None else 2 if l == "7" else 1

    write("hanzi-parts.txt", [
        "What each Chinese character is built from: the character, its Ideographic Description Sequence, how common",
        "it is (1: HSK 1 to 6, 2: HSK 7 to 9, 3: others, none: only a part of others)",
        "cjkvi-ids (https://github.com/cjkvi/cjkvi-ids): Copyright (c) 2014-2017 CJKVI Database, based on the CHISE IDS Database (https://www.chise.org/ids/), GPL-2.0-or-later"],
        [f"{c}\t{ids[c]}\t{tier(c)}" for c in sorted(kept)])

    # Strokes, and which part each belongs to
    def tree(c, strokes):
        """[c]'s parts with their [strokes], which are its own in order"""
        e = entries.get(c)
        if not e or len(strokes) <= WHOLE or len(e["matches"] or []) != len(strokes):
            return ""
        parts = leaves(e["decomposition"])
        if len(parts) < 2:
            return ""
        own = [[s for s, m in zip(strokes, e["matches"]) if m is not None and tuple(m[:len(place)]) == place] for _, place in parts]
        if not all(own):
            return ""
        return "(" + ",".join(node(p, s) for (p, _), s in zip(parts, own)) + ")"

    def node(p, strokes):
        name = "" if p == "？" or ord(p) > 0xFFFF and p not in drawn else p
        return name + (f"={FORMS[p]}" if name and p in FORMS else "") + ":" + ranges(strokes) + (tree(p, strokes) if name else "")

    lines, written = [], []
    for c in known:
        strokes = [[(x * 109 / 1024, (900 - y) * 109 / 1024) for x, y in s] for s in medians[c]]
        starts = " ".join(f"{number(max(s[0][0] - 6, 1))},{number(max(s[0][1] - 1, 8))}" for s in strokes)
        all_strokes = list(range(1, len(strokes) + 1))
        lines.append(f"{c}\t{c}:{ranges(all_strokes)}{tree(c, all_strokes)}\t{'|'.join(map(path, strokes))}\t{starts}")
        ends = [p for s in strokes for p in (s[0], s[-1])]
        left, top = min(x for x, _ in ends), min(y for _, y in ends)
        width, height = max(x for x, _ in ends) - left, max(y for _, y in ends) - top

        def place(p):
            return f"{round((p[0] - left) * 255 / width) if width else 0:02x},{round((p[1] - top) * 255 / height) if height else 0:02x}"

        written.append((len(strokes), f"<kanji unicode='{ord(c):04X}' strokes='{':'.join(place(s[0]) + '-' + place(s[-1]) for s in strokes)}'/>"))
    arphic = MMAH + ", graphics.txt, derived from Arphic PL KaitiM GB and Arphic PL UKai: Copyright (C) 1994-1999 Arphic Technology Co., Ltd., Arphic Public License (docs/LICENSE-ARPHIC.txt); changed: only the strokes' middle lines, scaled and rounded. The trees are from its dictionary.txt (LGPL-3.0-or-later)"
    write("hanzi-strokes.txt", ["Each Chinese character's strokes as kanji-strokes.txt has them: the character, its tree, its strokes, their numbers' places", arphic], lines)
    written.sort(key=lambda w: w[0])
    (out / "hanzi-written.xml").write_text("<?xml version='1.0' encoding='UTF-8'?>\n<!--\nWhere each stroke starts and ends, made by scripts/make-hanzi.py from\n" + arphic.replace("--", "-") + "\n-->\n<kanjilist>\n" + "\n".join(w for _, w in written) + "\n</kanjilist>\n", encoding="utf-8", newline="\n")
    print("hanzi-written.xml", len(written), (out / "hanzi-written.xml").stat().st_size // 1024, "KB")

    # Radicals: the parts, at any depth, that many characters have
    def parts(c, depth=0):
        found = set()
        for p, _ in leaves(entries[c]["decomposition"]) if c in entries else []:
            if p != "？" and p != c:
                found.add(p)
                if depth < 8 and len(medians.get(p, "?????")) > WHOLE:
                    found |= parts(p, depth + 1)
        return found

    built = {c: parts(c) for c in known}
    count = Counter(p for ps in built.values() for p in ps)
    lines = []
    for p in sorted((p for p, n in count.items() if n >= COMMON and p in medians), key=lambda p: (len(medians[p]), -count[p])):
        e = entries.get(p, {})
        full = entries.get(FORMS.get(p, p), {})
        names = [n.strip() for n in re.split(r"[;,]", re.sub(r"\([^)]*\)", "", e.get("definition") or full.get("definition") or ""))]
        plain = lambda s: "".join(ch for ch in __import__("unicodedata").normalize("NFD", s) if not 0x300 <= ord(ch) < 0x370)
        for y in e.get("pinyin") or full.get("pinyin") or []:
            names += [y, plain(y)]
        having = sorted(c for c in known if p in built[c] or c == p)
        lines.append(f"{p}\t{len(medians[p])}\t{','.join(dict.fromkeys(n for n in names if n))}\t{''.join(having)}")
    write("hanzi-radicals.txt", [
        "The parts to find Chinese characters by, with their strokes, names to find them by (comma-separated) and the characters they're in",
        MMAH + ", dictionary.txt, from Unihan and CJKlib (LGPL-3.0-or-later)"], lines)


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8")
    main()
