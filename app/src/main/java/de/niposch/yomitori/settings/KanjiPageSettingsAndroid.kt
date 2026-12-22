package de.niposch.yomitori.settings

import android.content.Context

fun KanjiPageSettings(context: Context, profile: Int = context.activeProfile()) = KanjiPageSettings(context.preferences("kanji", profile))
