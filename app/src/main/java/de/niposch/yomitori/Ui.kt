package de.niposch.yomitori

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.Base64
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** What Yomitori's pages are made of: buttons that are only an icon, and rounded cards */

fun Context.dp(value: Float): Int = (value * resources.displayMetrics.density).toInt()

fun Context.themeColorOf(attr: Int): Int = obtainStyledAttributes(intArrayOf(attr)).run { getColor(0, Color.GRAY).also { recycle() } }

/** Whether there's a tablet's room: on a tablet, or an unfolded phone, but not in a narrow part of its split screen */
val Context.isTablet: Boolean get() = resources.configuration.smallestScreenWidthDp >= 600

/** Whether there's room for two things side by side: a tablet on its side. As layout-sw600dp-w840dp-land */
val Context.sideBySide: Boolean get() = isTablet && resources.configuration.run { screenWidthDp >= 840 && screenWidthDp > screenHeightDp }

/** On a tablet, this no wider than [most] dp, in the middle of the [within] dp it has; to be called once its own padding is set */
fun View.keepColumn(most: Int = 640, within: Int = resources.configuration.screenWidthDp) {
    if (!context.isTablet || within <= most) return
    val side = context.dp((within - most) / 2f)
    setPadding(paddingLeft + side, paddingTop, paddingRight + side, paddingBottom)
}

/** A button that's only [icon], with [label] for a long press and for who can't see it */
fun Context.iconButton(icon: Int, label: CharSequence, onClick: (View) -> Unit): ImageButton = ImageButton(this).apply {
    setImageResource(icon)
    contentDescription = label
    tooltipText = label
    setBackgroundResource(TypedValue().also { theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, it, true) }.resourceId)
    val pad = dp(12f)
    setPadding(pad, pad, pad, pad)
    minimumWidth = dp(48f)
    minimumHeight = dp(48f)
    setOnClickListener(onClick)
}

/** The same in a list's row, dimmed while it's not [enabled] */
fun Context.iconButton(icon: Int, label: Int, enabled: Boolean = true, onClick: () -> Unit): ImageButton = iconButton(icon, getString(label)) { onClick() }.apply {
    isEnabled = enabled
    if (!enabled) alpha = 0.25f
}

/** The background of something in a card of its own: in [color], with round corners ([radius] dp), and a ripple */
fun Context.cardBackground(radius: Float = 20f, color: Int = R.color.look_card): RippleDrawable {
    val shape = GradientDrawable().apply {
        cornerRadius = dp(radius).toFloat()
        setColor(getColor(color))
    }
    return RippleDrawable(ColorStateList.valueOf(themeColorOf(android.R.attr.colorControlHighlight)), shape, shape)
}

/** The thin line between two things side by side */
fun Context.paneLine(): View = View(this).apply {
    setBackgroundColor(themeColorOf(android.R.attr.textColorPrimary) and 0xFFFFFF or (LINE_ALPHA shl 24))
}

/** A card saying [title], and [summary] under it if not empty, after its [icon]; a tap opens what it's about */
fun Context.noticeCard(icon: Int, title: String, summary: String, open: () -> Unit): LinearLayout = LinearLayout(this).apply {
    gravity = Gravity.CENTER_VERTICAL
    val pad = dp(14f)
    setPadding(pad, pad, pad, pad)
    background = cardBackground()
    setOnClickListener { open() }
    addView(ImageView(context).apply {
        setImageResource(icon)
        imageTintList = ColorStateList.valueOf(themeColorOf(android.R.attr.colorAccent))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }, LinearLayout.LayoutParams(dp(24f), dp(24f)).apply { marginEnd = pad })
    addView(LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        addView(TextView(context).apply {
            text = title
            textSize = 16f
            setTextColor(themeColorOf(android.R.attr.textColorPrimary))
        })
        if (summary.isNotEmpty()) addView(TextView(context).apply {
            id = R.id.home_card_summary
            text = summary
        })
    }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
    addView(ImageView(context).apply {
        setImageResource(R.drawable.ic_chevron_right)
        alpha = 0.5f
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }, LinearLayout.LayoutParams(dp(18f), dp(18f)))
}

/** The opacity of a line: the text colour, faint */
private const val LINE_ALPHA = 0x18

/**
 * A page whose [top] is on a band of colour: from the screen's upper edge, behind the status bar, to a
 * wire along [top]'s lower edge, which the bird sits on. The band is as wide as [across], or the page if
 * that's null, and gone while [top] is.
 */
@SuppressLint("ViewConstructor")
class BandLayout(context: Context, private val top: View, private val across: View? = null) : FrameLayout(context) {
    private val band = Paint().apply { color = context.getColor(R.color.look_band) }
    private val wire = Paint().apply { color = context.getColor(R.color.look_wire) }
    private val place = Rect()

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        invalidate()
    }

    override fun dispatchDraw(canvas: Canvas) {
        if (top.isShown) {
            place.set(0, 0, top.width, top.height)
            offsetDescendantRectToMyCoords(top, place)
            val foot = place.bottom.toFloat()
            var end = width
            if (across != null) {
                place.set(0, 0, across.width, across.height)
                offsetDescendantRectToMyCoords(across, place)
                end = place.right
            }
            canvas.drawRect(0f, 0f, end.toFloat(), foot, band)
            canvas.drawRect(0f, foot - context.dp(WIRE_DP), end.toFloat(), foot, wire)
        }
        super.dispatchDraw(canvas)
    }

    companion object {
        const val WIRE_DP = 3f
    }
}

/** The bird, its feet on the wire of the band it's at the foot of */
fun Context.bird(): ImageView = ImageView(this).apply {
    setImageResource(R.drawable.bird)
    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
}

/** The app's font for the pages in web views, which may not read the app's files: their styles hold it themselves */
fun webFonts(context: Context): String = webFonts ?: listOf(R.font.zen_maru_medium to 400, R.font.zen_maru_bold to 700).joinToString("") { (font, weight) ->
    val bytes = context.resources.openRawResource(font).use { it.readBytes() }
    "@font-face { font-family: Yomitori; font-weight: $weight; src: url(data:font/ttf;base64,${Base64.encodeToString(bytes, Base64.NO_WRAP)}); }"
}.also { webFonts = it }

private var webFonts: String? = null
