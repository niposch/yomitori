package de.niposch.yomitori

import de.niposch.yomitori.saved.YomitoriWebp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.json.JSONObject
import org.junit.Test
import java.io.File

class OcrCheckTest {
    /** A line OCR read, a character [size] square each from [left], [top] */
    private fun line(text: String, left: Int, top: Int, size: Int = 40) = ScreenBlock(
        text, Box(left, top, left + text.length * size, top + size),
        text.indices.map { i -> BoxF((left + i * size).toFloat(), top.toFloat(), (left + (i + 1) * size).toFloat(), (top + size).toFloat()) },
        ocr = true,
    )

    @Test
    fun keepsWhatOcrReadThereWhereItReadIt() {
        val more = ScreenBlock("表示を増やす", Box(48, 2071, 924, 2142))
        val result = OcrCheck.check(listOf(more), listOf(line("表示を増やす", 48, 2085)))
        val placed = result.boxes.single()!!
        assertEquals(Box(48, 2085, 288, 2125), placed.bounds)
        assertEquals(6, placed.characters!!.size)
        assertEquals(setOf(0), result.used)
    }

    @Test
    fun keepsWhatWasSelectedInTheBoxOcrPlaced() {
        // OCR's text starts where the trimmed box's does: two characters into its source text
        val more = ScreenBlock("表示を増やす", Box(48, 2071, 924, 2142), textOffset = 2, selection = 5..6)
        assertEquals(3..4, OcrCheck.check(listOf(more), listOf(line("表示を増やす", 48, 2085))).boxes.single()!!.selection)
        val song = ScreenBlock("義理に絡めた恤兵真綿", Box(500, 900, 900, 1000), selection = 0..1)
        assertEquals(0..1, OcrCheck.check(listOf(song), listOf(line("義理に紹めた血兵員係", 520, 950, 20))).boxes.single()!!.selection)
    }

    @Test
    fun keepsWhatOcrMostlyReadWithItsCharactersWhereItReadThem() {
        // Misread ones too, so a tap on any of its words finds it
        val song = ScreenBlock("義理に絡めた恤兵真綿", Box(500, 900, 900, 1000))
        val read = line("義理に紹めた血兵員係", 520, 950, 20)
        val result = OcrCheck.check(listOf(song), listOf(read))
        assertEquals(ScreenBlock("義理に絡めた恤兵真綿", Box(520, 950, 720, 970), read.characters), result.boxes.single())
    }

    /** What OCR read as one line: each of [texts] from its left edge, a space where the gap between them is */
    private fun sideBySide(vararg texts: Pair<String, Int>, top: Int = 1458): ScreenBlock {
        val lines = texts.map { (text, left) -> line(text, left, top, 36) }
        return ScreenBlock(
            lines.joinToString(" ") { it.text }, lines.map { it.bounds }.reduce(Box::union),
            lines.flatMapIndexed { i, line -> (if (i > 0) listOf<BoxF?>(null) else emptyList()) + line.characters!! }, ocr = true,
        )
    }

    /** NHK's page: two links in a line, a gap between them, which OCR reads as one line */
    @Test
    fun linksSideBySideEachGetTheirPartOfTheLineOcrRead() {
        val about = ScreenBlock("NHKについて", Box(42, 1452, 300, 1502))
        val contact = ScreenBlock("ご意見・お問い合わせ", Box(360, 1452, 730, 1502))
        val read = sideBySide("NHKについて" to 45, "ご意見・お問い合わせ" to 365)
        val result = OcrCheck.check(listOf(about, contact), listOf(read))
        assertEquals(listOf("NHKについて", "ご意見・お問い合わせ"), result.boxes.map { it!!.text })
        assertEquals(listOf(Box(45, 1458, 297, 1494), Box(365, 1458, 725, 1494)), result.boxes.map { it!!.bounds })
        assertEquals(read.characters!!.take(7), result.boxes[0]!!.characters)
        assertEquals(read.characters.drop(8), result.boxes[1]!!.characters)
        assertEquals(setOf(0), result.used)
        assertEquals(emptyList<ScreenBlock>(), result.rest)
        // A tap on every character of either finds it
        for (box in result.boxes) for ((i, c) in box!!.characters!!.withIndex()) assertEquals(i, CharacterHit.at(box.characters, c!!.centerX, c.centerY))
    }

