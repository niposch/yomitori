package de.niposch.yomitori

import de.niposch.yomitori.anki.Html
import de.niposch.yomitori.japanese.Grammar
import de.niposch.yomitori.japanese.Romaji
import de.niposch.yomitori.language.Language
import org.json.JSONArray
import java.text.Normalizer

/**
 * The grammar guide's page, as HTML: every construction Yomitori can point out in a sentence
 * ([Grammar.pointsOf]), a level at a time (or a kind of form: its verbs', its cases…), each a card with its name and meaning, which a tap opens for how
 * it's formed and an example. Those "Got it" was tapped on come last in their level. What's
 * tapped goes to Yomitori as yomitori({type…}): "known" (Got it, or not any more), "level" (the
 * one shown), "search" ([search] says what's found, setFound() shows it), "word" (look up the
 * example's word at an offset).
 */
class GrammarPage(private val language: Language, points: List<Grammar.Point>) {
    /** A card: a construction, with the [ids] of all the rules that find it (two are called 〜ものの) */
    class Entry(val point: Grammar.Point, val ids: List<String>) {
        val id get() = point.id
        val level get() = point.tab
    }

    /** The page's colours: the results', behind a card ([card]), and one for each level in turn ([levels]) */
    class Look(val colors: ResultsHtml.Colors, val card: String, val levels: List<String>)

    /** Whether its constructions are the forms words have, called what English calls them (Past, Genitive) */
    private val hasForms = language.code !in setOf("ja", "zh", "ko")

    val entries: List<Entry> = points.groupBy { it.name to it.level }.values.map { same -> Entry(same.first(), same.map { it.id }) }

    /** The levels' names, in the order they come in */
    val levels: List<String> = entries.map { it.level }.distinct()

    /**
     * The page, opened on [level] (the first if there's no such), with the constructions [known]
     * ticked; [fonts]: the styles with the app's font; [note]: a line below them all, if there's something to say
     */
    fun html(known: Set<String>, level: String?, look: Look, fonts: String = "", note: String = ""): String = buildString {
        val shown = level?.takeIf { it in levels } ?: levels.first()
        append("<!doctype html><html><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width\"><style>")
        append(fonts).append(style(look))
        append("</style></head><body><header><input id=\"q\" type=\"search\" autocomplete=\"off\" aria-label=\"Search\" placeholder=\"")
        append(if (language.isJapanese) "たい, tai, want to…" else "Search").append("\">")
        if (levels.size > 1) {
            append("<nav>")
            for ((i, name) in levels.withIndex()) {
                append("<button data-level=\"").append(Html.escape(name)).append("\" style=\"--level: ").append(color(look, i)).append("\">")
                    .append(Html.escape(name)).append("</button>")
            }
            append("</nav>")
        }
        append("</header><div id=\"progress\"><div id=\"bar\"><i></i></div><span id=\"count\"></span></div><main>")
        for ((i, name) in levels.withIndex()) {
            val (done, open) = entries.filter { it.level == name }.partition { it.isKnown(known) }
            for (entry in open + done) card(entry, entry in done, color(look, i))
        }
        append("</main><p id=\"none\" hidden>Nothing found</p>")
        if (note.isNotEmpty()) append("<p id=\"note\">").append(Html.escape(note)).append("</p>")
        append("<script>").append(SCRIPT)
        append("showLevel(").append(quote(shown)).append(");</script></body></html>")
    }

    /** The script that ticks the constructions [known], and no others */
    fun knownScript(known: Set<String>): String = "setKnown(" + JSONArray(entries.filter { it.isKnown(known) }.map { it.id }) + ");"

    /** The script that shows what's found for [query], or the level again if it's empty */
    fun foundScript(query: String): String = if (query.isBlank()) "setFound(null);" else "setFound(" + JSONArray(search(query).map { it.id }) + ");"

