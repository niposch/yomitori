package io.github.kvth.hiroi.downloads

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import io.github.kvth.hiroi.R
import io.github.kvth.hiroi.themeColorOf

/** The downloads page's picture: a ring filled as far as everything is there ([show]), round an arrow, or a tick when it all is */
class ProgressRing(context: Context, attrs: AttributeSet?) : View(context, attrs) {
    private val dp = resources.displayMetrics.density
    private val accent = context.themeColorOf(android.R.attr.colorAccent)
    private val ring = RectF()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 7 * dp
        strokeCap = Paint.Cap.ROUND
    }
    private var done = 0f

    fun show(done: Float) {
        if (done == this.done) return
        this.done = done
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val inset = paint.strokeWidth / 2
        ring.set(inset, inset, width - inset, height - inset)
        paint.color = accent and 0xFFFFFF or (0x30 shl 24)
        canvas.drawOval(ring, paint)
        paint.color = accent
        if (done > 0f) canvas.drawArc(ring, -90f, 360f * done.coerceAtMost(1f), false, paint)
        val icon = context.getDrawable(if (done >= 1f) R.drawable.ic_done else R.drawable.ic_download) ?: return
        icon.setTint(accent)
        val half = (width * 0.22f).toInt()
        icon.setBounds(width / 2 - half, height / 2 - half, width / 2 + half, height / 2 + half)
        icon.draw(canvas)
    }
}