    @Test
    fun whatIsLeftOfALineBesideALinkStaysOcrs() {
        // The first is in a picture: the app has only the link
        val contact = ScreenBlock("ご意見・お問い合わせ", Box(360, 1452, 730, 1502))
        val result = OcrCheck.check(listOf(contact), listOf(sideBySide("番組表" to 45, "ご意見・お問い合わせ" to 365)))
        assertEquals(Box(365, 1458, 725, 1494), result.boxes.single()!!.bounds)
        assertEquals(listOf("番組表" to Box(45, 1458, 153, 1494)), result.rest.map { it.text to it.bounds })
        // An arrow beside it, read as a letter, is no text of its own
        assertEquals(emptyList<ScreenBlock>(), OcrCheck.check(listOf(contact), listOf(sideBySide("ご意見・お問い合わせ" to 365, "ン" to 760))).rest)
    }

    @Test
    fun aCharacterOcrLeftOutIsBetweenThoseAroundIt() {
        // ・ not read, a gap where it is
        val contact = ScreenBlock("ご意見・お問い合わせ", Box(360, 1452, 730, 1502))
        val box = OcrCheck.check(listOf(contact), listOf(sideBySide("ご意見" to 365, "お問い合わせ" to 509))).boxes.single()!!
        assertEquals("ご意見・お問い合わせ", box.text)
        assertEquals(BoxF(473f, 1458f, 509f, 1494f), box.characters!![3])
        assertEquals(BoxF(509f, 1458f, 545f, 1494f), box.characters[4])
    }

    @Test
    fun aTextOverTwoLinesHasItsCharactersInBoth() {
        val rules = ScreenBlock("インターネットサービス利用規約が適用されます", Box(40, 1940, 500, 2060))
        val lines = listOf(line("インターネットサービス", 44, 1950), line("利用規約が適用されます", 44, 2000))
        val box = OcrCheck.check(listOf(rules), lines).boxes.single()!!
        assertEquals(lines[0].characters!! + lines[1].characters!!, box.characters)
    }

    @Test
    fun dropsWhatOcrDidntReadThere() {
        // Instagram: what its heart and the count under it say, and its whole reel
        val heart = ScreenBlock("いいね！", Box(924, 880, 1056, 1012))
        val likes = ScreenBlock("「いいね！」の数は1621件です。「いいね！」を見る", Box(924, 1012, 1056, 1082))
        val reel = ScreenBlock("shengongfutiのリール動画です。ダブルタップで再生または一時停止します。", Box(0, 639, 1080, 1382))
        val lines = listOf(line("1,621", 950, 1030, 20), line("何處が河やら道さへ知れず", 633, 806, 22), line("そろりそろりと頸締め掛る", 568, 1040, 18))
        val result = OcrCheck.check(listOf(heart, likes, reel), lines)
        assertEquals(listOf(null, null, null), result.boxes)
        assertEquals(emptySet<Int>(), result.used)
    }

    @Test
    fun leavesBoxesThatSayWhereTheirCharactersAre() {
        val follow = line("フォロー", 644, 1974).copy(ocr = false)
        val english = ScreenBlock("Follow", Box(0, 0, 100, 40))
        val result = OcrCheck.check(listOf(follow, english), emptyList())
        assertSame(follow, result.boxes[0])
        assertSame(english, result.boxes[1])
        assertNull(OcrCheck.check(listOf(ScreenBlock("見えない", Box(0, 0, 100, 40))), emptyList()).boxes.single())
    }

    /**
     * GitJournal's note (a Flutter app), saved in test resources' captures/: one field with the
     * whole note as its text, hundreds of lines, scrolled to its top, which doesn't say where its
     * characters are. OCR reads the dozen lines on screen, 轟く as 購く.
     */
    @Test
    fun keepsThePartOfAScrolledFieldOcrRead() {
        val file = File(javaClass.getResource("/captures/2026-12-05_12-08-01_dev-GitJournal.hiroi.webp")!!.toURI())
        val tree = JSONObject(String(YomitoriWebp.entries(file)!!.getValue("tree.json")))
        val note = ScreenTextReader.boxes(ScreenTextReader.read(ScreenJson.tree(tree)).blocks).single { it.text.startsWith("software developer kanji") }
        val lines = listOf(
            line("software developer kanji", 48, 490, 22), line("扶養料", 21, 774, 62), line("無かろう", 51, 965, 47), line("ずに", 48, 1140, 51),
            line("ひじき", 53, 1325, 45), line("甚く", 49, 1505, 47), line("一体どの", 50, 1685, 47), line("See also構わない", 50, 1865, 47),
            line("no problem; it doesn't matter", 48, 1925, 24), line("購く", 48, 2047, 47),
        )
        val result = OcrCheck.check(listOf(note), lines)
        val shown = result.boxes.single()!!
        assertEquals(note.text.substring(0, note.text.indexOf("轟く") + 2), shown.text)
        assertEquals(note.textOffset, shown.textOffset)
        assertEquals(lines.map { it.bounds }.reduce(Box::union), shown.bounds)
        // The note's characters where OCR read them, the one it misread too
        assertEquals(lines.last().characters!![0], shown.characters!![shown.textOffset + shown.text.indexOf('轟')])
        assertEquals(lines[1].characters!![2], shown.characters!![shown.textOffset + shown.text.indexOf('料')])
        assertEquals(lines.indices.toSet(), result.used)
    }

