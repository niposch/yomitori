#!/usr/bin/env python3
"""The commonest words of each language with an alphabet, one language a line, its code first:
core's language/common-words.txt, by which LanguageGuess tells a picture's language. From the
frequency lists in the app (app/src/main/assets/frequency, made by make-frequency-lists.py;
CC BY-SA 4.0). Run it from the repository's root after those change."""
import io, json, re, zipfile

WORDS = 8000

with io.open("core/src/main/resources/de/niposch/yomitori/language/common-words.txt", "w", encoding="utf-8", newline="\n") as out:
    for language in "en es fr de it pt nl sv tr pl cs id ru uk".split():
        rows = []
        with zipfile.ZipFile(f"app/src/main/assets/frequency/{language}.zip") as z:
            for name in sorted(n for n in z.namelist() if n.startswith("term_meta")):
                rows += json.loads(z.read(name))
        words = {}
        for term, _, rank in sorted(rows, key=lambda row: row[2]):
            if re.fullmatch(r"[^\W\d_]+", term):
                words.setdefault(term.lower())
            if len(words) == WORDS:
                break
        out.write(" ".join([language, *words]) + "\n")
