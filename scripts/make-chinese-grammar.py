#!/usr/bin/env python3
"""Chinese grammar patterns with their HSK level, meaning and an example: core's
language/zh-grammar.json, for GrammarPatterns. From Chinese Zero to Hero's grammar and
vocabulary lists (https://github.com/openlanguageprofiles/olp-zh-zerotohero; the grammar is
CC0, of the vocabulary only which characters are written otherwise is used):

    python scripts/make-chinese-grammar.py zerotohero-zh-grammar.csv zerotohero-zh-vocabulary.csv

Its structures (对 N 感兴趣/有兴趣, 除了……以外) become expressions to find them by, for simplified
and traditional characters. Those that are only a word (几乎 #) are left to the dictionary, and
those that as written find mostly other things are put right in BY_HAND or left out."""
import csv, io, json, re, sys

HAN = "\u4e00-\u9fff"
# What stands for a clause, which may have a comma in it, and for a word: V, N1, RESULT, #
CLAUSE, WORD = "…", "＿"
IN = {CLAUSE: r"[^。！？!?；;\n]{1,14}?", WORD: r"[^，,、。！？!?；;：:\n]{1,8}?"}

LEFT_OUT = {2, 74, 104, 133, 135, 163, 364, 574, 578, 618, 634, 11, 16, 21, 31, 35, 41, 58, 66, 68, 88, 108, 111, 120, 130, 131, 132, 150, 165, 169, 200, 264, 313, 329, 435, 522, 559, 607, 676}
BY_HAND = {
    100: "(?:不要|别)(?!人|的|处)＿了", 109: "比(?!赛|较|如|方|例)＿得", 115: "没有?＿过", 117: r"过[一二两三四五六七八九十几好多\d]+次",
    119: "(?:就|快)要＿了", 125: "了就", 152: "对＿没有?兴趣", 161: "越(?!来)＿越(?!来)", 162: "跟＿(?<!不)一样", 164: "没有＿(?:这么|那么)", 166: "得多",
    197: "[不没]被", 178: "先…(?:再|又)…然后", 295: "再(?!见|说|来)＿也", 331: "可(?![能以是做爱怕惜靠见乐])[^，。、？]{1,4}了", 362: "(.)着\\1着", 363: r"一(?![分样个起些点])＿就",
    422: "(.)来\\1去", 436: "[得不]过来", 457: "为＿所(?!以|有)", 508: "一来…二来", 569: "把＿给＿了", 593: "未免有[些点]", 594: "(?:仅仅|只不过)…而已",
    611: r"说(.{1,2})就\1", 636: r"东[一\d]＿西[一\d]", 649: "与其…倒不如", 660: r"能(.{1,2})就\1", 663: r"左[一\d]＿右[一\d]", 664: "(?:莫非|难道)…不成", 691: "放在眼里",
}

def expression(structure):
    """What finds [structure]; None if it's only a word, or nothing sure"""
    s = re.sub(r"\([^)]*[a-z\u00c0-\u024f][^)]*\)|（[^）]*[a-z][^）]*）", "", structure)  # (zhòng)
    s = s.replace("（", "(").replace("）", ")").replace("Ｏ", "O").replace("Ｖ", "V")
    s = re.sub(r"[+?？!！。，,\s]+", " ", s).strip()
    s = re.sub(r"…+|\.{3,}|～|CLAUSE\d?|S\d", CLAUSE, s)
    s = re.sub(r"[A-Z][A-Za-z]*\d*|#", WORD, s)
    s = re.sub(rf"([{CLAUSE}{WORD}])(?:[\s/]*[{CLAUSE}{WORD}])+", lambda m: CLAUSE if CLAUSE in m.group() else WORD, s)
    if re.search(rf"[^{HAN}{CLAUSE}{WORD}/() ]", s):
        return None
    out, sure = "", 0
    for part in re.findall(rf"\([^)]*\)|[{CLAUSE}{WORD}]|[{HAN}/]+", s):
        if part in IN:
            out += part
            continue
        words = [w for w in re.sub(rf"[(){CLAUSE}{WORD} ]", "", part).split("/") if w]
        if not words:
            continue
        either = words[0] if len(words) == 1 else "(?:" + "|".join(sorted(words, key=len, reverse=True)) + ")"
        out += f"(?:{either})?" if part.startswith("(") else either
        sure += 0 if part.startswith("(") else min(map(len, words))
    begins = out[:1] in IN
    out = out.strip(CLAUSE + WORD)
    # 几乎 # is only a word; V 起来 and ……的时候 say more than theirs
    if sure < 2 or not begins and CLAUSE not in out and WORD not in out:
        return None
    return out

# 这 as 這, 后 as 後 too
other = {}
with io.open(sys.argv[2], encoding="utf-8-sig", newline="") as f:
    for row in csv.DictReader(f):
        simplified, traditional = row["simplified"], row["traditional"]
        if len(simplified) == len(traditional):
            for a, b in zip(simplified, traditional):
                if a != b and re.match(f"[{HAN}]{{2}}", a + b):
                    other.setdefault(a, set()).add(b)

def both(expression):
    out, inside = "", False
    for c in expression:
        inside = c == "[" or inside and c != "]"
        out += IN.get(c) or (c + "".join(sorted(other[c])) if inside else "[" + c + "".join(sorted(other[c])) + "]") if c in IN or c in other else c
    return out

points, seen = [], set()
with io.open(sys.argv[1], encoding="utf-8-sig", newline="") as f:
    for row in csv.DictReader(f):
        name, meaning = row["Structure"].strip(), row["English Equivalent"].strip()
        example, translation = row["Example"].strip(), row["Example Translation"].strip()
        number = int(row["ID"]) if row["ID"].isdigit() else 0
        if number in LEFT_OUT or len(example) < 3 or not row["Code"][:1].isdigit() or not meaning or re.search(r"\b[Ss]ee\b", meaning) and number not in BY_HAND:
            continue
        found = BY_HAND.get(number) or expression(name)
        if not found or found in seen:
            continue
        seen.add(found)
        tidy = lambda s: re.sub(r"\s+", " ", s).strip()
        points.append({"id": f"zh_{number:03}", "name": tidy(name.replace("+", " ")), "level": int(row["Code"][0]), "meaning": tidy(meaning),
                       "example": tidy(example), "translation": tidy(translation), "find": both(found)})
points.sort(key=lambda p: p["level"])
with io.open("core/src/main/resources/de/niposch/yomitori/language/zh-grammar.json", "w", encoding="utf-8", newline="\n") as out:
    out.write("[\n" + ",\n".join(json.dumps(p, ensure_ascii=False) for p in points) + "\n]\n")
print(len(points), "patterns")
