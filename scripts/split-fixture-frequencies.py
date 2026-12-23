#!/usr/bin/env python3
"""Puts freely licensed frequencies in WordSplitterTest's split-words.tsv, in place of those of the
dictionaries SplitFixture took the words from: places by how often the Tanaka Corpus' index has a
word (https://www.edrdg.org/wiki/index.php/Tanaka_Corpus, sentences from Tatoeba, CC BY 2.0 FR).

Usage: scripts/split-fixture-frequencies.py examples.utf.gz   (from http://ftp.edrdg.org/pub/Nihongo/)
"""
import bisect
import collections
import gzip
import json
import re
import sys

WORDS = "core/src/test/resources/de/niposch/yomitori/dictionary/split-words.tsv"
HEADER = (
    "# From Jitendex (https://jitendex.org, CC BY-SA 4.0, from JMdict) and JMnedict (EDRDG, CC BY-SA 4.0), by SplitFixture; "
    "frequencies counted in the Tanaka Corpus (EDRDG, sentences from Tatoeba, CC BY 2.0 FR) by scripts/split-fixture-frequencies.py; "
    "under CC BY-SA 4.0"
)
KANA = re.compile("^[ぁ-んァ-ヶー]+$")
# Phrases (気がある) are one word in the index, and none in frequency lists
PHRASE = re.compile("[^ぁ-ん][をがに][^をがに]")
# 良い(いい)[01]{いい}~ : the dictionary's word, its reading, sense and how the sentence writes it
TOKEN = re.compile(r"^([^(\[{~|]+)(?:\|\d+)?(?:\(([^)]*)\))?(?:\[\d+\])?(?:\{([^}]*)\})?~?$")

written, in_kana = collections.Counter(), collections.Counter()  # in_kana: words with kanji, written without
with gzip.open(sys.argv[1], "rt", encoding="utf-8") as file:
    for line in file:
        if not line.startswith("B: "):
            continue
        for token in line[3:].split():
            match = TOKEN.match(token)
            if not match or PHRASE.search(match[1]):
                continue
            word, reading, form = match[1], match[2], match[3] or match[1]
            # The index has 為に as one word, frequency lists have ため and に
            if word == "為に":
                word, reading, form = "為", "ため", form.removesuffix("に")
            if KANA.match(form) and not KANA.match(word):
                in_kana[word] += 1
                # The dictionary's form where the index says it: やめる for 止める(やめる){やめ}
                written[reading if reading and KANA.match(reading) else form] += 1
            else:
                written[word] += 1
# The dictionary calls these common words, but the corpus has none: rarer than all it has
COMMON_SCORE = 100
descending = sorted(-count for count in written.values())


def frequency(count, kana):
    """[count] as a place, written as a dictionary's frequencies are"""
    if not count:
        return []
    place = bisect.bisect_left(descending, -count) + 1
    return [json.dumps([{"value": place, "displayValue": f"{place}㋕" if kana else str(place)}], ensure_ascii=False, separators=(",", ":"))]


rows = []
with open(WORDS, encoding="utf-8") as file:
    for line in file.read().splitlines()[1:]:
        term = line.split("\t")[:5]
        word = term[0]
        values = frequency(written[word], bool(KANA.match(word))) + frequency(in_kana[word], True)
        if not values and term[4] == "0" and int(term[3]) >= COMMON_SCORE:
            values = frequency(0.5, bool(KANA.match(word)))
        rows.append("\t".join([*term, " ".join(values)]))
with open(WORDS, "w", encoding="utf-8", newline="\n") as file:
    file.write("\n".join([HEADER, *rows]) + "\n")
