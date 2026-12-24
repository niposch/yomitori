#!/usr/bin/env python3
"""Makes the dictionaries of Korean for who speaks another language than English: app/src/main/assets/korean/*.zip.

The words and what they mean are those of the National Institute of Korean Language's Korean Basic
Dictionary (한국어기초사전, https://krdict.korean.go.kr), whose translators gave each meaning in ten
languages (its Korean definitions: make-definitions.py). It's CC BY-SA 2.0 KR, and so are these.

Usage: python3 scripts/make-korean-dictionaries.py <zip of github.com/changwoo/krdict-converted, with the dictionary's XML>
"""
import io
import json
import pathlib
import re
import sys
import xml.etree.ElementTree as ElementTree
import zipfile

LANGUAGES = {"일본어": "ja", "프랑스어": "fr", "스페인어": "es", "아랍어": "ar", "베트남어": "vi", "타이어": "th", "인도네시아어": "id", "러시아어": "ru"}
# As Yomitan's rules for Korean know them
KINDS = {"동사": ("v", "v"), "보조 동사": ("v", "v"), "형용사": ("adj", "adj"), "보조 형용사": ("adj", "adj"), "명사": ("n", ""), "의존 명사": ("n", ""), "부사": ("adv", "")}
LEVELS = {"초급": 3, "중급": 2, "고급": 1}
OUT = pathlib.Path(__file__).parent.parent / "app/src/main/assets/korean"
DATE = (2026, 12, 24, 0, 0, 0)
ROWS = 10000


def feature(node, name):
    return next((f.get("val") for f in node.findall("feat") if f.get("att") == name), None) or ""


def main():
    banks = {code: [] for code in LANGUAGES.values()}
    source = zipfile.ZipFile(sys.argv[1])
    for name in sorted(n for n in source.namelist() if n.endswith(".xml")):
        # Characters XML hasn't, and one text with brackets in it
        text = re.sub(rb"[\x00-\x08\x0b\x0c\x0e-\x1f]", b"", source.read(name))
        text = re.sub(rb'val="([^"\n]*)"', lambda m: b'val="' + m[1].replace(b"<", b"&lt;").replace(b">", b"&gt;") + b'"', text)
        for _, entry in ElementTree.iterparse(io.BytesIO(text)):
            if entry.tag != "LexicalEntry":
                continue
            word = feature(entry.find("Lemma"), "writtenForm").strip("-")
            tags, rules = KINDS.get(feature(entry, "partOfSpeech"), ("", ""))
            level = LEVELS.get(feature(entry, "vocabularyLevel"), 0)
            for order, sense in enumerate(entry.findall("Sense")):
                for translated in sense.findall("Equivalent"):
                    code = LANGUAGES.get(feature(translated, "language"))
                    glosses = [g.strip() for g in re.split("[;،]" if code == "ar" else ";", feature(translated, "lemma")) if g.strip()]
                    if code and word and glosses:
                        banks[code].append([word, "", tags, rules, level * 100 - order, glosses, int(entry.get("val")), ""])
            entry.clear()
    OUT.mkdir(parents=True, exist_ok=True)
    for code, rows in banks.items():
        with zipfile.ZipFile(OUT / f"{code}.zip", "w", zipfile.ZIP_DEFLATED, compresslevel=9) as out:
            def put(name, value):
                out.writestr(zipfile.ZipInfo(name, DATE), json.dumps(value, ensure_ascii=False, separators=(",", ":")), zipfile.ZIP_DEFLATED, 9)
            put("index.json", {
                "title": f"Korean Basic Dictionary ({code})", "revision": "2019.06.26", "format": 3, "sourceLanguage": "ko", "targetLanguage": code,
                "author": "National Institute of Korean Language", "url": "https://krdict.korean.go.kr",
                "attribution": "한국어기초사전, 국립국어원, CC BY-SA 2.0 KR",
            })
            for i in range(0, len(rows), ROWS):
                put(f"term_bank_{i // ROWS + 1}.json", rows[i:i + ROWS])
        print(code, len(rows), (OUT / f"{code}.zip").stat().st_size)


main()
