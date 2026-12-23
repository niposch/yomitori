package de.niposch.yomitori

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.Toast
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Yomitori's own button over other apps, which opens it on the screen. The accessibility service shows
 * it, so it needs no permission of its own, and it's switched on and off in Yomitori ([setShown]).
 * Dragged, it stays where it's let go, anywhere on the screen; dropped on the cross that shows
 * meanwhile, it's switched off, and only it: Android's accessibility button takes the service with
 * it when it's removed that way.
 */
class FloatingButton(private val service: AccessibilityService, private val onPress: () -> Unit) {
    private val windows = service.getSystemService(WindowManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val prefs = prefs(service)
    private val size = service.dp(SIZE_DP)

    private var button: View? = null
    private var cross: View? = null
    private val at = params(size).apply { gravity = Gravity.TOP or Gravity.START }

    private val changed = SharedPreferences.OnSharedPreferenceChangeListener { _, key -> if (key == KEY_SHOWN) update() }

    /** Not on the lock screen, unless Yomitori opens there */
    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = if (intent.action == Intent.ACTION_SCREEN_OFF) remove() else update()
    }

    fun start() {
        prefs.registerOnSharedPreferenceChangeListener(changed)
        service.registerReceiver(screen, IntentFilter(Intent.ACTION_SCREEN_OFF).apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        })
        update()
    }

    fun stop() {
        prefs.unregisterOnSharedPreferenceChangeListener(changed)
        runCatching { service.unregisterReceiver(screen) }
        remove()
    }

    /** Where it was let go; with the screen turned since, the same place on it as it is now */
    fun place() {
        val view = button ?: return
        val (fx, fy) = place(prefs)
        val rest = rest()
        at.x = rest.left + (fx * rest.width()).roundToInt()
        at.y = rest.top + (fy * rest.height()).roundToInt()
        windows.updateViewLayout(view, at)
    }

    /**
     * Calls [then] with the button off the screen, for a screenshot without it. Its window stays,
     * see-through, until [back].
     */
    fun away(then: () -> Unit) {
        val view = button?.takeUnless { hidden } ?: return then()
        var called = false
        val once = Runnable {
            if (!called) {
                called = true
                then()
            }
        }
        view.viewTreeObserver.registerFrameCommitCallback { main.postDelayed(once, ON_SCREEN_MS) }
        view.alpha = 0f
        // No frame comes with the screen off
        main.postDelayed(once, AWAY_TIMEOUT_MS)
    }

    fun back() {
        button?.alpha = 1f
    }

    /** While the overlay's sheet shows, which has a cross of its own the button could be over */
    var hidden = false
        set(value) {
            field = value
            button?.visibility = if (value) View.GONE else View.VISIBLE
        }

    private fun update() {
        val locked = service.getSystemService(KeyguardManager::class.java).isKeyguardLocked && !WakeGuard.opensOnLockScreen(service)
        if (isShown(service) && !locked) add() else remove()
    }

    private fun add() {
        if (button != null) return
        val view = FrameLayout(service).apply {
            // The icon in a circle; its drawing has the margins launchers cut off
            addView(FrameLayout(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(service.getColor(R.color.ic_launcher_background))
                    setStroke(service.dp(1.5f), 0x66FFFFFF)
                }
                addView(ImageView(context).apply { setImageResource(R.drawable.ic_button) }, FrameLayout.LayoutParams(size * 2 / 3, size * 2 / 3, Gravity.CENTER))
            }, FrameLayout.LayoutParams(size, size))
            contentDescription = service.getString(R.string.floating_button)
            setOnClickListener { onPress() }
        }
        listen(view)
        windows.addView(view, at)
        button = view
        hidden = hidden
        place()
    }

    private fun remove() {
        button?.let(windows::removeViewImmediate)
        button = null
        removeCross()
    }

    /** A tap presses it; moved, it follows the finger, held first or not */
    @SuppressLint("ClickableViewAccessibility")
    private fun listen(view: View) {
        val slop = ViewConfiguration.get(service).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var fromX = 0
        var fromY = 0
        var dragging = false
        var over = false
        view.setOnTouchListener { _, event ->
            val dx = event.rawX - downX
            val dy = event.rawY - downY
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    fromX = at.x
                    fromY = at.y
                    dragging = false
                    over = false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!dragging && hypot(dx, dy) > slop) {
                        dragging = true
                        showCross()
                    }
                    if (dragging) {
                        val rest = rest()
                        at.x = (fromX + dx.toInt()).coerceIn(rest.left, rest.right)
                        at.y = (fromY + dy.toInt()).coerceIn(rest.top, rest.bottom)
                        windows.updateViewLayout(view, at)
                        val now = onCross(event.rawX, event.rawY)
                        if (now != over) {
                            over = now
                            view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                            cross?.animate()?.scaleX(if (over) 1.3f else 1f)?.scaleY(if (over) 1.3f else 1f)?.setDuration(100)?.start()
                        }
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    removeCross()
                    when {
                        !dragging -> if (event.actionMasked == MotionEvent.ACTION_UP) view.performClick()
                        over -> {
                            setShown(service, false)
                            Toast.makeText(service, R.string.floating_button_hidden, Toast.LENGTH_LONG).show()
                        }
                        else -> {
                            val rest = rest()
                            prefs.edit()
                                .putFloat(KEY_X, (at.x - rest.left) / rest.width().coerceAtLeast(1).toFloat())
                                .putFloat(KEY_Y, (at.y - rest.top) / rest.height().coerceAtLeast(1).toFloat())
                                .apply()
                        }
                    }
                }
            }
            true
        }
    }

    /** Where the cross is, at the bottom in the middle: its centre */
    private fun crossCentre(): Pair<Float, Float> = room().let { (width, height) -> width / 2f to height - CROSS_UP_DP.px.toFloat() }

    private fun onCross(x: Float, y: Float) = crossCentre().let { (cx, cy) -> hypot(x - cx, y - cy) < CROSS_REACH_DP.px }

    private fun showCross() {
        if (cross != null) return
        val room = CROSS_DP.px * 2
        val view = FrameLayout(service).apply {
            addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_close)
                setColorFilter(Color.WHITE)
                val pad = service.dp(16f)
                setPadding(pad, pad, pad, pad)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(0xE6202124.toInt())
                    setStroke(service.dp(1.5f), 0x66FFFFFF)
                }
            }, FrameLayout.LayoutParams(CROSS_DP.px, CROSS_DP.px, Gravity.CENTER))
        }
        val (x, y) = crossCentre()
        windows.addView(view, params(room).apply {
            gravity = Gravity.TOP or Gravity.START
            this.x = (x - room / 2).toInt()
            this.y = (y - room / 2).toInt()
            flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        })
        cross = view.getChildAt(0)
    }

    private fun removeCross() {
        (cross?.parent as? View)?.let(windows::removeViewImmediate)
        cross = null
    }

    private fun room(): Pair<Int, Int> = windows.currentWindowMetrics.bounds.let { it.width() to it.height() }

    /** Where its corner may be: anywhere but over the status and navigation bars, where Android's own swipes would take a drag from it */
    private fun rest(): Rect {
        val metrics = windows.currentWindowMetrics
        val bars = metrics.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars())
        val left = bars.left
        val top = bars.top
        return Rect(left, top, (metrics.bounds.width() - bars.right - size).coerceAtLeast(left), (metrics.bounds.height() - bars.bottom - size).coerceAtLeast(top))
    }

    private val Float.px get() = service.dp(this)

    private fun params(size: Int) = WindowManager.LayoutParams(
        size, size, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply { layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS }

    companion object {
        private const val PREFS = "floating_button"
        private const val KEY_SHOWN = "shown"
        private const val KEY_X = "x"
        private const val KEY_Y = "y"

        private const val SIZE_DP = 48f

        private const val CROSS_DP = 60f
        private const val CROSS_UP_DP = 120f
        private const val CROSS_REACH_DP = 60f

        /** From when a frame is drawn until the screen shows it, for certain */
        private const val ON_SCREEN_MS = 40L
        private const val AWAY_TIMEOUT_MS = 250L

        private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

        /** Its place, across and down, each 0 to 1 between the bars: at the right, above the sheet, until it's moved */
        private fun place(prefs: SharedPreferences) = prefs.getFloat(KEY_X, 1f) to prefs.getFloat(KEY_Y, 0.5f)

        /** Whether it's switched on, which it is to begin with; it shows while the service is on too */
        fun isShown(context: Context): Boolean = prefs(context).getBoolean(KEY_SHOWN, true)

        fun setShown(context: Context, shown: Boolean) = prefs(context).edit().putBoolean(KEY_SHOWN, shown).apply()
    }
}
