package de.niposch.yomitori.settings

import android.content.Context
import de.niposch.yomitori.LookupActivity

fun KeepOpenSettings(context: Context, profile: Int = context.activeProfile()) = KeepOpenSettings(context.preferences(LookupActivity.PREFS, profile))
