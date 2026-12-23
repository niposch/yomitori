package de.niposch.yomitori

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

class AppUpdateTest {
    private val releases = "https://github.com/niposch/yomitori/releases/"
    private val sha = "a".repeat(64)
    private fun json(code: Int = 6006001, name: String = "6.6.1", apk: String = "${releases}download/v6.6.1/yomitori-6.6.1.apk", sha256: String = sha) =
        """{"versionCode": $code, "versionName": "$name", "apk": "$apk", "sha256": "$sha256", "size": 123, "minSdk": 30}"""

    @Test
    fun readsTheNewestRelease() {
        var asked = ""
        val update = AppUpdate.latest(releases) { asked = it; json(sha256 = "A".repeat(64)) }
        assertEquals("https://github.com/niposch/yomitori/releases/latest/download/update.json", asked)
        assertEquals(AppUpdate(6006001, "6.6.1", "${releases}download/v6.6.1/yomitori-6.6.1.apk", sha, 123), update)
        assertEquals(update, AppUpdate.parse(update.json(), releases))
    }

    @Test
    fun refusesWhatIsntOne() {
        for (bad in listOf(
            "<html>", "{}", json(apk = "https://example.com/yomitori.apk"), json(apk = "http://github.com/niposch/yomitori/releases/download/v1/a.apk"),
            json(apk = "${releases}download/../../../other/a.apk"), json(sha256 = "abc"), json(code = 7000000),
        )) assertThrows(bad, IOException::class.java) { AppUpdate.parse(bad, releases) }
    }

    @Test
    fun keepsOnlyAFileWithItsHash() {
        val dir = Files.createTempDirectory("verified").toFile()
        try {
            val part = File(dir, "a.part").apply { writeText("abc") }
            val file = File(dir, "a")
            assertThrows(IOException::class.java) { VerifiedDownload.put(part, file, sha) }
            assertFalse(file.exists())
            VerifiedDownload.put(part, file, "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
            assertTrue(file.readText() == "abc")
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun tellsWhichAppIsTooOld() {
        val version = LookUpVersion(oldest = 2, newest = 3)
        assertEquals(
            listOf(LookUpVersion.Fit.SENDER_TOO_OLD, LookUpVersion.Fit.UNDERSTOOD, LookUpVersion.Fit.UNDERSTOOD, LookUpVersion.Fit.YOMITORI_TOO_OLD),
            (1..4).map(version::fit),
        )
    }
}
