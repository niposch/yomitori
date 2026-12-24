#!/usr/bin/env python3
"""Makes the dictionaries that explain a language in itself where there's none to download: app/src/main/assets/definitions/*.zip.

Swedish, Indonesian and Ukrainian are the definitions of those languages' own Wiktionaries (CC BY-SA
4.0), read from Wikimedia's dumps. Korean is the National Institute of Korean Language's Korean Basic
Dictionary (한국어기초사전, CC BY-SA 2.0 KR), written for learners.

Usage: python3 scripts/make-definitions.py sv|id|uk <xxwiktionary-latest-pages-articles.xml.bz2>
       python3 scripts/make-definitions.py ko <zip of github.com/changwoo/krdict-converted>
"""
import bz2
import html
import io
import json
import pathlib
import re
import sys
import xml.etree.ElementTree as ElementTree
import zipfile

OUT = pathlib.Path(__file__).parent.parent / "app/src/main/assets/definitions"
DATE = (2026, 12, 24, 0, 0, 0)
ROWS = 10000
MOST_SENSES = 12

# Where a language's own section begins, in its Wiktionary
SECTION = {
    "sv": re.compile(r"^==\s*Svenska\s*==\s*$"),
    "id": re.compile(r"^==\s*(?:\{\{bahasa\|id\}\}|bahasa Indonesia)\s*==\s*$", re.I),
    "uk": re.compile(r"^\s*(?:=\s*)?\{\{=uk=\}\}"),
}
# Where another one does
OTHER = {"sv": re.compile(r"^==[^=]"), "id": re.compile(r"^==[^=]"), "uk": re.compile(r"^\s*(?:=\s*)?\{\{=[\w-]+=\}\}|^=[^=]")}
# Templates whose text is a label of the sense: "(vardagligt) "
LABELS = {"sv": {"tagg"}, "id": {"label", "lb", "istilah"}, "uk": {"позначка"}}
# Those that are a label by themselves
ABBREVIATIONS = {
    "id": {"kiasan", "cak", "klasik", "arkais", "nonformal", "cakap", "ark"},
    "uk": {"розм.", "геогр.", "діал.", "перен.", "заст.", "зах.", "мед.", "рідко.", "спец.", "лінгв.", "іст.", "бот.", "муз.", "зневажл.", "хім.",
           "військ.", "юр.", "книжн.", "неол.", "біол.", "техн.", "фін.", "анат.", "тех.", "рідк.", "фіз.", "зоол.", "етн.", "політ.", "збірн."},
}
# Those that stand for the word in them
WORDS = {"länka", "länk", "l", "m", "link", "ö"}
# Lines that only say of which word this is a form: the English Wiktionary has those, and lookups go by it
FORMS = {"sv": re.compile(r"\{\{(?:böjning|gammalstavning|dödform)\b"), "id": None, "uk": None}
# What Indonesian Wiktionary's editors marked as copied from a dictionary that isn't free
COPIED = re.compile(r"\{\{rfdef\|id\|[^}]*KBBI", re.I)


def template(language, text):
    """What's left of a template, [text] being what's between its braces"""
    name, *parts = text.split("|")
    name = name.strip()
    plain = [p.strip() for p in parts if "=" not in p and p.strip()]
    if name in LABELS[language]:
        said = [p.split("=", 1)[1].strip() for p in parts if p.strip().startswith("text=")]
        words = said or [p for p in plain if p != language]
        return f"({', '.join(words)}) " if words else ""
    if name in ABBREVIATIONS.get(language, ()):
        return f"({name}) "
    if name in WORDS:
        return next((p for p in reversed(plain) if p != language), "")
    if name == "те саме" and plain:
        return "те саме, що " + plain[0]
    return ""


def clean(language, text):
    # Twice: the dump escapes what's an entity in the page already
    text = html.unescape(html.unescape(text))
    text = re.sub(r"<!--.*?-->|<ref[^>]*/>|<ref.*?</ref>|<math>.*?</math>", "", text)
    # The example after the definition on the same line, which Indonesian's have
    text = re.split(r"<br\s*/?>|:\s*''", text)[0]
    while True:
        less = re.sub(r"\{\{([^{}]*)\}\}", lambda m: template(language, m[1]), text)
        if less == text:
            break
        text = less
    if "{{" in text:
        text = text[:text.index("{{")]
    text = re.sub(r"\[\[(?:Kategori|Category|Категорія|Fil|File|Файл|Berkas):[^\]]*\]\]", "", text, flags=re.I)
    text = re.sub(r"\[\[(?:[^\]|]*\|)?([^\]|]*)\]\]", r"\1", text)
    text = re.sub(r"\[https?://\S+ ?([^\]]*)\]", r"\1", text)
    text = re.sub(r"<sup>([\d−+-]+)</sup>", lambda m: m[1].translate(str.maketrans("0123456789−-+", "⁰¹²³⁴⁵⁶⁷⁸⁹⁻⁻⁺")), text)
    text = re.sub(r"<[^>]*>|'{2,}", "", text)
    text = re.sub(r"\s+", " ", text).replace("( ", "(").replace(" )", ")").replace("()", "").replace("((", "(").replace("))", ")").replace(" .", ".")
    text = re.sub(r"\) \((?=\w)", ", ", text).strip(" ;:,")
    # A label with nothing after it, a question mark or a dash says nothing
    return text if re.search(r"\w{2}|\d", re.sub(r"\([^)]*\)", "", text)) else ""