    /** The note's part OCR read, which knows where its characters are now, as ScreenOcr splits it: a box per paragraph */
    @Test
    fun thePartOfAScrolledFieldOcrReadIsABoxPerParagraph() {
        val file = File(javaClass.getResource("/captures/2026-12-05_12-08-01_dev-GitJournal.hiroi.webp")!!.toURI())
        val tree = JSONObject(String(YomitoriWebp.entries(file)!!.getValue("tree.json")))
        // Saved when a field kept focused had its cursor, which one not typed in no longer has
        val note = ScreenTextReader.boxes(ScreenTextReader.read(ScreenJson.tree(tree)).blocks).single { it.text.startsWith("software developer kanji") }
            .copy(cursor = null)
        // Not split before OCR: the app doesn't say where its characters are
        assertSame(note, Paragraphs.split(note).single())
        val lines = listOf(
            line("software developer kanji", 48, 490, 22), line("扶養料", 21, 774, 62), line("無かろう", 51, 965, 47), line("ずに", 48, 1140, 51),
            line("ひじき", 53, 1325, 45), line("甚く", 49, 1505, 47), line("一体どの", 50, 1685, 47), line("See also構わない", 50, 1865, 47),
            line("no problem; it doesn't matter", 48, 1925, 24), line("購く", 48, 2047, 47),
        )
        val paragraphs = Paragraphs.split(OcrCheck.check(listOf(note), lines).boxes.single()!!)
        // The heading without Japanese left out
        assertEquals(
            listOf("扶養料", "無かろう", "ずに", "ひじき", "甚く", "一体どの", "See also構わない\nno problem; it doesn't matter", "轟く"),
            paragraphs.map { it.text },
        )
        assertEquals(lines[1].bounds, paragraphs[0].bounds)
        assertEquals(lines.last().bounds, paragraphs.last().bounds)
        assertEquals(lines[7].bounds.union(lines[8].bounds), paragraphs[6].bounds)
    }

    @Test
    fun aShortLineFoundInALongTextIsntItsPart() {
        val reel = ScreenBlock("shengongfutiのリール動画です。ダブルタップで再生または一時停止します。", Box(0, 639, 1080, 1382))
        val result = OcrCheck.check(listOf(reel), listOf(line("リール動画", 300, 900)))
        assertNull(result.boxes.single())
        assertEquals(emptySet<Int>(), result.used)
    }

    /**
     * AnkiDroid's card with Jitendex's "See also 穴が開く" (a link with <ruby>), as the emulator
     * saved it: the app's line, the kanji's boxes with their furigana in them, none for "See also",
     * and the furigana the page gives; OCR's lines of the furigana over 穴 and 開.
     */
    private val seeAlso = ScreenBlock(
        "See also穴が開く", Box(162, 1563, 493, 1642),
        List<BoxF?>(8) { null } +
            listOf(BoxF(320f, 1563f, 367f, 1642f), BoxF(362f, 1577f, 409f, 1642f), BoxF(404f, 1563f, 451f, 1642f), BoxF(446f, 1577f, 493f, 1642f)),
        rubies = listOf(Ruby(8, 9, "あな"), Ruby(10, 11, "あ")),
    )

