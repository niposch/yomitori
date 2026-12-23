package de.niposch.yomitori

/** Which side of a tablet's screen the overlay's panel is at, so it doesn't cover the word looked up */
object SheetSide {
    /**
     * Whether it's at the left, for a word from [left] to [right] on a screen [width] wide, of
     * which it covers [panel]; [now]: whether it's there already, null while it's closed. Open, it
     * stays unless it covers the word and wouldn't at the other side. Else it's away from the word.
     */
    fun onLeft(left: Int, right: Int, width: Int, panel: Int, now: Boolean?): Boolean {
        fun covers(onLeft: Boolean) = if (onLeft) left < panel else right > width - panel
        if (now != null && (!covers(now) || covers(!now))) return now
        return left + right >= width
    }
}
