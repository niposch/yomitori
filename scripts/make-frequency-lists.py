#!/usr/bin/env python3
"""Makes the frequency dictionaries for the languages other than Japanese: app/src/main/assets/frequency/*.zip.

How often a word is used comes from wordfreq (https://github.com/rspeer/wordfreq), whose lists
count each form as it's written, in lower case. Here a form's count goes to the words it's a form
of, as Wiktionary's inflection tables have them (the wty dictionaries the app downloads), so ranks
are the words': hat, hatte and gehabt all count for haben. Of several words, each gets its share by
how common its own dictionary form is.

wordfreq's data and Wiktionary's are CC BY-SA 4.0, and so are these lists.

Usage: python3 scripts/make-frequency-lists.py <wordfreq's wheel> <folder with wty-xx-en.zip and cedict.zip>
"""
import collections
import gzip
import json
import pathlib
import struct
import sys
import zipfile

LANGUAGES = "en es fr de it ko zh pt ru nl sv tr pl el uk cs id".split()
WORDS = 30000
OUT = pathlib.Path(__file__).parent.parent / "app/src/main/assets/frequency"
DATE = (2026, 12, 23, 0, 0, 0)


def unpack(data):
    """The little of MessagePack that wordfreq's lists have: lists, maps, text and small numbers"""
    at = 0

    def take(n):
        nonlocal at
        at += n
        return data[at - n:at]

    def number(n):
        return int.from_bytes(take(n), "big")

    def read():
        b = number(1)
        if b < 0x80: return b
        if b < 0x90: return {read(): read() for _ in range(b & 15)}
        if b < 0xa0: return [read() for _ in range(b & 15)]
        if b < 0xc0: return take(b & 31).decode()
        if b == 0xc0: return None
        if b in (0xc2, 0xc3): return b == 0xc3
        if b in (0xcc, 0xcd, 0xce): return number(1 << (b - 0xcc))
        if b in (0xd9, 0xda, 0xdb): return take(number(1 << (b - 0xd9))).decode()
        if b in (0xdc, 0xdd): return [read() for _ in range(number(2 << (b - 0xdc)))]
        if b in (0xde, 0xdf): return {read(): read() for _ in range(number(2 << (b - 0xde)))}
        if b == 0xcb: return struct.unpack(">d", take(8))[0]
        raise ValueError(hex(b))

    return read()


def frequencies(wheel, language):
    """Each word's frequency: wordfreq has the words of each hundredth of a decibel together, the commonest first"""
    names = [n for n in wheel.namelist() if n.endswith(f"_{language}.msgpack.gz") and ("large_" in n or "small_" in n)]
    buckets = unpack(gzip.decompress(wheel.read(sorted(names)[0])))
    assert buckets[0]["format"] == "cB"
    return {word: 10 ** (-i / 100) for i, bucket in enumerate(buckets[1:]) for word in bucket}


def dictionary(path):
    """The dictionary's own words, and the words each other form is a form of"""
    words, forms = set(), collections.defaultdict(set)
    with zipfile.ZipFile(path) as z:
        for name in z.namelist():
            if not name.startswith("term_bank_"): continue
            for row in json.loads(z.read(name)):
                for item in row[5]:
                    if isinstance(item, list): forms[row[0].lower()].add(item[0])
                    else: words.add(row[0])
    return words, forms


def main():
    wheel = zipfile.ZipFile(sys.argv[1])
    folder = pathlib.Path(sys.argv[2])
    OUT.mkdir(parents=True, exist_ok=True)
    for language in LANGUAGES:
        count = frequencies(wheel, language)
        words, forms = dictionary(folder / ("cedict.zip" if language == "zh" else f"wty-{language}-en.zip"))
        by_lower = collections.defaultdict(set)
        for word in words: by_lower[word.lower()].add(word)
        total = collections.Counter()
        for form, f in count.items():
            of = by_lower.get(form, set()) | {w for w in forms.get(form, ()) if w in words}
            # Korean is counted by its stems: 먹 for 먹다
            if language == "ko" and form + "다" in words: of = of | {form + "다"}
            if not of: continue
            # The lists don't say the case: abbreviations (IN, TO) only where there's no other word, and
            # names (March) a little of what the plain word has, but in German, where nouns are written so
            of = {w for w in of if not w.isupper() or not any(o.lower() == w.lower() and not o.isupper() for o in of)}
            shares = {w: (count.get(w.lower(), 0) + 1e-9) * (0.1 if language != "de" and w != w.lower() and w.lower() in of else 1) for w in of}
            # A form with an entry of its own (was, left) is mostly the word it's a form of
            if any(w.lower() != form for w in of): shares = {w: share * (0.2 if w.lower() == form else 1) for w, share in shares.items()}
            for w, share in shares.items(): total[w] += f * share / sum(shares.values())
        ranked = [w for w, _ in total.most_common(WORDS)]
        rows = [[w, "freq", i + 1] for i, w in enumerate(ranked)]
        index = {
            "title": f"Word frequency ({language})", "revision": "2026.12.23", "format": 3, "frequencyMode": "rank-based",
            "sourceLanguage": language, "author": "wordfreq by Robyn Speer; Wiktionary's inflections",
            "url": "https://github.com/rspeer/wordfreq",
            "description": f"The {len(rows)} most used words, by how often all their forms are used together. CC BY-SA 4.0.",
        }
        with zipfile.ZipFile(OUT / f"{language}.zip", "w", zipfile.ZIP_DEFLATED, compresslevel=9) as z:
            for name, value in (("index.json", index), ("term_meta_bank_1.json", rows)):
                z.writestr(zipfile.ZipInfo(name, DATE), json.dumps(value, ensure_ascii=False, separators=(",", ":")), zipfile.ZIP_DEFLATED, 9)
        print(language, len(count), len(rows), (OUT / f"{language}.zip").stat().st_size // 1024, "KB", " ".join(ranked[:14]), "|", " ".join(ranked[3000:3008]))


main()
