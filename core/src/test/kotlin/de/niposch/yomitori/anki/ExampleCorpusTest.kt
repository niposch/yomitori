package de.niposch.yomitori.anki

import de.niposch.yomitori.language.Language
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ExampleCorpusTest {
    /** Pairs from examples.utf, as the EDRDG writes it: the sentence, its translation and Tatoeba's numbers (English_Japanese), then its index line */
    private val examples = """
        A: 彼は風呂敷を十分に活用した。	He took full advantage of the wrapper.#ID=303443_100254
        B: 彼(かれ)[01] は 風呂敷~ を 十分(じゅうぶん)[01] に 活用[01] 為る(する){した}
        A: 彼は年こそ若いが十分その仕事をやっていける。	Young as he is, he is equal to the task.#ID=299094_101380
        B: 彼(かれ)[01] は 年(とし)[02] こそ[02]~ 若い が(#2028930) 十分(じゅうぶん)[03] 其の[01]{その} 仕事[01] を 遣って行く{やっていける}
        A: 彼は当選の見込みが十分ある。	He is in a fair way to being elected.#ID=301956_101737
        B: 彼(かれ)[01] は 当選[01] の 見込み が(#2028930) 十分(じゅうぶん)[01] 有る{ある}
        A: 時間は十分だ。	There's plenty of time.#ID=1_2
        B: 時間[01] は 十分(じゅうぶん)~ だ
        A: 彼は帽子を取って、丁寧にお辞儀した。	He took off his hat and made a polite bow.#ID=303681_100016
        B: 彼(かれ)[01] は 帽子を取る{帽子を取っ} て(#2654270)[02]~ 丁寧 に お辞儀 為る(する){した}
        A: 彼は生の魚を食べない。	He doesn't eat raw fish.#ID=295273_103257
        B: 彼(かれ)[01] は 生(なま)[01]{生の} 魚 を 食べる{食べない}
        A: 生を感じる。	I feel alive.#ID=271755_142814
        B: 生(せい) を 感じる
    """.trimIndent().replace("        ", "")

    /** Tatoeba's furigana (jpn_transcriptions.tsv): the last one's isn't of its sentence, so it's left out */
    private val furigana = """
        100254	jpn	Hrkt	gillux	[彼|かれ]は[風呂敷|ふ|ろ|しき]を[十分|じゅう|ぶん]に[活用|かつ|よう]した。
        2	jpn	Hrkt	gillux	[時間|じ|かん]は[十分|じゅう|ぶん]だ。
        142814	jpn	Hrkt	gillux	[生|せい]をかんじる。
    """.trimIndent()

    /** Tatoeba's recordings (jpn_sentences_with_audio.tsv): only those with a license may be used outside Tatoeba */
    private val audio = "2\t5001\tyomi\tCC BY-NC 4.0\t\n101737\t5002\tsomeone\t\\N\t\n"

    private lateinit var dir: File
    private lateinit var corpus: ExampleCorpus

    @Before
    fun build() {
        dir = Files.createTempDirectory("corpus").toFile()
        val file = File(dir, "examples.bin")
        val count = ExampleCorpus.build({ examples.byteInputStream() }, furigana.byteInputStream(), audio.byteInputStream(), file)
        assertEquals(7, count)
        corpus = ExampleCorpus.open(file)
    }

    @After
    fun clean() {
        corpus.close()
        dir.deleteRecursively()
    }

    @Test
    fun groupsAWordsExamplesByTheParticleAfterIt() {
        assertEquals(
            listOf(ExampleCorpus.Group("に", 1), ExampleCorpus.Group("だ", 1), ExampleCorpus.Group(null, 2)),
            corpus.groups("十分", "じゅうぶん").sortedBy { it.particle == null },
        )
        assertEquals(4, corpus.count("十分", "じゅうぶん"))
        // Without a reading, any reading
        assertEquals(4, corpus.count("十分", null))
    }

    @Test
    fun groupsThemByTheParticleBeforeItToo() {
        // As Akebi groups them: 十分 after が, を, は
        assertEquals(
            listOf(ExampleCorpus.Group("が", 2), ExampleCorpus.Group("は", 1), ExampleCorpus.Group("を", 1)),
            corpus.groups("十分", "じゅうぶん", before = true),
        )
        assertEquals(
            listOf("彼は当選の見込みが十分ある。", "彼は年こそ若いが十分その仕事をやっていける。"),
            corpus.page("十分", "じゅうぶん", "が", 0, 10, before = true).map { it.sentence },
        )
        // A particle in the form before (生の) counts too
        assertEquals(listOf(ExampleCorpus.Group("の", 1)), corpus.groups("魚", null, before = true))
    }

    @Test
    fun aParticleInTheWordsFormIsTheOneAfterIt() {
        // 生(なま){生の}: the word is 生, followed by の
        assertEquals(listOf(ExampleCorpus.Group("の", 1)), corpus.groups("生", "なま"))
        val example = corpus.best("生", "なま", 1).single()
        assertEquals("生", example.sentence.substring(example.word!!))
        assertEquals("の", ExampleCorpus.Token("生", "なま", "生の", false).particle)
        assertNull(ExampleCorpus.Token("食べる", null, "食べない", false).particle)
        assertEquals("の", ExampleCorpus.Token("事", "こと", "ことの", false).particle)
    }

    @Test
    fun aPageHasTheCheckedExamplesFirstThenTheShortest() {
        val others = corpus.page("十分", "じゅうぶん", null, 0, 10)
        assertEquals(listOf("彼は当選の見込みが十分ある。", "彼は年こそ若いが十分その仕事をやっていける。"), others.map { it.sentence })
        assertEquals(listOf("彼は年こそ若いが十分その仕事をやっていける。"), corpus.page("十分", "じゅうぶん", null, 1, 10).map { it.sentence })
        assertEquals(listOf("時間は十分だ。"), corpus.page("十分", "じゅうぶん", "だ", 0, 10).map { it.sentence })
    }

    @Test
    fun anExampleHasTheSentenceWithTheWordItsFuriganaTranslationRecordingAndSource() {
        val example = corpus.page("十分", "じゅうぶん", "だ", 0, 1).single()
        assertEquals(ExampleSentences.TATOEBA, example.source)
        assertEquals("十分", example.sentence.substring(example.word!!))
        assertEquals("時間[じかん]は 十分[じゅうぶん]だ。", example.furigana)
        assertEquals("There's plenty of time.", example.translation)
        assertEquals("https://api.tatoeba.org/v1/audios/5001/file", example.audio)
        assertEquals(
            "<a href=\"https://tatoeba.org/sentences/show/2\">Tatoeba #2</a> (CC BY 2.0 FR) · audio: yomi, CC BY-NC 4.0",
            example.credit,
        )
        assertEquals("yomitori_tatoeba_2", example.media)
        // A recording without a license can't be downloaded
        assertNull(corpus.page("十分", "じゅうぶん", null, 0, 1).single().audio)
    }

    @Test
    fun theBestForACardHasARecordingThenWasChecked() {
        assertEquals(listOf("時間は十分だ。"), corpus.best("十分", "じゅうぶん", 1).map { it.sentence })
        assertEquals(4, corpus.best("十分", "じゅうぶん", 10).size)
    }

    @Test
    fun aReadingTellsWordsWrittenTheSameApart() {
        assertEquals(listOf("彼は生の魚を食べない。"), corpus.best("生", "なま", 5).map { it.sentence })
        assertEquals(listOf("生を感じる。"), corpus.best("生", "せい", 5).map { it.sentence })
        assertEquals(2, corpus.count("生", null))
    }

    @Test
    fun aWordInKanaFindsItWrittenInKanaUnderItsKanji() {
        // する: 為る, written した in both sentences
        val examples = corpus.best("する", "する", 5)
        assertEquals(2, examples.size)
        assertTrue(examples.all { it.sentence.substring(it.word!!) == "した" })
        assertEquals(2, corpus.count("為る", "する"))
    }

    @Test
    fun noExamplesForAWordItHasnt() {
        assertEquals(emptyList<ExampleCorpus.Group>(), corpus.groups("猫", "ねこ"))
        assertEquals(0, corpus.count("", null))
    }

    @Test
    fun readsIndexLines() {
        val tokens = ExampleCorpus.tokens("彼(かれ)[01] は 其の[01]{その} が(#2028930) 十分(じゅうぶん)~ 有る{ある}")
        assertEquals(
            listOf(
                ExampleCorpus.Token("彼", "かれ", "彼", false),
                ExampleCorpus.Token("は", null, "は", false),
                ExampleCorpus.Token("其の", null, "その", false),
                ExampleCorpus.Token("が", null, "が", false),
                ExampleCorpus.Token("十分", "じゅうぶん", "十分", true),
                ExampleCorpus.Token("有る", null, "ある", false),
            ),
            tokens,
        )
        assertEquals(listOf(0, 1, 2, 5, 6, -1), ExampleCorpus.positions("彼はその!が十分", tokens).toList())
    }

    @Test
    fun sentenceHtmlPutsTheWordInBoldInItsFurigana() {
        val example = corpus.page("十分", "じゅうぶん", "だ", 0, 1).single()
        assertEquals(
            "<ruby><rb>時間</rb><rt>じかん</rt></ruby>は<b><ruby><rb>十分</rb><rt>じゅうぶん</rt></ruby></b>だ。",
            ExampleSentences.sentenceHtml(example),
        )
        val withoutFurigana = corpus.page("十分", "じゅうぶん", null, 0, 1).single()
        assertEquals("彼は当選の見込みが<b>十分</b>ある。", ExampleSentences.sentenceHtml(withoutFurigana))
    }

    private fun pairs(code: String, sentences: String, links: String, translations: String, most: Int = 100, audio: String = ""): ExampleCorpus {
        val file = File(dir, "$code.bin")
        ExampleCorpus.buildPairs(Language.of(code), sentences.byteInputStream(), links.byteInputStream(), translations.byteInputStream(), audio.byteInputStream(), file, most)
        return ExampleCorpus.open(file, Language.of(code))
    }

    @Test
    fun findsOtherLanguagesSentencesByAWordsForms() {
        val corpus = pairs(
            "es", "1\tspa\tElla habló conmigo.\n2\tspa\tYo hablo español muy bien.\n3\tspa\tNadie lo tradujo nunca.\n4\tspa\tHablamos y hablamos.\n",
            "1\t10\n2\t11\n2\t12\n4\t13\n", "10\teng\tShe talked to me.\n11\teng\tI speak Spanish very well.\n13\teng\tWe talk and talk.\n", audio = "2\t77\tana\tCC BY 4.0\t\n",
        )
        corpus.use {
            it.forms = { word -> if (word == "hablar") listOf("hablo", "habló", "hablamos") else emptyList() }
            // Each sentence once, the one nobody translated not at all
            assertEquals(3, it.count("hablar", null))
            assertEquals(1, it.groups("hablar", null).size)
            val best = it.best("hablar", null, 1).single()
            assertEquals("Yo hablo español muy bien.", best.sentence)
            assertEquals("I speak Spanish very well.", best.translation)
            assertEquals("hablo", best.sentence.substring(best.word!!))
            assertTrue(best.audio!!.contains("/77/"))
            assertEquals(0, it.count("tradujo", null))
        }
    }

    @Test
    fun findsChineseWordsOfAnyLength() = pairs("zh", "1\tcmn\t我对图书馆很感兴趣。\n2\tcmn\t这是图书。\n", "1\t10\n2\t11\n", "10\teng\tI like the library.\n11\teng\tThese are books.\n").use {
        assertEquals(2, it.count("图书", null))
        assertEquals(2, it.count("书", null))
        val example = it.best("图书馆", null, 5).single()
        assertEquals("图书馆", example.sentence.substring(example.word!!))
    }

    @Test
    fun findsKoreanWordsWithTheirParticles() = pairs("ko", "1\tkor\t학교에서 만나요.\n", "1\t10\n", "10\teng\tSee you at school.\n").use { assertEquals(1, it.count("학교", null)) }

    @Test
    fun keepsAShareOfVeryMany() {
        val ids = 1..5000
        pairs("fr", ids.joinToString("\n") { "$it\tfra\tLa phrase numéro $it." }, ids.joinToString("\n") { "$it\t${it + 10000}" }, ids.joinToString("\n") { "${it + 10000}\teng\tSentence $it." }, most = 500).use {
            assertTrue(it.sentences.toString(), it.sentences in 400..600)
        }
    }
}