    /**
     * The constructions for [query], the closest first: one called that, one whose name starts
     * with it, one with it in its name (in romaji too), then those whose meaning has all its words.
     */
    fun search(query: String): List<Entry> {
        val typed = plain(query)
        if (typed.isEmpty()) return emptyList()
        val kana = if (language.isJapanese) plain(Romaji.toKana(typed)).takeIf { k -> k.none { it in 'a'..'z' } } else null
        val wanted = setOfNotNull(typed, kana)
        val words = WORD.findAll(fold(query)).map { it.value }.toList()
        fun rank(entry: Entry): Int? {
            val names = entry.point.name.replace(ASIDE, "").split('／', '/').map(::plain)
            return when {
                names.any { it in wanted } -> 0
                names.any { name -> wanted.any { name.startsWith(it) } } -> 1
                names.any { name -> wanted.any { it in name } } -> 2
                words.isNotEmpty() && WORD.findAll(fold(entry.point.short)).map { it.value }.toList().let { meaning -> words.all { w -> meaning.any { it.startsWith(w) } } } -> 3
                else -> null
            }
        }
        return entries.mapNotNull { e -> rank(e)?.let { e to it } }.sortedBy { it.second }.map { it.first }
    }

    private fun Entry.isKnown(known: Set<String>) = ids.any { it in known }

    private fun StringBuilder.card(entry: Entry, known: Boolean, color: String) {
        val point = entry.point
        val code = language.code
        append("<details class=\"").append(if (known) "known" else "").append("\" data-id=\"").append(Html.escape(entry.id))
            .append("\" data-in=\"").append(Html.escape(entry.level)).append("\" style=\"--level: ").append(color).append("\"><summary><span class=\"name\"").append(if (hasForms) "" else " lang=\"$code\"").append(">")
            .append(Html.escape(point.name)).append("</span><span class=\"tick\" aria-label=\"Got it\">✓</span>")
        if (levels.size > 1) append("<span class=\"level\">").append(Html.escape(entry.level)).append("</span>")
        val gloss = gloss(point)
        // Opened, the whole explanation takes the short one's place
        append("<span class=\"short").append(if (gloss != point.short) " cut" else "").append("\">").append(Html.escape(gloss)).append("</span></summary>")
        if (gloss != point.short) append("<p class=\"whole\">").append(Html.escape(point.short)).append("</p>")
        if (point.formation.isNotEmpty()) append("<p class=\"formation\">").append(Html.escape(point.formation)).append("</p>")
        if (point.example.isNotEmpty()) {
            append("<p class=\"example\" lang=\"").append(code).append("\">")
            var at = 0
            for (range in marked(point)) {
                append(Html.escape(point.example.substring(at, range.first))).append("<b>").append(Html.escape(point.example.substring(range))).append("</b>")
                at = range.last + 1
            }
            append(Html.escape(point.example.substring(at))).append("</p>")
        }
        if (point.translation.isNotEmpty()) append("<p class=\"translation\">").append(Html.escape(point.translation)).append("</p>")
        append("<button class=\"got\" aria-pressed=\"").append(known).append("\">Got it</button></details>")
    }

    /** What [point] means as English would say it ("let's ~"), where its meaning has that after an explanation; else [Grammar.Point.brief] */
    private fun gloss(point: Grammar.Point) = GLOSS.find(point.short)?.groupValues?.get(1) ?: point.brief

    /** Where [point]'s example has it: where its file says, or what it's called: the parts of the first of its names that's all in it, else those there are */
    private fun marked(point: Grammar.Point): List<IntRange> {
        if (point.marked.isNotEmpty() || hasForms) return point.marked
        val names = point.name.replace(ASIDE, "").split('／', '/').map { name ->
            var at = 0
            name.split('〜', '～', '~', '＋', ' ', '…').map { it.removeSuffix("する") }.filter { it.length > 1 }.map { part ->
                val start = point.example.indexOf(part, at, ignoreCase = true)
                if (start < 0) null else (start until start + part.length).also { at = it.last + 1 }
            }
        }
        return (names.firstOrNull { it.isNotEmpty() && null !in it } ?: names.maxBy { it.count { part -> part != null } }).filterNotNull()
    }

    private fun color(look: Look, level: Int) = look.levels[level % look.levels.size]

    private fun quote(text: String) = org.json.JSONObject.quote(text).replace("</", "<\\/")

