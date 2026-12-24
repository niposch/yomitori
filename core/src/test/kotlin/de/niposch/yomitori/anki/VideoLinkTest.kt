package de.niposch.yomitori.anki

import org.junit.Assert.assertEquals
import org.junit.Test

class VideoLinkTest {
    @Test
    fun opensAtTheLineOnlyIfWanted() {
        val url = "https://www.youtube.com/watch?v=abc&t=83s"
        assertEquals(url, VideoLink.of(url, "1:23", atLine = true))
        assertEquals("https://www.youtube.com/watch?v=abc", VideoLink.of(url, "1:23", atLine = false))
        assertEquals("https://www.youtube.com/watch?v=abc&list=x", VideoLink.of("https://www.youtube.com/watch?t=83s&v=abc&list=x", "1:23", atLine = false))
        assertEquals("https://youtu.be/abc", VideoLink.of("https://youtu.be/abc?t=83", "1:23", atLine = false))
        // The player said where it was, the link didn't
        assertEquals("https://www.youtube.com/watch?v=abc&t=3723s", VideoLink.of("https://www.youtube.com/watch?v=abc", "1:02:03", atLine = true))
        assertEquals("https://youtu.be/abc?t=83s", VideoLink.of("https://youtu.be/abc", "1:23", atLine = true))
    }

    @Test
    fun leavesOtherLinksAlone() {
        for (at in listOf(true, false)) {
            assertEquals("https://example.com/?t=5", VideoLink.of("https://example.com/?t=5", "1:23", at))
            assertEquals("https://youtu.be/abc?t=5", VideoLink.of("https://youtu.be/abc?t=5", "", at))
        }
    }
}
