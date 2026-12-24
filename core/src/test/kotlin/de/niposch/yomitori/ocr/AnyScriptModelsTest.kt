package de.niposch.yomitori.ocr

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import de.niposch.yomitori.language.Language
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import java.nio.FloatBuffer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/** Pictures of text in every language, whichever of those learned is the usual one ([AnyScript]): with the real models, as [ScriptModelsTest] */
class AnyScriptModelsTest {
    private val models = System.getProperty("yomitori.ocrModels")?.let(::File)?.takeIf { File(it, "rec.onnx").isFile }
    private val cache = File(System.getProperty("user.home"), ".gradle/caches/hiroi-ocr-scripts")

    private val sessions = HashMap<String, OcrModel>()
    /** What each recognizer made of a line of the picture at hand, which it reads once for all the languages learned */
    private val read = ConcurrentHashMap<Pair<String, Int>, Tensor>()
    private val pool = Executors.newFixedThreadPool(4) { Thread(it).apply { isDaemon = true } }

    /** A question on a sign, and a text of six lines */
    private val texts = mapOf(
        "ja" to Pair("出口はこちら", "昨日の夜、友達と一緒に図書館へ行き|ました。そのあと雨が降ってきたので、|遅くなってから家に帰りました。明日は|時間がありますか。一緒にご飯を食べて|公園を散歩しませんか。春になると花が|たくさん咲いて、とてもきれいです。".split('|')),
        "en" to Pair("Where is the exit?", "I've been looking forward to seeing|you again, but the train was late and|nobody told us why. My sister lives in|a small house near the river, and we|often walk there when it is not too|cold. Have you ever been to the sea?".split('|')),
        "es" to Pair("¿Dónde está la salida?", "¿Cuántos años tiene el niño que vive|en la montaña con su tío? No lo sé,|pero mañana se lo preguntaré a ella.|La casa de mis padres está cerca del|mar y los domingos comemos juntos en|el jardín si hace buen tiempo.".split('|')),
        "fr" to Pair("Où est la sortie ?", "L'été dernier, nous avons mangé des|crêpes près de la forêt. C'était très|agréable, même s'il a plu un peu.|Je ne sais pas si elle viendra avec|nous dans les montagnes, mais il y a|de la place pour tout le monde.".split('|')),
        "de" to Pair("Wo ist der Ausgang?", "Die Bäckerei in der Hauptstraße ist|früh offen. Könnten Sie mir bitte zwei|Brötchen geben? Ich habe das Geld auf|dem Tisch liegen lassen und muss noch|einmal nach Hause, aber es ist nicht|weit und die Sonne scheint.".split('|')),
        "it" to Pair("Dov'è l'uscita?", "Ieri sera siamo andati a mangiare una|pizza con gli amici. Il ristorante non|era lontano, però c'era molta gente e|abbiamo aspettato più di un'ora. Mia|sorella dice che la prossima volta si|deve prenotare. È stata una bella sera.".split('|')),
        "ko" to Pair("출구가 어디예요?", "어제 친구하고 같이 영화를 봤어요.|정말 재미있었지만 조금 길었어요.|다음에는 연극을 보고 싶어요.|주말에는 가족과 함께 산에 갔어요.|날씨가 좋아서 사진을 많이 찍었어요.|내일은 도서관에서 공부할 거예요.".split('|')),
        "zh" to Pair("出口在哪里？", "昨天晚上我们去图书馆看书了，后来|下雨了，所以很晚才回家。你明天有|时间吗？我想和你一起去吃饭，然后|我们可以去公园散步。这个地方非常|漂亮，春天的时候有很多花。我妈妈|说她也想来看看。".split('|')),
        "pt" to Pair("Onde fica a saída?", "Ontem à noite fomos ao cinema com os|nossos amigos. O filme não era muito|longo, mas a história foi bonita. Você|já viu? A minha irmã mora perto da|praia e nós vamos lá no verão, quando|as crianças estão de férias.".split('|')),
        "ru" to Pair("Где находится выход?", "Вчера вечером мы ходили в театр и|смотрели очень интересный спектакль.|Потом пошёл дождь, и мы долго ждали|автобус на остановке у вокзала.|Сегодня я остался дома и читаю книгу|о том, как люди жили раньше.".split('|')),
        "nl" to Pair("Waar is de uitgang?", "Gisteren zijn we met de trein naar het|strand gegaan. Het was niet zo warm,|maar we hebben een mooie wandeling|gemaakt. Mijn broer wilde ook zwemmen,|al was het water nog erg koud. Morgen|blijven wij thuis en lees ik een boek.".split('|')),
        "sv" to Pair("Var är utgången?", "I går åkte vi till stranden med våra|vänner. Det var inte så varmt, men vi|hade en trevlig dag och åt glass. Min|bror ville också bada, fast vattnet är|kallt på våren. I morgon ska jag vara|hemma och läsa en bok för barnen.".split('|')),
        "tr" to Pair("Çıkış nerede?", "Yarın sabah erken kalkıp İstanbul'a|gideceğiz. Çünkü büyükannem orada|yaşıyor ve bizi özlüyor. Hava güzel|olursa deniz kenarında yürümek için|çok zamanımız var. Kardeşim de bir|arkadaşı ile gelmek istiyor.".split('|')),
        "pl" to Pair("Gdzie jest wyjście?", "Wczoraj wieczorem poszliśmy do kina,|żeby obejrzeć nowy film. Był świetny,|choć trochę za długi. Moja siostra nie|mogła przyjść, bo musiała się uczyć.|Jutro będzie ładna pogoda, więc może|pójdziemy na spacer do lasu.".split('|')),
        "el" to Pair("Πού είναι η έξοδος;", "Χθες το βράδυ πήγαμε στη θάλασσα|και φάγαμε ψάρι. Ήταν πολύ ωραία,|αλλά έκανε κρύο. Η αδελφή μου δεν|μπορούσε να έρθει, γιατί είχε πολλή|δουλειά. Αύριο θα μείνουμε στο σπίτι|και θα διαβάσουμε ένα βιβλίο.".split('|')),
        "uk" to Pair("Де знаходиться вихід?", "Сьогодні гарна погода, тому їдемо|до лісу збирати гриби. Може, знайдемо|ще й ягоди. Моя сестра не може піти з|нами, бо вона працює. Увечері ми|будемо пити чай і розповідати дітям|історії про наше село.".split('|')),
        "cs" to Pair("Kde je východ?", "Včera večer jsme šli do kina a viděli|jsme nový film. Byl skvělý, ale trochu|dlouhý. Moje sestra nemohla přijít,|protože se musela učit. Zítra bude|hezky, takže možná půjdeme na výlet|do lesa a budeme sbírat houby.".split('|')),
        "id" to Pair("Di mana pintu keluar?", "Kemarin kami pergi ke pantai dengan|teman-teman. Cuacanya tidak terlalu|panas, jadi kami bisa berjalan jauh.|Adik saya juga ingin berenang, tetapi|airnya masih dingin. Besok saya akan|di rumah saja dan membaca buku.".split('|')),
    )