    private fun style(look: Look) = look.colors.run { """
        * { box-sizing: border-box; }
        body { margin: 0 auto; max-width: 1200px; padding: 0 16px 32px; color: $text; background: $background; font-family: Yomitori, sans-serif; overflow-wrap: anywhere; }
        [hidden] { display: none !important; }
        button { font: inherit; color: inherit; border: none; background: none; cursor: pointer; }
        header { position: sticky; top: 0; z-index: 1; display: flex; flex-wrap: wrap; gap: 8px; padding: 10px 0; background: $background; }
        #q { flex: 1 1 260px; min-width: 0; height: 44px; padding: 0 16px; font: inherit; color: inherit; border: none; border-radius: 22px; outline: none; background: ${look.card}; }
        #q:focus { box-shadow: 0 0 0 2px $accent; }
        #q::placeholder { color: $secondary; opacity: 0.8; }
        nav { flex: 0 1 auto; display: flex; gap: 6px; overflow-x: auto; scrollbar-width: none; }
        nav::-webkit-scrollbar { display: none; }
        nav button { flex: 1 0 auto; min-width: 46px; height: 44px; padding: 0 10px; border-radius: 22px; color: $secondary; }
        nav button.on { background: var(--level); color: $text; font-weight: bold; }
        #progress { display: flex; align-items: center; gap: 10px; padding: 2px 4px 10px; color: $secondary; font-size: 0.85em; }
        #bar { flex: 1; height: 8px; border-radius: 4px; overflow: hidden; background: ${look.card}; }
        #bar i { display: block; height: 100%; width: 0; border-radius: 4px; background: $accent; transition: width 0.3s; }
        main { display: grid; grid-template-columns: repeat(auto-fill, minmax(min(290px, 100%), 1fr)); gap: 10px; align-items: start; }
        details { border-radius: 20px; background: ${look.card}; overflow: hidden; }
        summary { display: grid; grid-template-columns: 1fr auto auto; gap: 2px 8px; min-height: 48px; padding: 12px 16px; list-style: none; cursor: pointer; }
        summary::-webkit-details-marker { display: none; }
        .name { font-weight: bold; font-size: 1.15em; }
        .short { grid-column: 1 / -1; color: $secondary; font-size: 0.92em; }
        [open] .cut { display: none; }
        .whole { margin-top: -8px; color: $secondary; font-size: 0.92em; }
        .tick { display: none; color: $accent; font-weight: bold; }
        .known .tick { display: block; }
        .known:not([open]) .name, .known:not([open]) .short { opacity: 0.55; }
        .level { display: none; align-self: start; padding: 1px 8px; border-radius: 10px; background: var(--level); font-size: 0.8em; }
        .searching .level { display: block; }
        details p { margin: 0 16px 8px; }
        .formation { color: $secondary; font-size: 0.92em; }
        .example { font-size: 1.15em; line-height: 1.7; padding-top: 6px; cursor: pointer; text-decoration: underline dotted ${secondary}88; text-underline-offset: 5px; }
        .example b { color: $accent; }
        .translation { color: $secondary; }
        .got { min-height: 44px; margin: 0 16px 12px; padding: 0 18px; border-radius: 22px; background: var(--level); font-weight: bold; }
        .known .got::before { content: "✓ "; }
        #none, #note { text-align: center; color: $secondary; padding: 24px; }
    """.trimIndent() }

