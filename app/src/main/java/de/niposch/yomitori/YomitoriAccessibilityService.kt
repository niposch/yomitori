package de.niposch.yomitori

import de.niposch.yomitori.language.ActiveLanguage
import de.niposch.yomitori.language.LanguageGuess
import kotlin.concurrent.thread
import de.niposch.yomitori.settings.withProfile
import de.niposch.yomitori.settings.Profiles
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.view.accessibility.AccessibilityEvent

class YomitoriAccessibilityService : AccessibilityService() {

    private var button: FloatingButton? = null

    private val handler = Handler(Looper.getMainLooper())

    /** Whether Yomitori hid the keyboard for the overlay; it's given back when the overlay closes. */
    private var keyboardHidden = false

    /** While the overlay is closed to open again ([showAgain]): the keyboard isn't given back meanwhile. */
    private var reopening = false

    /** When the last screenshot was taken: Android allows one a second. */
    private var lastScreenshotAt = 0L

    /** When the app the screen is from last scrolled or changed what it shows, for [scrollAndShow] */
    private var lastChangeAt = 0L

    /** Whether the overlay's sheet shows, which the floating button makes way for */
    fun sheetShows(shows: Boolean) {
        button?.hidden = shows
    }

    override fun onServiceConnected() {
        instance = this
        // For Setup to tell, once it's off, that it was on: the phone stopping Yomitori switches it off
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_WAS_ON, true).apply()
        WakeGuard.watch(this)
        button?.stop()
        button = FloatingButton(this, ::captureAndShow).also(FloatingButton::start)
        // In case Yomitori stopped while it had the keyboard hidden
        softKeyboardController.setShowMode(SHOW_MODE_AUTO)
        // What tells languages of one script apart, so that the first scan needn't wait for it
        val alike = ActiveLanguage.learned().groupBy { it.script }.values.filter { it.size > 1 }.flatten()
        if (alike.isNotEmpty()) thread(priority = Thread.MIN_PRIORITY) { LanguageGuess.prepare(alike) }
    }

    override fun onUnbind(intent: Intent?): Boolean {
        removeButton()
        restoreKeyboard()
        instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        removeButton()
        instance = null
        super.onDestroy()
    }

    private fun removeButton() {
        button?.stop()
        button = null
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        button?.place()
    }

    /**
     * Whether Android's accessibility button has Yomitori, from before Yomitori had its own: pressed, it
     * would only turn the service off.
     */
    fun hasAndroidButton(): Boolean {
        val label = serviceInfo?.resolveInfo?.loadLabel(packageManager)?.toString() ?: return false
        fun has(node: AccessibilityNodeInfo?): Boolean =
            node != null && (node.contentDescription?.toString() == label || (0 until node.childCount).any { has(node.getChild(it)) })
        return windows.any { it.type == AccessibilityWindowInfo.TYPE_SYSTEM && has(it.root) }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (event.eventType and (AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or AccessibilityEvent.TYPE_WINDOWS_CHANGED) != 0) {
            val front = frontApp()
            if (front != null) inFrontAt[front] = SystemClock.uptimeMillis()
            checkCameBack(front)
        }
        if (event.eventType and (AccessibilityEvent.TYPE_VIEW_SCROLLED or AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) == 0) return
        val app = event.packageName?.toString() ?: return
        if (app != packageName && (CaptureStore.sourcePackage == null || app == CaptureStore.sourcePackage)) lastChangeAt = SystemClock.uptimeMillis()
    }

    override fun onInterrupt() {}

    /** The overlay was switched away from with Keep open on ([LookupActivity.leftOpen]): what's in front now is away from its app. */
    fun overlayLeft() {
        handler.post { checkCameBack(frontApp()) }
    }

    /** When each app was last seen in front (uptime millis), for whether the overlay's app was switched away from */
    private val inFrontAt = HashMap<String, Long>()

    /**
     * Brings the overlay left open back once its app is [front] again after another app was, since
     * the overlay was ([LookupActivity.LeftOpen.shownUntil]): as it was if it showed the screen
     * frozen; else the app may have moved on, and its screen is read again once it's still, as
     * after a scroll.
     */
    private fun checkCameBack(front: String?) {
        val left = LookupActivity.leftOpen ?: return
        if (left.expired(SystemClock.uptimeMillis())) return LookupActivity.forget(left)
        if (front != left.app) return
        val away = inFrontAt.any { (app, at) -> at >= left.shownUntil && app != left.app && app != packageName }
        if (!away) return
        LookupActivity.forget(left)
        Log.d(TAG, "Back in ${left.app}: the overlay ${if (left.frozen) "as it was" else "on the screen read again"}")
        if (left.frozen) return LookupActivity.cameBack(this, left)
        LookupActivity.closeLeft(left)
        LookupActivity.translateNext(left)
        val show = showAgain()
        lastChangeAt = SystemClock.uptimeMillis()
        afterSettled(lastChangeAt) { captureFresh(show) }
    }

    /** The app whose window is in front and active; null while there's none (a screen turning off) */
    private fun frontApp(): String? =
        windows.firstOrNull { it.isActive && it.type == AccessibilityWindowInfo.TYPE_APPLICATION }?.root?.packageName?.toString()

    private fun captureAndShow() {
        if (!WakeGuard.allowsOpening(this)) return
        // Pressed again with the overlay in front: it closes
        if (LookupActivity.closeInFront()) return
        // Not opened as the assistant: no page address from the browser this time (a frozen screen keeps its own)
        if (!LookupActivity.keepsFrozen(this)) CaptureStore.assistUrl = null
        capture {
            CaptureStore.onClosed = null
            startActivity(LookupActivity.intent(this))
        }
    }

    /**
     * Captures the screen's text and a screenshot (for OCR), then calls [then] on the main thread.
     * Both must happen before the overlay opens, or they show the overlay instead of the app.
     *
     * An open keyboard is hidden first: the overlay would close it anyway (it takes the focus),
     * and the app below would then lay itself out again, its text no longer where its boxes are.
     * So the capture waits until the keyboard is gone and the app has moved its text; the
     * keyboard may come back when the overlay closes ([restoreKeyboard]).
     */
    fun capture(then: () -> Unit) {
        // Triggered again with the overlay open on a frozen screen: it keeps the moment it shows.
        if (LookupActivity.keepsFrozen(this)) {
            then()
            return
        }
        captureFresh(then)
    }

    /**
     * Does [scroll] again with one finger on the app below once the overlay has closed, waits
     * until the app has stopped moving, then opens the overlay again on the screen as it is then.
     * The overlay has to close: from Android 15 on, touches don't go through an app's activity
     * to another app's, even where its window doesn't take them. The keyboard stays as it was.
     */
    fun scrollAndShow(scroll: AppScroll) {
        val strokes = scroll.strokes(ViewConfiguration.get(this).scaledMinimumFlingVelocity)
        val show = showAgain()
        val settled = {
            lastChangeAt = SystemClock.uptimeMillis()
            afterSettled(SystemClock.uptimeMillis()) { captureFresh(show) }
        }
        fun dispatch(gesture: GestureDescription, next: () -> Unit) {
            val sent = dispatchGesture(gesture, object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) = next()

                // Something else touched the screen meanwhile: the app may have moved all the same
                override fun onCancelled(gestureDescription: GestureDescription?) {
                    Log.w(TAG, "Scroll gesture cancelled")
                    settled()
                }
            }, handler)
            if (!sent) {
                Log.w(TAG, "Scroll gesture not dispatched")
                settled()
            }
        }
        afterOverlayGone(SystemClock.uptimeMillis()) {
            Log.d(TAG, "Scrolling: ${strokes.drag.duration} ms${if (strokes.hold != null) ", then held" else ""}")
            dispatch(strokes.dragGesture()) {
                strokes.holdGesture()?.let { dispatch(it, settled) } ?: settled()
            }
        }
    }

    /**
     * Reads the screen again as the app shows it now, once the overlay has closed, and opens the
     * overlay again on it: through the overlay, neither the app's text nor a screenshot without
     * it can be had. A web page is waited for as on a trigger ([captureNow]), and the screenshot
     * until Android allows another, but not the app to be still: a video's subtitle is read as it is.
     */
    fun captureAgainAndShow() {
        val show = showAgain()
        afterOverlayGone(SystemClock.uptimeMillis()) { afterScreenshotAllowed { captureFresh(show) } }
    }

    /** What opens the overlay again once it has closed for the app below; the keyboard isn't given back meanwhile. */
    private fun showAgain(): () -> Unit {
        reopening = true
        return {
            reopening = false
            // The closed overlay's, if it hasn't gone all the way yet (an assistant session ends with it)
            CaptureStore.onClosed?.invoke()
            CaptureStore.onClosed = null
            startActivity(LookupActivity.intent(this))
        }
    }

    /** Calls [then] once the overlay has closed and its window is off the screen, or after [OVERLAY_GONE_TIMEOUT_MS] */
    private fun afterOverlayGone(since: Long, then: () -> Unit) {
        val gone = !LookupActivity.showing && windows.none { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.root?.packageName == packageName }
        if (gone || SystemClock.uptimeMillis() - since > OVERLAY_GONE_TIMEOUT_MS) {
            if (!gone) Log.w(TAG, "The overlay is still on screen")
            then()
        } else {
            handler.postDelayed({ afterOverlayGone(since, then) }, POLL_MS)
        }
    }

    /**
     * Calls [then] once the app has gone [SETTLED_MS] without scrolling or changing what it shows
     * (a fling can take a while), or after [SETTLE_TIMEOUT_MS] for one that never stops (a video),
     * and no sooner than Android allows another screenshot.
     */
    private fun afterSettled(since: Long, then: () -> Unit) {
        val now = SystemClock.uptimeMillis()
        val still = now - lastChangeAt >= SETTLED_MS || now - since > SETTLE_TIMEOUT_MS
        if (still && now - lastScreenshotAt >= SCREENSHOT_INTERVAL_MS) {
            then()
        } else {
            handler.postDelayed({ afterSettled(since, then) }, POLL_MS)
        }
    }

    /** Calls [then] once Android allows another screenshot */
    private fun afterScreenshotAllowed(then: () -> Unit) {
        val wait = lastScreenshotAt + SCREENSHOT_INTERVAL_MS - SystemClock.uptimeMillis()
        if (wait > 0) handler.postDelayed(then, wait) else then()
    }

    /** [capture] without keeping a frozen screen */
    private fun captureFresh(then: () -> Unit) {
        if (keyboardShowing() && softKeyboardController.setShowMode(SHOW_MODE_HIDDEN)) {
            keyboardHidden = true
            afterKeyboardGone(SystemClock.uptimeMillis()) { captureNow(then) }
        } else {
            captureNow(then)
        }
    }

    private fun keyboardShowing() = windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }

    /**
     * Whether the focused field is being typed in: the keyboard is up, or Yomitori hid it for the
     * overlay (before this capture, or for the overlay that closed to open again)
     */
    private fun typing() = keyboardHidden || keyboardShowing()

    /** Calls [then] once the keyboard's window is gone and the app below has had time to lay itself out again. */
    private fun afterKeyboardGone(since: Long, then: () -> Unit) {
        if (!keyboardShowing() || SystemClock.uptimeMillis() - since > KEYBOARD_TIMEOUT_MS) {
            handler.postDelayed(then, RELAYOUT_MS)
        } else {
            handler.postDelayed({ afterKeyboardGone(since, then) }, POLL_MS)
        }
    }

    /**
     * Lets the keyboard show again after the overlay that hid it has closed, and opens it again
     * for the field that had it, as a tap on that field would, so typing can go on.
     */
    fun restoreKeyboard() {
        if (!keyboardHidden || reopening) return
        keyboardHidden = false
        softKeyboardController.setShowMode(SHOW_MODE_AUTO)
        // Once the app has its focus back
        handler.postDelayed({
            if (!LookupActivity.showing) {
                rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                    ?.takeIf { it.isEditable }
                    ?.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
        }, REFOCUS_MS)
    }

    private fun captureNow(then: () -> Unit) {
        // Triggered again while a page is waited for: the overlay opens once it's there
        if (awaitingPage) return
        val capture = readScreen()
        val since = SystemClock.uptimeMillis()
        val done = { read: Capture ->
            awaitingPage = false
            captured(read, then)
        }
        when {
            capture.unbuiltPages.isNotEmpty() -> {
                awaitingPage = true
                awaitPage(capture, read = false, since, PAGE_TIMEOUT_MS, done)
            }
            // Read once more: Chrome may still have been changing it
            capture.showsPage -> {
                awaitingPage = true
                handler.postDelayed({ awaitPage(capture, read = true, since, PAGE_CHANGING_TIMEOUT_MS, done) }, PAGE_SAME_MS)
            }
            else -> captured(capture, then)
        }
    }

    /** While [awaitPage] waits for a page before the overlay opens */
    private var awaitingPage = false

    /**
     * A web page Chrome hasn't built yet when Yomitori is triggered (AnkiDroid's first card, a
     * Jitendex entry left to OCR) is waited for before the overlay opens: once it shows, Android
     * no longer lets accessibility services read the app below, which an app's activity covers
     * even where its window takes no touches (only the system's own windows don't count). The
     * WebViews in [capture] are asked every [PAGE_POLL_MS] whether they have their page's views
     * ([AccessibilityCapture.pageBuilt]); once one has ([read]), the screen is read again until
     * two reads [PAGE_SAME_MS] apart are the same, as Chrome lays the page out in steps and the
     * app may still be adding to it (AnkiDroid's answer buttons). A page already built is read
     * again the same way ([read]): Chrome puts what changed on a page in its views only once it's
     * asked for them, a moment later, so a page of mokuro's reader read right after it was turned
     * had the lines where Chrome had them before, or not yet, and OCR read the text there instead.
     * After [timeout] the screen is read as it is then, as the screenshot OCR reads is taken then
     * (the app may have changed meanwhile), what's missing left to OCR. Doesn't block, unlike each read.
     */
    private fun awaitPage(capture: Capture, read: Boolean, since: Long, timeout: Long, then: (Capture) -> Unit) {
        val waited = SystemClock.uptimeMillis() - since
        val built = !read && AccessibilityCapture.pageBuilt(capture.unbuiltPages)
        val again = if (read || built) readScreen() else null
        when {
            waited >= timeout -> {
                Log.d(TAG, if (read) "The page still changing after $waited ms" else "WebView without its page's views after $waited ms")
                then(again ?: readScreen())
            }
            again == null -> handler.postDelayed({ awaitPage(capture, false, since, timeout, then) }, PAGE_POLL_MS)
            read && again.blocks == capture.blocks -> {
                Log.d(TAG, "Page read after ${SystemClock.uptimeMillis() - since} ms")
                then(again)
            }
            // Gone back to nothing: waited for again
            again.unbuiltPages.isNotEmpty() && !AccessibilityCapture.pageBuilt(again.unbuiltPages) -> awaitPage(again, false, since, timeout, then)
            else -> handler.postDelayed({ awaitPage(again, true, since, timeout, then) }, PAGE_SAME_MS)
        }
    }

    /**
     * [capture] as the overlay's, with a screenshot of the screen, then [then]. Yomitori's button is
     * off the screen for that. Android's accessibility button, if there's one, is in the way: what's
     * under it comes from a screenshot of the app's window alone ([shootUnder]), taken at the same time.
     */
    private fun captured(capture: Capture, then: () -> Unit) {
        val away = button ?: return shoot(capture, then)
        away.away {
            shoot(capture) {
                away.back()
                then()
            }
        }
    }

    /** The screen's text as it is now, in the language of the app in front */
    private fun readScreen(): Capture = withProfile(profileInFront()) { AccessibilityCapture.capture(this, typing()) }

    /** The settings profile for the app in front, which says the language read there */
    private fun profileInFront() = Profiles(this).forApp(rootInActiveWindow?.packageName?.toString())

    private fun shoot(capture: Capture, then: () -> Unit) {
        val profile = profileInFront()
        withProfile(profile) { CaptureStore.update(capture.blocks, capture.ignored, tree = capture.raw) }
        CaptureStore.source = capture.source
        CaptureStore.sourcePackage = rootInActiveWindow?.packageName?.toString()
        CaptureStore.screenshot = null
        lastScreenshotAt = SystemClock.uptimeMillis()
        var waiting = 2
        var screen: Bitmap? = null
        var under: Pair<Bitmap, Rect>? = null
        fun done() {
            if (--waiting > 0) return
            val button = capture.button
            val clean = screen?.let { shot -> if (button != null) under?.let { (window, at) -> ButtonEraser.erase(shot, button, window, at, resources.displayMetrics.density) } else null }
            CaptureStore.screenshot = clean ?: screen
            // Its place shows the app now, so OCR may read there
            if (clean != null) withProfile(profile) { CaptureStore.update(capture.blocks, capture.ignored - button!!, tree = capture.raw) }
            then()
        }
        shootUnder(capture.button) { window, at ->
            if (window != null && at != null) under = window to at
            done()
        }
        takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
            override fun onSuccess(result: ScreenshotResult) {
                screen = result.bitmap()
                done()
            }

            override fun onFailure(errorCode: Int) {
                // e.g. a second trigger within a second (Android's limit) or a window that forbids screenshots
                Log.w(TAG, "No screenshot (error $errorCode)")
                done()
            }
        })
    }

    // A software copy: hardware bitmaps' pixels can't be read, nor kept after the buffer closes.
    private fun ScreenshotResult.bitmap(): Bitmap? =
        hardwareBuffer.use { buffer -> Bitmap.wrapHardwareBuffer(buffer, colorSpace)?.copy(Bitmap.Config.ARGB_8888, false) }

    /**
     * A screenshot of only the window under [button] (Android 14 and later), and where that window
     * is; nulls if there's no button, or the window under it is the system's.
     */
    private fun shootUnder(button: Rect?, then: (Bitmap?, Rect?) -> Unit) {
        if (button == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return then(null, null)
        val bounds = Rect()
        // The topmost first
        val window = windows.firstOrNull {
            it.getBoundsInScreen(bounds)
            it.type == AccessibilityWindowInfo.TYPE_APPLICATION && bounds.contains(button.centerX(), button.centerY())
        } ?: return then(null, null)
        takeScreenshotOfWindow(window.id, mainExecutor, object : TakeScreenshotCallback {
            override fun onSuccess(result: ScreenshotResult) = then(result.bitmap(), bounds)

            override fun onFailure(errorCode: Int) {
                Log.w(TAG, "No screenshot of the window under the button (error $errorCode)")
                then(null, null)
            }
        })
    }

    companion object {
        private const val TAG = "YomitoriCapture"

        /** Whether it's turned on: asks the system rather than checking for a running service, which binds a moment after the app starts. */
        fun isEnabled(context: Context): Boolean {
            val enabled = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
            val component = ComponentName(context, YomitoriAccessibilityService::class.java)
            return enabled.split(':').any { ComponentName.unflattenFromString(it) == component }
        }

        private const val POLL_MS = 30L
        private const val KEYBOARD_TIMEOUT_MS = 1000L

        /** How long apps take to lay themselves out again once the keyboard is gone (its animation is over by then). */
        private const val RELAYOUT_MS = 250L

        /** How long the app below takes to get the focus back once the overlay has closed. */
        private const val REFOCUS_MS = 300L

        /** How long the overlay may take to close before a scroll is handed to the app below anyway */
        private const val OVERLAY_GONE_TIMEOUT_MS = 1000L

        /** How long an app has to stay still after a scroll before the screen is read again */
        private const val SETTLED_MS = 200L
        private const val SETTLE_TIMEOUT_MS = 2000L

        /**
         * How often a web page not built yet is asked for, how long apart two reads of it must be
         * the same, and how long it's waited for before the overlay opens without it ([awaitPage])
         */
        private const val PAGE_POLL_MS = 50L
        private const val PAGE_SAME_MS = 150L
        private const val PAGE_TIMEOUT_MS = 3000L

        /** How long a page already built is read again while it changes (a page still animating) */
        private const val PAGE_CHANGING_TIMEOUT_MS = 1000L

        /** Android's limit on screenshots, with some margin */
        private const val SCREENSHOT_INTERVAL_MS = 1050L

        /** Set while the user has the service enabled; the assistant session uses it for a full-screen capture. */
        @Volatile
        var instance: YomitoriAccessibilityService? = null
            private set

        const val PREFS = "accessibility_service"

        /** Whether the service has been on since Yomitori was installed */
        const val KEY_WAS_ON = "was_on"
    }
}