    private fun ocr(language: Language): PaddleOcr {
        val env = OrtEnvironment.getEnvironment()
        fun model(file: File): OcrModel = sessions.getOrPut(file.path) {
            val session = env.createSession(file.path, OrtSession.SessionOptions())
            val input = session.inputNames.first()
            OcrModel { values, shape -> read.computeIfAbsent(file.name to values.contentHashCode()) {
                OnnxTensor.createTensor(env, FloatBuffer.wrap(values), shape).use { tensor ->
                    session.run(mapOf(input to tensor)).use { r -> (r[0] as OnnxTensor).let { Tensor(FloatArray(it.floatBuffer.remaining()).also(it.floatBuffer::get), it.info.shape) } }
                } }
            }
        }
        val detector = model(File(models, "det.onnx"))
        val own = RecognizerModel.of(language) ?: return PaddleOcr(detector, model(File(models, "rec.onnx")), File(models, "characters.txt").readText().let { if (language.isJapanese) it else RecognizerModel.chinese(it) })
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

    @Test
    fun aPictureIsReadInItsLanguage() {
        assumeTrue("no OCR models (the build's ocrModels task)", models != null)
        val byName = HashMap<String, PaddleOcr>()
        val readers = Language.ALL.associateWith { byName.getOrPut(RecognizerModel.of(it)?.name ?: it.code) { ocr(it) } }
        val wrong = mutableListOf<String>()
        for ((code, text) in texts) {
            val language = Language.of(code)
            val pictures = listOf("sign" to listOf(text.first), "line" to text.second.take(1), "three lines" to text.second.take(3), "page" to List(18) { text.second[it % 6] })
            for ((name, lines) in pictures) {
                val picture = draw(lines, 40, name == "line")
                read.clear()
                val found = readers.getValue(language).find(picture)
                // Beside each other language alone, and among several, each the usual one
                val sets = Language.ALL.filter { it != language }.map { listOf(it, language) } +
                    listOf("ko fr ja", "ja ko zh es ru", "de fr es it en").map { set -> (set.split(' ').map(Language::of) + language).distinct() }
                for (learned in sets) for (usual in if (learned.size == 2) listOf(learned[0]) else learned) {
                    val result = AnyScript(readers.filterKeys { it in learned }, pool).read(picture, found, usual)
                    if (result.language != language) wrong += "$code $name, learned ${learned.joinToString(" ") { it.code }}, usually ${usual.code}: ${result.language.code} (${result.read.code}) ${result.lines.take(1).map { it.text }}"
                }
            }
        }
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }
}
