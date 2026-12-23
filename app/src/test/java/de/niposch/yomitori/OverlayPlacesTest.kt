package de.niposch.yomitori

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where the overlay's bar goes when it's let go, and where it is the next time. */
class OverlayPlacesTest {
    private fun width(fit: OverlayPlaces.Fit, badge: Int) = badge + fit.icon * (fit.shown + 2) + fit.end

    @Test
    fun theWholeBarIsOnTheScreenWhateverItsSize() {
        val fractions = listOf(0f, 0.01f, 0.3f, 0.5f, 0.99f, 1f, -2f, 7f, Float.NaN)
        // Rooms in dp: split screens, phones upright and on their side, tablets; as a density or display size makes them pixels
        for (density in listOf(1f, 1.5f, 2.625f, 3.5f, 4.5f)) for (dp in listOf(150, 200, 230, 304, 344, 395, 580, 800, 1264)) for (icons in 0..3) {
            val room = (dp * density).toInt()
            val badge = (52 * density).toInt()
            val fit = OverlayPlaces.fit(room, badge, icons, (48 * density).toInt(), (32 * density).toInt())
            val bar = width(fit, badge)
            assertTrue("$dp dp, $icons icons: $bar of $room", bar <= room && fit.icon >= (20 * density).toInt())
            for (f in fractions) OverlayPlaces.at(f, room, bar).let { assertTrue("$f of $room: $it", it >= 0f && it + bar <= room + 0.01f) }
        }
        // Smaller first, then fewer of its icons
        assertEquals(OverlayPlaces.Fit(48, 3, 2), OverlayPlaces.fit(395, 52, 3, 48, 32))
        assertEquals(3, OverlayPlaces.fit(230, 52, 3, 48, 32).shown)
        assertTrue(OverlayPlaces.fit(200, 52, 3, 48, 32).shown < 3)
    }

    @Test
    fun itsBackInTheLikePlaceWithTheScreenTurned() {
        // Let go against the right edge, halfway down: there too on its side, with more icons, and back
        val fx = OverlayPlaces.fraction(145f, 395, 250, 0f)
        val fy = OverlayPlaces.fraction(374f, 800, 52, 0f)
        assertEquals(1f to 0.5f, fx to fy)
        assertEquals(500f, OverlayPlaces.at(fx, 800, 300), 0f)
        assertEquals(149f, OverlayPlaces.at(fy, 350, 52), 0f)
        assertEquals(145f, OverlayPlaces.at(fx, 395, 250), 0f)
    }

    @Test
    fun aFingerCantDragItOut() {
        assertEquals(0f, OverlayPlaces.within(-30f, 395, 250), 0f)
        assertEquals(145f, OverlayPlaces.within(900f, 395, 250), 0f)
        assertEquals(0f, OverlayPlaces.within(20f, 200, 250), 0f)
        // A bar as wide as its room keeps where it was across, for when there's more
        assertEquals(0.8f, OverlayPlaces.fraction(0f, 250, 250, 0.8f), 0f)
    }
}
