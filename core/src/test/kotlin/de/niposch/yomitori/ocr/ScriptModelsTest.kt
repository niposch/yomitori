package de.niposch.yomitori.ocr

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import de.niposch.yomitori.OcrBlocks
import de.niposch.yomitori.ScreenBlock
import de.niposch.yomitori.language.ActiveLanguage
import de.niposch.yomitori.language.Language
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import java.nio.FloatBuffer

/**
 * The recognizers for the other scripts ([RecognizerModel]), downloaded into Gradle's cache, on text
 * drawn as an app would: a paragraph of several lines comes out as one block, its words with spaces
 * between them. Without a network or a font for the script, there's nothing to test.
 */
class ScriptModelsTest {
    private val models = System.getProperty("yomitori.ocrModels")?.let(::File)?.takeIf { File(it, "rec.onnx").isFile }
    private val cache = File(System.getProperty("user.home"), ".gradle/caches/hiroi-ocr-scripts")

    @After
    fun back() { ActiveLanguage.provider = { Language.JAPANESE } }

    private fun ocr(language: Language): PaddleOcr {
        val env = OrtEnvironment.getEnvironment()
        fun model(file: File): OcrModel {
            val session = env.createSession(file.path, OrtSession.SessionOptions())
            val input = session.inputNames.first()
            return OcrModel { values, shape ->
                OnnxTensor.createTensor(env, FloatBuffer.wrap(values), shape).use { tensor ->
                    session.run(mapOf(input to tensor)).use { r -> (r[0] as OnnxTensor).let { Tensor(FloatArray(it.floatBuffer.remaining()).also(it.floatBuffer::get), it.info.shape) } }
                }
            }
        }
        val detector = model(File(models, "det.onnx"))
        val own = RecognizerModel.of(language) ?: return PaddleOcr(detector, model(File(models, "rec.onnx")), RecognizerModel.chinese(File(models, "characters.txt").readText()))
        val there = runCatching { own.download(cache) }
        assumeTrue("no network", there.isSuccess)
        return PaddleOcr(detector, model(own.modelFile(cache)), own.characters(cache), columns = false)
    }

    private fun draw(lines: List<String>, size: Int, dark: Boolean): Picture {
        val font = Font("SansSerif", Font.PLAIN, size)
        assumeTrue("no font for ${lines[0]}", font.canDisplayUpTo(lines.joinToString("")) == -1)
        val image = BufferedImage(1080, 200 + lines.size * size * 3 / 2, BufferedImage.TYPE_INT_ARGB)
        val g = image.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.color = if (dark) Color(0x121212) else Color.WHITE
        g.fillRect(0, 0, image.width, image.height)
        g.color = if (dark) Color(0xE0E0E0) else Color(0x202020)
        g.font = font
        lines.forEachIndexed { i, line -> g.drawString(line, 48, 100 + (i + 1) * size * 3 / 2 - size / 2) }
        g.dispose()
        return Picture(image.width, image.height, image.getRGB(0, 0, image.width, image.height, null, 0, image.width))
    }

    private fun mistakes(a: String, b: String): Int {
        var row = IntArray(b.length + 1) { it }
        for (i in a.indices) {
            val next = IntArray(b.length + 1)
            next[0] = i + 1
            for (j in b.indices) next[j + 1] = minOf(row[j] + if (a[i] == b[j]) 0 else 1, row[j + 1] + 1, next[j] + 1)
            row = next
        }
        return row[b.length]
    }

    private fun check(code: String, vararg lines: String, expected: String? = null) {
        assumeTrue("no OCR models (the build's ocrModels task)", models != null)
        val language = Language.of(code)
        ActiveLanguage.provider = { language }
        val ocr = ocr(language)
        val text = expected ?: lines.joinToString(if (language.spaced) " " else "")
        for (size in listOf(30, 44, 64)) for (dark in listOf(false, true)) {
            val shown = if (size == 64) lines.take(1) else lines.toList()
            val read = OcrBlocks.group(ocr.read(draw(shown, if (size == 64) 44 else size, dark)).map { ScreenBlock(it.text, it.bounds, it.characters, ocr = true, look = it.look) })
            println("$code $size: " + read.joinToString(" ‖ ") { it.text })
            assertEquals("$code at $size: ${read.map { it.text }}", 1, read.size)
            val wanted = if (size == 64) shown[0] else text
            val wrong = mistakes(wanted, read[0].text)
            assertTrue("$code at $size, $wrong wrong: ${read[0].text}", wrong <= wanted.length / 25 + 1)
            // Each letter knows where it is
            assertTrue(read[0].text.indices.all { read[0].text[it] == ' ' || read[0].characters!![it] != null })
        }
    }

    @Test fun spanish() = check("es", "¿Cuántos años tiene el niño que", "vive en la montaña con su tío? No lo", "sé, pero mañana se lo preguntaré.")
    @Test fun french() = check("fr", "L'été dernier, nous avons mangé des", "crêpes près de la forêt. C'était très", "agréable, même s'il a plu.")
    @Test fun german() = check("de", "Die Bäckerei in der Hauptstraße öffnet", "früh. Könnten Sie mir bitte zwei süße", "Brötchen geben?")
    @Test fun hyphenated() = check("de", "Bitte bringen Sie Ihre Kranken-", "versicherungskarte mit, wenn Sie", "kommen.", expected = "Bitte bringen Sie Ihre Krankenversicherungskarte mit, wenn Sie kommen.")
    @Test fun english() = check("en", "I've been looking forward to seeing", "you again, but the train was late and", "nobody told us why.")
    @Test fun polish() = check("pl", "Wczoraj wieczorem poszliśmy do kina,", "żeby obejrzeć nowy film. Był świetny,", "choć trochę za długi.")
    @Test fun turkish() = check("tr", "Yarın sabah erken kalkıp İstanbul'a", "gideceğiz. Çünkü büyükannem orada", "yaşıyor ve bizi özlüyor.")
    @Test fun russian() = check("ru", "Вчера вечером мы ходили в театр и", "смотрели очень интересный спектакль.", "Потом пошёл дождь.")
    @Test fun ukrainian() = check("uk", "Сьогодні гарна погода, тому їдемо", "до лісу збирати гриби. Може, знайдемо", "ще й ягоди.")
    @Test fun greek() = check("el", "Χθες το βράδυ πήγαμε στη θάλασσα", "και φάγαμε ψάρι. Ήταν πολύ ωραία,", "αλλά έκανε κρύο.")
    @Test fun korean() = check("ko", "어제 친구하고 같이 영화를 봤어요.", "정말 재미있었지만 조금 길었어요.", "다음에는 연극을 보고 싶어요.")
    @Test fun chinese() = check("zh", "昨天晚上我们去图书馆看书了，后来", "下雨了，所以很晚才回家。你明天有", "时间吗？")
}
