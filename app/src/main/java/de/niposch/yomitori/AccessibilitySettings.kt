package de.niposch.yomitori

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.util.Log

/**
 * The way to the switch of Yomitori's accessibility service, as far as the phone lets an app go: its
 * page itself, else the list it's in, else the accessibility settings.
 *
 * Which of them there are is only known by trying. Android's own Settings keep the service's page to
 * the system (`OPEN_ACCESSIBILITY_DETAILS_SETTINGS`), but a phone maker's may not.
 */
object AccessibilitySettings {

    fun open(activity: Activity): Boolean = pages(activity).any { page ->
        try {
            activity.startActivity(page)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (e: SecurityException) {
            // The page is there, but not for apps
            Log.i(TAG, "${page.action}: ${e.message}")
            false
        }
    }

    /** The closest to the switch first */
    private fun pages(context: Context): List<Intent> {
        val service = ComponentName(context, YomitoriAccessibilityService::class.java).flattenToString()
        return listOf(DETAILS, OPLUS_DOWNLOADED, SAMSUNG_INSTALLED, Settings.ACTION_ACCESSIBILITY_SETTINGS).map { action ->
            Intent(action)
                .putExtra(Intent.EXTRA_COMPONENT_NAME, service)
                // Settings scroll to this entry of a list, and mark it
                .putExtra(KEY_ENTRY, service)
                .putExtra(KEY_ARGUMENTS, Bundle().apply { putString(KEY_ENTRY, service) })
        }
    }

    private const val TAG = "AccessibilitySettings"

    /** The service's own page, with the switch: `Settings.ACTION_ACCESSIBILITY_DETAILS_SETTINGS`, which the SDK hides */
    private const val DETAILS = "android.settings.ACCESSIBILITY_DETAILS_SETTINGS"

    /** "Downloaded apps" on realme, OPPO and OnePlus, for apps with `oplus.permission.settings.LAUNCH_FOR_EXPORT` (any that asks, see the manifest) */
    private const val OPLUS_DOWNLOADED = "oplus.intent.action.settings.ACCESSIBILITY_DOWNLOAD"

    /** "Installed apps" on Samsung's */
    private const val SAMSUNG_INSTALLED = "com.samsung.accessibility.installed_service"

    private const val KEY_ENTRY = ":settings:fragment_args_key"
    private const val KEY_ARGUMENTS = ":settings:show_fragment_args"
}
