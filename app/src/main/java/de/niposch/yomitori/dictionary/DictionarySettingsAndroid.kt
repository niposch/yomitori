package de.niposch.yomitori.dictionary

import android.content.Context
import de.niposch.yomitori.settings.activeProfile
import de.niposch.yomitori.settings.preferences

fun DictionarySettings(context: Context, profile: Int = context.activeProfile()) = DictionarySettings(context.preferences("dictionaries", profile))

fun FoundUpdates(context: Context) = FoundUpdates(context.preferences("dictionary_updates"))
