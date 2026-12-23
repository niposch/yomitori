package de.niposch.yomitori

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SheetSideTest {
    private fun onLeft(left: Int, right: Int, now: Boolean?) = SheetSide.onLeft(left, right, width = 1280, panel = 450, now)

    @Test
    fun opensAwayFromTheWord() {
        assertTrue(onLeft(1100, 1130, null))
        assertFalse(onLeft(100, 130, null))
    }

    @Test
    fun staysWhereItIsWhileItCoversNothing() {
        assertTrue(onLeft(500, 530, true))
        assertFalse(onLeft(700, 730, false))
    }

    @Test
    fun goesToTheOtherSideOffTheWord() {
        assertFalse(onLeft(300, 330, true))
        assertTrue(onLeft(900, 930, false))
    }

    @Test
    fun staysWhereBothSidesCoverTheText() {
        assertTrue(onLeft(100, 1200, true))
        assertFalse(onLeft(100, 1200, false))
    }
}