    @Test
    fun furiganaOverTheAppsTextIsntALineOfItsOwn() {
        val ana = ScreenBlock("あな", Box(325, 1570, 360, 1588), ocr = true)
        val a = ScreenBlock("ア", Box(420, 1571, 433, 1587), ocr = true)
        assertTrue(OcrCheck.isFurigana(ana, listOf(seeAlso)))
        // Read as katakana: the same kana
        assertTrue(OcrCheck.isFurigana(a, listOf(seeAlso)))
        // As tall as the line under it, a reading the app doesn't give: text of its own
        val other = ScreenBlock("あなた", Box(320, 1520, 470, 1580), ocr = true)
        assertFalse(OcrCheck.isFurigana(other, listOf(seeAlso)))
        // Not over kanji (over "See also"), or not kana: not furigana
        assertFalse(OcrCheck.isFurigana(ScreenBlock("あな", Box(170, 1570, 210, 1588), ocr = true), listOf(seeAlso)))
        assertFalse(OcrCheck.isFurigana(ScreenBlock("穴", Box(325, 1570, 360, 1588), ocr = true), listOf(seeAlso)))
        // Far above it
        assertFalse(OcrCheck.isFurigana(ScreenBlock("あな", Box(326, 1400, 362, 1422), ocr = true), listOf(seeAlso)))
    }

    @Test
    fun smallKanaOverKanjiAreFuriganaWithoutReadingsToo() {
        // A picture's furigana over a line OCR read: half as tall as the kanji under it
        val text = line("漢字を読む", 100, 500, size = 40)
        assertTrue(OcrCheck.isFurigana(ScreenBlock("かんじ", Box(105, 478, 175, 498), ocr = true), listOf(text)))
        assertFalse(OcrCheck.isFurigana(ScreenBlock("かんじ", Box(105, 462, 175, 498), ocr = true), listOf(text)))
    }

    @Test
    fun furiganaBesideAColumnAreFuriganaToo() {
        // A column of vertical text OCR read, 40 wide, 轟 its seventh character; とどろ on its right, half as wide
        val text = "夜更けに雷が轟き"
        val column = ScreenBlock(text, Box(500, 100, 540, 420), text.indices.map { BoxF(500f, 100f + 40 * it, 540f, 140f + 40 * it) }, ocr = true)
        assertTrue(OcrCheck.isFurigana(ScreenBlock("とどろ", Box(542, 335, 562, 385), ocr = true), listOf(column)))
        // The next column of text, as wide as it; or kana well away from it: not furigana
        assertFalse(OcrCheck.isFurigana(ScreenBlock("ひらがな", Box(440, 100, 480, 260), ocr = true), listOf(column)))
        assertFalse(OcrCheck.isFurigana(ScreenBlock("とどろ", Box(600, 335, 620, 385), ocr = true), listOf(column)))
    }

    @Test
    fun theAppsPiecesOfALineSayItsText() {
        // The assistant's: "See also" and the link, without where their characters are
        val app = listOf(ScreenBlock("See also", Box(162, 1587, 325, 1640)), ScreenBlock("穴が開く", Box(320, 1563, 493, 1642)))
        val read = ScreenBlock("See also穴が開く", Box(165, 1588, 490, 1640), ocr = true)
        assertTrue(OcrCheck.spelledOut(read, app))
        // OCR misreads a character or two
        assertTrue(OcrCheck.spelledOut(read.copy(text = "Seealso穴が閉く"), app))
        // Text the app doesn't have there
        assertFalse(OcrCheck.spelledOut(read.copy(text = "全然違う文章です"), app))
        // A picture's description, however much it says, doesn't hide the text in the picture
        val reel = ScreenBlock("shengongfutiのリール動画です。いいね！ダブルタップで再生または一時停止します。", Box(0, 639, 1080, 1382))
        assertFalse(OcrCheck.spelledOut(ScreenBlock("いいね！", Box(400, 900, 560, 940), ocr = true), listOf(reel)))
    }

    @Test
    fun aLatinLineWithOneKanaIsASymbolMisread() {
        // A list's ○ read as る
        assertTrue(OcrCheck.isMisreadSymbol(ScreenBlock("る 5-danintransitive", Box(0, 0, 400, 30), ocr = true)))
        // Japanese words in it, or only a few letters: Japanese
        assertFalse(OcrCheck.isMisreadSymbol(ScreenBlock("Tokyo 東京", Box(0, 0, 400, 30), ocr = true)))
        assertFalse(OcrCheck.isMisreadSymbol(ScreenBlock("CDを買う", Box(0, 0, 400, 30), ocr = true)))
        assertFalse(OcrCheck.isMisreadSymbol(ScreenBlock("の", Box(0, 0, 40, 30), ocr = true)))
    }
}
