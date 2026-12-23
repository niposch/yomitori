package de.niposch.yomitori

/**
 * Which versions of the lookup intent (docs/lookup-intent.md) Yomitori understands: [oldest] to
 * [newest]. Another app says in the intent which one it's written in.
 */
class LookUpVersion(private val oldest: Int, private val newest: Int) {
    enum class Fit { UNDERSTOOD, SENDER_TOO_OLD, YOMITORI_TOO_OLD }

    fun fit(sent: Int): Fit = when {
        sent > newest -> Fit.YOMITORI_TOO_OLD
        sent < oldest -> Fit.SENDER_TOO_OLD
        else -> Fit.UNDERSTOOD
    }
}
