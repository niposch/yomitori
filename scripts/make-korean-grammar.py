#!/usr/bin/env python3
"""What the Korean endings mean, with an example: core's language/ko-grammar.json. The endings
are those the deinflector knows (ko-transforms.json); what's said of each is Wiktionary's
(CC BY-SA 4.0), out of its dictionary for Yomitan, given as a file:

    python scripts/make-korean-grammar.py wty-ko-en.zip

Endings Wiktionary doesn't explain, or only as an old or regional form, are left out."""
import io, json, re, sys, zipfile

RESOURCES = "core/src/main/resources/de/niposch/yomitori/language/"
# Wiktionary's sense by its beginning, where the first one is another ending written the same
SENSE = {"-지": "Used to contrast", "-자": "let's", "-는": "that is", "-게": "-ly", "-다가": "and then"}
LEFT_OUT = {"-다", "-더", "-디", "-(으)뇨", "-(으)사", "-(으)이", "-(으)와", "-야", "-(으)ㄹ세", "-(으)매", "-소", "-(으)오", "-(으)우", "-데", "-단", "-(으)란", "-(으)리", "-네", "-(으)마", "-(으)ㄹ", "-(으)ㄴ", "-(으)ㄹ께", "-(으)ㄹ깝쇼", "-올시다", "-요", "-느냐",
            "-((느)ㄴ)다고", "-(으)라니", "-(으)래요", "-자구", "-자고", "-(느)ㄴ다"}
NOT_TODAYS = re.compile(r"[Aa]rchaic|obsolete|dialect|Pyongan|Yukjin|Hamgyong|Jeolla|Gyeongsang|Jeju|North Korea|\(dated\)|poetic|See the entry|^See |particle|marker\)|clipping|[Aa]lternative form|topic|accusative")

def spellings(name):
    out = [name]
    for mark, ways in (("((느)ㄴ)", ["는", "ㄴ", ""]), ("(느)ㄴ", ["는", "ㄴ"]), ("(으/느)ㄴ", ["는", "은", "ㄴ"]), ("(으/느)", ["으", "느", ""]), ("(으)", ["으", ""]), ("(이)", ["이", ""])):
        out = [s.replace(mark, w) for s in out for w in (ways if mark in s else [""])]
    # As written: 을게, ㄹ게
    out += [s.replace("-으ㄹ", "-을").replace("-으ㄴ", "-은").replace("-으ㅁ", "-음") for s in out]
    return list(dict.fromkeys(out))

def text(node):
    if isinstance(node, str): return node
    if isinstance(node, list): return "".join(map(text, node))
    return text(node.get("content", "")) if isinstance(node, dict) else ""

def all_of(node, kind):
    if isinstance(node, list): return [x for n in node for x in all_of(n, kind)]
    if not isinstance(node, dict): return []
    data = node.get("data")
    return [node] if isinstance(data, dict) and data.get("content") == kind else all_of(node.get("content"), kind)

def senses(row):
    """Its meanings, each with its examples and their translations"""
    out = []
    for glosses in all_of(row[5], "glosses"):
        for item in glosses["content"] if isinstance(glosses["content"], list) else [glosses["content"]]:
            first = item["content"][0] if isinstance(item["content"], list) else item["content"]
            inner = first["content"] if isinstance(first, dict) else [first]
            gloss = "".join(x for x in inner if isinstance(x, str)) if isinstance(inner, list) else inner
            examples = []
            for e in all_of(item, "example-sentence"):
                a, b = all_of(e, "example-sentence-a"), all_of(e, "example-sentence-b")
                if a and b: examples.append((re.sub(r"\s+", " ", text(a[0])).strip(), re.sub(r"\s+", " ", text(b[-1])).strip()))
            out.append((re.sub(r"\s+", " ", gloss).strip(), examples))
    return out

entries = {}
with zipfile.ZipFile(sys.argv[1]) as z:
    for name in z.namelist():
        if name.startswith("term_bank"):
            for row in json.loads(z.read(name)):
                if row[0].startswith("-") and row[2] != "non-lemma": entries.setdefault(row[0], []).append(row)

points = []
with io.open(RESOURCES + "ko-transforms.json", encoding="utf-8") as f:
    transforms = json.load(f)["transforms"]
for transform in transforms:
    name = transform["name"]
    if name in LEFT_OUT: continue
    found = [s for spelling in spellings(name) for row in entries.get(spelling, []) for s in senses(row)]
    examples = [e for _, es in found for e in es]
    # "Post-vowel allomorphic form of -으면 (-eumyeon, “if, when”)" says it too
    def meaning(gloss):
        m = re.search(r"form of .*?“(.+?)”", gloss)
        return m.group(1) if m else "" if "allomorph" in gloss else gloss
    wanted = SENSE.get(name)
    good = [(meaning(g), es) for g, es in found if meaning(g) and not NOT_TODAYS.search(g) and (not wanted or g.startswith(wanted))]
    if not good: continue
    said, own = good[0]
    said = re.sub(r"^Used other than .*?: used", "used", re.sub(r"\. See there.*", "", said))
    example = min((e for e in own or examples if len(e[0]) > 4), key=lambda e: abs(len(e[0]) - 14), default=("", ""))
    points.append({"id": "ko_" + name.strip("-"), "name": name, "meaning": said.strip(" :."), "example": example[0], "translation": example[1]})
with io.open(RESOURCES + "ko-grammar.json", "w", encoding="utf-8", newline="\n") as out:
    out.write("[\n" + ",\n".join(json.dumps(p, ensure_ascii=False) for p in points) + "\n]\n")
print(len(points), "endings")
