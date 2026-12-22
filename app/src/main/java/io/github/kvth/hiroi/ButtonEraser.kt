package io.github.kvth.hiroi

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import kotlin.math.abs

/** Takes Android's floating accessibility button out of a screenshot, so it isn't there twice when the picture moves */
object ButtonEraser {
    /** How far the button's shadow reaches beyond its window */
    private const val SHADOW_DP = 12f

    /** How different the two screenshots may be round the button, of 255, for the one to go into the other */
    private const val MOST_APART = 12

    /**
     * [screen] with what's at [button] taken from [window], a screenshot of the app's window alone,
     * which is at [at]. Null if that wouldn't fit in: a window of another size than its picture,
     * or something else over the app there (a dialog's shade).
     */
    fun erase(screen: Bitmap, button: Rect, window: Bitmap, at: Rect, density: Float): Bitmap? {
        if (window.width != at.width() || window.height != at.height()) return null
        val shadow = (SHADOW_DP * density).toInt()
        val area = Rect(button).apply { inset(-shadow, -shadow) }
        if (!area.intersect(at) || !area.intersect(0, 0, screen.width, screen.height)) return null
        if (apart(screen, window, area, at) > MOST_APART) return null
        val out = screen.copy(Bitmap.Config.ARGB_8888, true) ?: return null
        Canvas(out).drawBitmap(window, Rect(area).apply { offset(-at.left, -at.top) }, area, null)
        return out
    }

    /** How different the two are along [area]'s edge, on average */
    private fun apart(screen: Bitmap, window: Bitmap, area: Rect, at: Rect): Int {
        var sum = 0L
        var count = 0
        fun add(x: Int, y: Int) {
            val a = screen.getPixel(x, y)
            val b = window.getPixel(x - at.left, y - at.top)
            sum += abs(Color.red(a) - Color.red(b)) + abs(Color.green(a) - Color.green(b)) + abs(Color.blue(a) - Color.blue(b))
            count += 3
        }
        for (x in area.left until area.right step 3) {
            add(x, area.top)
            add(x, area.bottom - 1)
        }
        for (y in area.top until area.bottom step 3) {
            add(area.left, y)
            add(area.right - 1, y)
        }
        return (sum / count.coerceAtLeast(1)).toInt()
    }
}
