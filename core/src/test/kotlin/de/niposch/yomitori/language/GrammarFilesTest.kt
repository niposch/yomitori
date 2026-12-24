package de.niposch.yomitori.language

import com.sun.net.httpserver.HttpServer
import de.niposch.yomitori.japanese.Grammar
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress

class GrammarFilesTest {
    @get:Rule
    val temporary = TemporaryFolder()

    /** What the server has for sv.md, and what it was asked */
    private var served: String? = null
    private var asked = 0
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { exchange ->
            asked++
            val text = served?.takeIf { exchange.requestURI.path == "/sv.md" }
            val tag = "\"${text.hashCode()}\""
            when {
                text == null -> exchange.sendResponseHeaders(404, -1)
                exchange.requestHeaders.getFirst("If-None-Match") == tag -> exchange.sendResponseHeaders(304, -1)
                else -> {
                    exchange.responseHeaders.add("ETag", tag)
                    exchange.sendResponseHeaders(200, text.toByteArray().size.toLong())
                    exchange.responseBody.use { it.write(text.toByteArray()) }
                }
            }
            exchange.close()
        }
        start()
    }
    private val from = "http://127.0.0.1:${server.address.port}"
    private val own by lazy { File("../grammar/sv.md").readText().replace("\r\n", "\n") }
    private val swedish = Language.of("sv")
    private fun past() = Grammar.pointsOf(swedish).single { it.id == "sv_past" }.short

    @Before
    fun setUp() {
        GrammarFiles.useFolder(temporary.newFolder())
    }

    @After
    fun tearDown() {
        server.stop(0)
        GrammarFiles.useFolder(null)
    }

    @Test
    fun readsAnEntry() {
        val entries = GrammarFiles.parse(
            """
            Format: 1

            About it, with - Dashes: and a [link](x).

            # N5

            ## 〜たい
            <!-- Why it's so,
            in two lines -->
            wants to do it
            (want to ~)

            - Form: Verb + たい
            - Example: 日本へ**行きたい**。 = I want to go to Japan. [Tatoeba](https://tatoeba.org/sentences/show/1)
            - Example: 食べたい。
            - Check: 飲みたい。
            - Find: `たい:助動詞`
            - Find: `た * い`
            - Later: something a newer app shows
            - Id: `tai`

            # N4
            ## 〜そう
            looks like it
            - Id: `sou`
            """.trimIndent().replace("\n", "\r\n"),
        )
        assertEquals(listOf("tai" to "N5", "sou" to "N4"), entries.map { it.id to it.tab })
        val tai = entries[0]
        assertEquals("〜たい", tai.name)
        assertEquals("wants to do it (want to ~)", tai.text)
        assertEquals("Verb + たい", tai.form)
        assertEquals(listOf("日本へ行きたい。" to "I want to go to Japan.", "食べたい。" to ""), tai.examples.map { it.sentence to it.translation })
        assertEquals("行きたい", tai.examples[0].sentence.substring(tai.examples[0].marked.single()))
        assertEquals(listOf("飲みたい。"), tai.checks)
        assertEquals(listOf("たい:助動詞", "た * い"), tai.find)
        assertEquals("", entries[1].form)
    }

    @Test
    fun refusesWhatIsNoSuchFile() {
        fun fails(text: String) = assertThrows(IOException::class.java) { GrammarFiles.parse(text) }
        fails("<html>Not found</html>")
        fails("Format: 1\n")
        fails("Format: 1\n# A\n## Without an id\ntext\n")
        fails("Format: 1\n# A\n## a\ntext\n- Id: `a`\n## b\ntext\n- Id: `a`\n")
        assertTrue(fails("Format: 2\n# A\n## a\ntext\n- Id: `a`\n") is GrammarFiles.TooNew)
    }

    /** Whoever changes the files learns here what's wrong with them */
    @Test
    fun theFilesAreWritten() {
        val files = File("../grammar").listFiles { f -> f.extension == "md" && f.name != "README.md" }!!
        assertEquals((Language.ALL.map { it.code } + GrammarFiles.FORMS).toSet(), files.map { it.nameWithoutExtension }.toSet())
        val known = setOf("Form", "Example", "Check", "Find", "Source", "Id")
        for (file in files) {
            val code = file.nameWithoutExtension
            for (entry in GrammarFiles.parse(file.readText())) {
                val at = "$code: ${entry.name}"
                assertEquals(at, emptySet<String>(), entry.names - known)
                assertTrue(at, entry.tab.isNotEmpty())
                assertFalse(at, entry.id.isBlank() || "`" in entry.id)
                assertFalse(at, listOf(entry.text, entry.form).any { "**" in it || "`" in it })
                if (code in setOf("ja", "zh")) assertTrue(at, entry.find.isNotEmpty() && entry.examples.isNotEmpty()) else assertTrue(at, entry.find.isEmpty())
                // The forms' names are English, so where they are has to be said
                if (code !in setOf("ja", "zh", "ko", GrammarFiles.FORMS)) assertTrue(at, entry.examples.isNotEmpty() && entry.examples.all { it.marked.size == 1 })
                if (code != "en") assertTrue(at, entry.examples.all { it.translation.isNotEmpty() })
            }
        }
    }

    /** Every tense, case and other form of the tables has its text in the files */
    @Test
    fun everyFormHasItsText() {
        assertEquals(emptyList<String>(), WordForms.withoutText())
    }

    @Test
    fun takesANewerFileOnceADay() {
        served = own.replace("What happened: “I spoke”.", "It’s over.")
        assertTrue(GrammarFiles.update("sv", from, 0))
        assertEquals("It’s over.", past())
        assertEquals("It’s over.", WordForms.point(swedish, "Past")!!.short)
        // Not again the same day, and then only if it's another
        val day = 24 * 3_600_000L
        served = own.replace("What happened: “I spoke”.", "It was.")
        assertFalse(GrammarFiles.update("sv", from, day - 1))
        assertEquals(1, asked)
        assertTrue(GrammarFiles.update("sv", from, day))
        assertEquals("It was.", past())
        val points = GrammarFiles.entries("sv")
        assertFalse(GrammarFiles.update("sv", from, 2 * day))
        assertEquals(3, asked)
        assertTrue(points === GrammarFiles.entries("sv"))
    }

    @Test
    fun keepsWhatItHasIfTheNewerOneIsUnusable() {
        val before = past()
        // Not there, broken, cut off, or for a newer app
        assertFalse(GrammarFiles.update("sv", from, 0))
        val day = 24 * 3_600_000L
        served = "<html>Something else</html>"
        assertThrows(IOException::class.java) { GrammarFiles.update("sv", from, day) }
        served = own.take(own.length / 4).substringBeforeLast("\n## ")
        assertThrows(IOException::class.java) { GrammarFiles.update("sv", from, 2 * day) }
        assertFalse(GrammarFiles.needsNewerApp("sv"))
        served = own.replace("Format: 1", "Format: 99")
        assertFalse(GrammarFiles.update("sv", from, 3 * day))
        assertTrue(GrammarFiles.needsNewerApp("sv"))
        assertEquals(before, past())
        // One it can read again
        served = own.replace("What happened: “I spoke”.", "It’s over.")
        assertTrue(GrammarFiles.update("sv", from, 4 * day))
        assertFalse(GrammarFiles.needsNewerApp("sv"))
        assertEquals("It’s over.", past())
    }

    @Test
    fun usesWhatWasTakenBefore() {
        served = own.replace("What happened: “I spoke”.", "It’s over.")
        GrammarFiles.update("sv", from, 0)
        // As if the app started again
        GrammarFiles.useFolder(GrammarFiles.folder)
        assertEquals("It’s over.", past())
        // A file spoilt on the phone isn't used
        File(GrammarFiles.folder, "sv.md").writeText("Format: 1\n# A")
        GrammarFiles.useFolder(GrammarFiles.folder)
        assertEquals("What happened: “I spoke”.", past())
    }

    @Test
    fun anExpressionThatNeverEndsIsRefused() {
        val slow = GrammarFiles.parse("Format: 1\n# A\n## a\ntext\n- Find: `的*的*的*x`\n- Id: `a`\n")
        assertThrows(IOException::class.java) { GrammarFiles.tryOut(slow, 20) }
        GrammarFiles.tryOut(GrammarFiles.entries("zh"))
    }

    @Test
    fun aRuleThatCannotBeReadIsNoRule() {
        val chinese = File("../grammar/zh.md").readText()
        assertThrows(IOException::class.java) { GrammarFiles.checked("zh", chinese.replace("- Find: `的[时時]候`", "- Find: `的[时時候`")) }
        assertEquals(GrammarFiles.entries("zh").size, GrammarFiles.checked("zh", chinese).size)
    }
}
