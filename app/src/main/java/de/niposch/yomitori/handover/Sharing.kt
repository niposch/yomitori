package de.niposch.yomitori.handover

import android.content.Context

/**
 * Whether Kikitori uses Yomitori's dictionaries, settings and Anki setup or manages its own; kept in
 * Kikitori alone, so that the two can't disagree. Until it's chosen, Yomitori's are used if it's there.
 */
object Sharing {
    private const val PREFS = "yomitori_sharing"
    private const val KEY_OWN = "own"
    private const val KEY_WANTED = "wanted"
    private const val KEY_MIRRORED = "mirrored"
    private const val AGAIN_MS = 24 * 60 * 60 * 1000L

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** True if shared, false if Kikitori manages its own; null if it wasn't chosen */
    fun chosen(context: Context): Boolean? = prefs(context).let { if (it.contains(KEY_OWN)) !it.getBoolean(KEY_OWN, false) else null }

    fun choose(context: Context, own: Boolean) = prefs(context).edit().putBoolean(KEY_OWN, own).apply()

    /** The downloads Yomitori had when its settings were last copied, to get again without it */
    fun wanted(context: Context): Set<String> = prefs(context).getStringSet(KEY_WANTED, null)?.toSet().orEmpty()

    /** Whether it's time to copy Yomitori's settings again ([HandOver.mirror]) */
    fun mirrorDue(context: Context) = System.currentTimeMillis() - prefs(context).getLong(KEY_MIRRORED, 0) !in 0 until AGAIN_MS

    internal fun mirrored(context: Context, starters: Collection<String>) =
        prefs(context).edit().putStringSet(KEY_WANTED, starters.toSet()).putLong(KEY_MIRRORED, System.currentTimeMillis()).apply()
}
