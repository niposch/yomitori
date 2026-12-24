package de.niposch.yomitori

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.Toast
import de.niposch.yomitori.dictionary.DictionarySettings
import de.niposch.yomitori.japanese.Grammar
import de.niposch.yomitori.language.ActiveLanguage
import de.niposch.yomitori.language.GrammarFiles
import de.niposch.yomitori.language.Language
import de.niposch.yomitori.settings.ActiveProfile
import de.niposch.yomitori.settings.activeProfile
import org.json.JSONObject

/**
 * The grammar guide ([GrammarPage]): every construction the results can point out, by level, to
 * browse and search. It needs no download, but takes newer texts by itself ([GrammarUpdates]). "Got it" is the results' own, so what's ticked here
 * isn't pointed out there any more. A tap on an example looks the word up, over the guide.
 */
class GrammarActivity : Activity() {

    private lateinit var lookup: DictionaryLookup
    private lateinit var settings: DictionarySettings
    private lateinit var page: GrammarPage
    private lateinit var guide: WebView
    private lateinit var detail: FrameLayout

    /** The profile in use when the page was opened, for as long as it's open */
    private lateinit var profile: ActiveProfile.Use

    override fun onNavigateUp(): Boolean {
        finish()
        return true
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        actionBar?.setDisplayHomeAsUpEnabled(true)
        profile = ActiveProfile.use(activeProfile())
        settings = DictionarySettings(this)
        lookup = DictionaryLookup(this, { "" }, { null })
        val language = ActiveLanguage.current
        page = GrammarPage(language, Grammar.pointsOf(language))
        guide = guideView()
        // A word's results, over the guide
        detail = FrameLayout(this).apply {
            setBackgroundColor(themeColorOf(android.R.attr.colorBackground))
            isClickable = true
            visibility = View.GONE
            addView(lookup.web, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }
        placeDetail()
        // The insets become the frame's padding, so the content keeps its own
        setContentView(FrameLayout(this).apply {
            fitsSystemWindows = true
            addView(guide, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(detail, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        })
        val note = if (GrammarFiles.needsNewerApp(language.code)) getString(R.string.grammar_needs_update) else ""
        val look = GrammarPage.Look(
            ResultsHtml.Colors(
                css(themeColorOf(android.R.attr.textColorPrimary)), css(themeColorOf(android.R.attr.textColorSecondary)),
                css(themeColorOf(android.R.attr.colorAccent)), css(themeColorOf(android.R.attr.colorBackground)),
            ),
            css(getColor(R.color.look_card)),
            LEVEL_COLORS.map { css(getColor(it)) },
        )
        guide.loadDataWithBaseURL(null, page.html(settings.knownGrammar, state().getString(LEVEL + language.code, null), look, webFonts(this), note), "text/html", "utf-8", null)
    }

    /** The results' column; the page stays through a turn of the screen, so its width is set anew */
    private fun placeDetail() {
        detail.setPadding(dp(8f), 0, dp(8f), 0)
        detail.keepColumn(760)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        placeDetail()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun guideView() = WebView(this).apply {
        setBackgroundColor(Color.TRANSPARENT)
        // Only Yomitori's own HTML: nothing from the network or files
        settings.javaScriptEnabled = true
        settings.blockNetworkLoads = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        addJavascriptInterface(Bridge(), "Yomitori")
    }

    /** What the page sends with yomitori() ([GrammarPage]), handled on the main thread */
    private inner class Bridge {
        @JavascriptInterface
        fun post(text: String) {
            runOnUiThread { if (!isDestroyed) handle(JSONObject(text)) }
        }
    }

    private fun handle(message: JSONObject) {
        when (message.optString("type")) {
            "known" -> {
                val ids = page.entries.firstOrNull { it.id == message.optString("id") }?.ids ?: return
                settings.knownGrammar = if (message.optBoolean("known")) settings.knownGrammar + ids else settings.knownGrammar - ids.toSet()
            }
            "level" -> state().edit().putString(LEVEL + ActiveLanguage.current.code, message.optString("level")).apply()
            "search" -> guide.evaluateJavascript(page.foundScript(message.optString("q")), null)
            "word" -> showWord(message.optString("text"), message.optInt("offset"))
        }
    }

    private fun showWord(text: String, offset: Int) {
        if (offset !in text.indices) return
        lookup.wordAt(text, offset) { word ->
            if (isDestroyed) return@wordAt
            lookup.lookUp(text, word?.first ?: offset) { outcome ->
                if (isDestroyed) return@lookUp
                when (outcome) {
                    is Lookup.Message -> Toast.makeText(this, outcome.text, Toast.LENGTH_SHORT).show()
                    is Lookup.Found -> {
                        lookup.show(outcome)
                        detail.visibility = View.VISIBLE
                    }
                }
            }
        }
    }

    /** Back from a word opened from a result to that, then to the guide, else as usual */
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (detail.visibility == View.VISIBLE) {
            if (lookup.back()) return
            detail.visibility = View.GONE
            // "Got it" is in the results too
            guide.evaluateJavascript(page.knownScript(settings.knownGrammar), null)
            return
        }
        @Suppress("DEPRECATION") super.onBackPressed()
    }

    override fun onResume() {
        super.onResume()
        profile.resume()
    }

    override fun onStop() {
        // Hidden: settings read meanwhile aren't this screen's
        profile.release()
        super.onStop()
    }

    override fun onDestroy() {
        lookup.close()
        guide.destroy()
        profile.release()
        super.onDestroy()
    }

    /** Where the guide was left, apart from the settings and their backup */
    private fun state() = getPreferences(MODE_PRIVATE)

    private fun css(color: Int) = String.format("#%06X", color and 0xFFFFFF)

    companion object {
        /** The level last shown, by language */
        private const val LEVEL = "level_"

        private val LEVEL_COLORS = listOf(R.color.look_tile_yellow, R.color.look_tile_teal, R.color.look_tile_peach, R.color.look_tile_sky, R.color.look_tile_plum)

        /** Whether there's a guide for [language] */
        fun has(language: Language) = Grammar.pointsOf(language).isNotEmpty()

        fun intent(context: Context): Intent = Intent(context, GrammarActivity::class.java)
    }
}