    private companion object {
        private val ASIDE = Regex("（[^（）]*）")
        private val GLOSS = Regex("^[^~()]+ \\(([^()]*~[^()]*)\\)")
        private val WORD = Regex("[\\p{L}\\p{N}']+")
        private val NOT_NAME = Regex("[\\s〜～~+＋…()・、。]")
        private val ACCENTS = Regex("[\\u0300-\\u036f]")

        /** In lower case without accents (kana keep their marks) */
        fun fold(text: String): String = Normalizer.normalize(ACCENTS.replace(Normalizer.normalize(text, Normalizer.Form.NFD), ""), Normalizer.Form.NFC).lowercase()

        /** A name as it's compared: [fold]ed, and without its 〜 and spaces */
        fun plain(text: String): String = NOT_NAME.replace(fold(text), "")

        val SCRIPT = """
            function yomitori(message) { Yomitori.post(JSON.stringify(message)); }
            var cards = Array.from(document.querySelectorAll('details')), level = null, q = document.getElementById('q');
            function progress() {
              var all = cards.filter(function (c) { return c.dataset.in === level; });
              var known = all.filter(function (c) { return c.classList.contains('known'); }).length;
              document.querySelector('#bar i').style.width = 100 * known / all.length + '%';
              document.getElementById('count').textContent = known + ' / ' + all.length;
            }
            function show(found) {
              document.body.classList.toggle('searching', !!found);
              document.getElementById('progress').hidden = !!found;
              document.getElementById('none').hidden = !found || found.length > 0;
              cards.forEach(function (c) {
                var at = found ? found.indexOf(c.dataset.id) : 0;
                c.hidden = found ? at < 0 : c.dataset.in !== level;
                c.style.order = at;
              });
              document.querySelectorAll('nav button').forEach(function (b) { b.classList.toggle('on', !found && b.dataset.level === level); });
              window.scrollTo(0, 0);
            }
            function showLevel(name) { level = name; show(null); progress(); }
            function setFound(found) { show(found); }
            function mark(card, known) {
              card.classList.toggle('known', known);
              card.querySelector('.got').setAttribute('aria-pressed', known);
            }
            // The sheet with a word's results covers the lower half: an example there moves up while it's open
            var moved = null;
            function makeRoom(example) {
              var bottom = example.getBoundingClientRect().bottom, most = innerHeight * 0.4;
              if (bottom <= most) return;
              if (moved === null) moved = scrollY;
              document.body.style.paddingBottom = innerHeight + 'px';
              window.scrollBy(0, bottom - most);
            }
            function sheetClosed() {
              if (moved === null) return;
              document.body.style.paddingBottom = '';
              window.scrollTo(0, moved);
              moved = null;
            }
            /** Where each character of [element] is: left, top, right, bottom */
            function places(element) {
              var all = [], texts = document.createTreeWalker(element, NodeFilter.SHOW_TEXT), range = document.createRange();
              while (texts.nextNode()) for (var i = 0; i < texts.currentNode.length; i++) {
                range.setStart(texts.currentNode, i);
                range.setEnd(texts.currentNode, i + 1);
                var r = range.getBoundingClientRect();
                all.push(r.left, r.top, r.right, r.bottom);
              }
              return all;
            }
            function setKnown(ids) { cards.forEach(function (c) { mark(c, ids.indexOf(c.dataset.id) >= 0); }); progress(); }
            q.addEventListener('input', function () { yomitori({type: 'search', q: q.value}); });
            q.addEventListener('keydown', function (e) { if (e.key === 'Enter') q.blur(); });
            document.addEventListener('click', function (e) {
              var tab = e.target.closest('nav button');
              if (tab) {
                q.value = '';
                q.blur();
                showLevel(tab.dataset.level);
                yomitori({type: 'level', level: level});
                return;
              }
              var got = e.target.closest('.got');
              if (got) {
                var card = got.closest('details'), known = !card.classList.contains('known');
                mark(card, known);
                if (known) card.open = false;
                progress();
                yomitori({type: 'known', id: card.dataset.id, known: known});
                return;
              }
              var example = e.target.closest('.example');
              if (!example) return;
              var at = document.caretRangeFromPoint(e.clientX, e.clientY);
              if (!at || !example.contains(at.startContainer)) return;
              // The caret is after a character tapped on its right half: the character itself is meant
              var before = document.createRange(), box = document.createRange();
              before.setStart(example, 0);
              before.setEnd(at.startContainer, at.startOffset);
              var offset = before.toString().length;
              if (at.startOffset > 0) {
                box.setStart(at.startContainer, at.startOffset - 1);
                box.setEnd(at.startContainer, at.startOffset);
                var r = box.getBoundingClientRect();
                if (e.clientX >= r.left && e.clientX < r.right && e.clientY >= r.top && e.clientY < r.bottom) offset--;
              }
              var text = example.textContent;
              makeRoom(example);
              yomitori({type: 'word', text: text, offset: Math.min(offset, text.length - 1), at: places(example)});
            });
        """.trimIndent()
    }
}
