package de.niposch.yomitori.marks

import android.content.Context
import de.niposch.yomitori.anki.AnkiSettings
import de.niposch.yomitori.settings.activeProfile
import de.niposch.yomitori.settings.preferences

fun MarkSettings(context: Context, profile: Int = context.activeProfile()) = MarkSettings(context.preferences("marks", profile), AnkiSettings(context, profile))