def wiktionary(language, dump):
    """Each word with its definitions, in the page's order"""
    title, page, own, copied, senses = "", False, False, False, []
    with bz2.open(dump, "rt", encoding="utf-8") as lines:
        for line in lines:
            if "<title>" in line:
                title, page, own, copied, senses = html.unescape(line.strip()[7:-8]), False, False, False, []
            elif "<ns>" in line:
                page = "<ns>0<" in line
            if not page:
                continue
            if "<text" in line:
                line = line[line.index(">", line.index("<text")) + 1:]
            end = "</text>" in line
            line = line.replace("</text>", "").rstrip("\n")
            if SECTION[language].search(line):
                own, copied = True, False
            elif own and OTHER[language].search(line):
                own = False
            elif own and language == "id" and re.match(r"\{\{-\w+-", line):
                copied = False
            elif own and COPIED.search(line):
                copied = True
            elif own and not copied and re.match(r"#[^:*#]", line) and not (FORMS[language] and FORMS[language].search(line)):
                sense = clean(language, line[1:])
                if sense and sense not in senses and sense.strip(".").lower() != title.lower():
                    senses.append(sense)
            if end and senses:
                yield title, senses
                senses = []


# As Yomitan's rules for Korean know them (make-korean-dictionaries.py)
KINDS = {"동사": ("v", "v"), "보조 동사": ("v", "v"), "형용사": ("adj", "adj"), "보조 형용사": ("adj", "adj"), "명사": ("n", ""), "의존 명사": ("n", ""), "부사": ("adv", "")}
LEVELS = {"초급": 3, "중급": 2, "고급": 1}


def feature(node, name):
    return next((f.get("val") for f in node.findall("feat") if f.get("att") == name), None) or ""


def korean(path):
    source = zipfile.ZipFile(path)
    for name in sorted(n for n in source.namelist() if n.endswith(".xml")):
        text = re.sub(rb"[\x00-\x08\x0b\x0c\x0e-\x1f]", b"", source.read(name))
        text = re.sub(rb'val="([^"\n]*)"', lambda m: b'val="' + m[1].replace(b"<", b"&lt;").replace(b">", b"&gt;") + b'"', text)
        for _, entry in ElementTree.iterparse(io.BytesIO(text)):
            if entry.tag != "LexicalEntry":
                continue
            word = feature(entry.find("Lemma"), "writtenForm").strip("-")
            tags, rules = KINDS.get(feature(entry, "partOfSpeech"), ("", ""))
            level = LEVELS.get(feature(entry, "vocabularyLevel"), 0)
            for order, sense in enumerate(entry.findall("Sense")):
                definition = feature(sense, "definition").strip()
                if word and definition:
                    yield [word, "", tags, rules, level * 100 - order, [definition], int(entry.get("val")), ""]
            entry.clear()


def write(language, rows, about):
    OUT.mkdir(parents=True, exist_ok=True)
    path = OUT / f"{language}.zip"
    with zipfile.ZipFile(path, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as out:
        def put(name, value):
            out.writestr(zipfile.ZipInfo(name, DATE), json.dumps(value, ensure_ascii=False, separators=(",", ":")), zipfile.ZIP_DEFLATED, 9)
        put("index.json", {**about, "format": 3, "sourceLanguage": language, "targetLanguage": language})
        for i in range(0, len(rows), ROWS):
            put(f"term_bank_{i // ROWS + 1}.json", rows[i:i + ROWS])
    print(language, len({r[0] for r in rows}), "words", len(rows), "senses", path.stat().st_size, "bytes")


def main():
    language, path = sys.argv[1:]
    if language == "ko":
        return write(language, list(korean(path)), {
            "title": "Korean Basic Dictionary (ko)", "revision": "2019.06.26", "author": "National Institute of Korean Language", "url": "https://krdict.korean.go.kr",
            "attribution": "한국어기초사전, 국립국어원, CC BY-SA 2.0 KR",
        })
    rows = [[word, "", "", "", -order, [sense], i + 1, ""] for i, (word, senses) in enumerate(wiktionary(language, path)) for order, sense in enumerate(senses[:MOST_SENSES])]
    write(language, rows, {
        "title": f"Wiktionary ({language}-{language})", "revision": "2026.12.01", "author": "Wiktionary's authors", "url": f"https://{language}.wiktionary.org",
        "attribution": f"{language}.wiktionary.org, CC BY-SA 4.0",
    })


main()
