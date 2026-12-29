package de.niposch.yomitori.share

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import de.niposch.yomitori.DragList
import de.niposch.yomitori.R
import de.niposch.yomitori.dp
import de.niposch.yomitori.iconButton
import de.niposch.yomitori.language.ActiveLanguage
import de.niposch.yomitori.settings.profilePreferences
import de.niposch.yomitori.themeColorOf
import de.niposch.yomitori.translation.TargetLanguage
import de.niposch.yomitori.translation.TranslationSettings
import org.json.JSONArray

/**
 * The share targets: their list (in the "share" settings), sending text to one, and the dialogs to
 * edit them and the rest of the Share menu.
 */
object ShareTargets {
    const val PREFS = "share"

    fun load(context: Context): List<ShareTarget> = menu(context).filterNot { it.own }

    /** All that's in the Share menu, in its order: the targets, and its own two (Copy and Share…) */
    fun menu(context: Context): List<ShareTarget> = ShareTarget.menu(
        context.profilePreferences(PREFS).getString("targets", null)
            ?.let { runCatching { JSONArray(it).let { a -> List(a.length()) { i -> ShareTarget.fromJson(a.getJSONObject(i)) } } }.getOrNull() }
            ?: ShareTarget.DEFAULTS,
    )

    fun label(context: Context, target: ShareTarget): String = when (target.type) {
        ShareTarget.COPY.type -> context.getString(R.string.copy)
        ShareTarget.SHEET.type -> context.getString(R.string.share_sheet)
        else -> target.name
    }

    private fun save(context: Context, targets: List<ShareTarget>) {
        context.profilePreferences(PREFS).edit().putString("targets", JSONArray(targets.map { it.toJson() }).toString()).apply()
    }

    /** Sends [text] to [target]: opens its link, or hands it to its app. */
    fun send(activity: Activity, target: ShareTarget, text: String) {
        val code = TranslationSettings(activity).target
        val language = TargetLanguage.of(code).name
        val intent = when (target.type) {
            "app" -> appIntent(target.action, target.message(text, language)).setComponent(ComponentName.unflattenFromString(target.url))
            else -> Intent(Intent.ACTION_VIEW, Uri.parse(target.link(text, code, language)))
        }
        try {
            activity.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(activity, activity.getString(R.string.share_target_missing, target.name), Toast.LENGTH_LONG).show()
        } catch (e: RuntimeException) {
            Toast.makeText(activity, activity.getString(R.string.share_target_missing, target.name), Toast.LENGTH_LONG).show()
        }
    }

    /** The icon of the app that [target] is sent to or whose links it opens; null if that's the browser, or nothing here */
    fun appIcon(activity: Activity, target: ShareTarget): Drawable? = runCatching {
        val packages = activity.packageManager
        if (target.type == "app") return packages.getActivityIcon(ComponentName.unflattenFromString(target.url)!!)
        fun opens(link: String) = packages.resolveActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)).addCategory(Intent.CATEGORY_BROWSABLE), PackageManager.MATCH_DEFAULT_ONLY)
        val app = opens(target.link("a", "en", "English")) ?: return null
        val name = app.activityInfo.packageName
        // Any other page's too: a browser, or Android asking which
        if (name == "android" || name == opens("https://example.com/")?.activityInfo?.packageName) null else packages.getApplicationIcon(name)
    }.getOrNull()

    /** Android's share sheet for [text]. */
    fun shareSheet(activity: Activity, text: String) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        activity.startActivity(Intent.createChooser(send, null))
    }

    private fun appIntent(action: String, text: String): Intent = when (action) {
        Intent.ACTION_PROCESS_TEXT -> Intent(action).setType("text/plain")
            .putExtra(Intent.EXTRA_PROCESS_TEXT, text)
            .putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)
        else -> Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    }

    /** Edits the Share menu in a dialog: which text it starts with, and its places; [onChanged] after each change, [onDone] once it's closed. */
    fun edit(activity: Activity, onChanged: () -> Unit = {}, onDone: () -> Unit = {}) {
        lateinit var render: () -> Unit
        fun change(menu: List<ShareTarget>) {
            save(activity, menu)
            onChanged()
            render()
        }
        val list = DragList(activity) { from, to -> change(menu(activity).toMutableList().apply { add(to, removeAt(from)) }) }
        render = {
            list.removeAllViews()
            menu(activity).forEachIndexed { i, target ->
                val row = LinearLayout(activity).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = activity.dp(56f)
                }
                row.addView(ShareMenu.icon(activity, target), LinearLayout.LayoutParams(activity.dp(28f), activity.dp(28f)).apply { marginEnd = activity.dp(14f) })
                row.addView(LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_VERTICAL
                    addView(TextView(activity).apply {
                        text = label(activity, target)
                        textSize = 16f
                        setTextColor(activity.themeColorOf(android.R.attr.textColorPrimary))
                    })
                    // What it's asked, which a tap changes
                    if (!target.own && target.template != ShareTarget.TEXT) addView(TextView(activity).apply {
                        text = target.template.replace(Regex("\\s+"), " ")
                        textSize = 13f
                        maxLines = 2
                        ellipsize = TextUtils.TruncateAt.END
                    })
                    if (!target.own) setOnClickListener { ask(activity, target) { changed -> change(menu(activity).toMutableList().apply { set(i, changed) }) } }
                }, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
                if (!target.own) {
                    row.addView(activity.iconButton(R.drawable.ic_edit, R.string.share_change) { ask(activity, target) { changed -> change(menu(activity).toMutableList().apply { set(i, changed) }) } }.apply {
                        imageTintList = ColorStateList.valueOf(activity.themeColorOf(android.R.attr.textColorPrimary))
                    })
                    row.addView(activity.iconButton(R.drawable.ic_cross, R.string.remove) { change(menu(activity).toMutableList().apply { removeAt(i) }) })
                }
                list.addRow(row)
            }
        }
        render()
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(activity.dp(24f), activity.dp(8f), activity.dp(12f), 0)
            addView(label(activity, R.string.share_start))
            val starts = ShareMenu.Start.entries
            addView(ShareMenu.chips(activity, starts.map { activity.getString(it.label) }, starts.indexOf(ShareMenu.start(activity))) {
                ShareMenu.setStart(activity, starts[it])
                onChanged()
            }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = activity.dp(16f) })
            addView(label(activity, R.string.share_places))
            addView(list, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(Button(activity, null, android.R.attr.borderlessButtonStyle).apply {
                setText(R.string.share_add_target)
                setOnClickListener { add(activity) { change(menu(activity) + it) } }
            }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        }
        AlertDialog.Builder(activity)
            .setTitle(R.string.share_menu)
            .setView(ScrollView(activity).apply { addView(content) })
            .setPositiveButton(R.string.done, null)
            .setOnDismissListener { onDone() }
            .show()
    }

    /** Asks for changes to [target], one of the menu's; [onDone] once that's closed, changed or not */
    fun change(activity: Activity, target: ShareTarget, onDone: () -> Unit) = ask(activity, target, onDone) { changed ->
        save(activity, menu(activity).toMutableList().apply { indexOf(target).takeIf { it >= 0 }?.let { set(it, changed) } })
    }

    /** What a field or a list is */
    private fun label(activity: Activity, text: Int) = TextView(activity).apply {
        setText(text)
        textSize = 13f
        setPadding(0, activity.dp(8f), 0, activity.dp(4f))
    }

    /** Picks a preset, an app, or a new URL. */
    private fun add(activity: Activity, onAdded: (ShareTarget) -> Unit) {
        // AIs with their app here go to that, those without one to their page; Jisho has only Japanese
        val installed = apps(activity).mapNotNull { app -> ShareTarget.aiService(app.name, app.url)?.let { app.copy(name = it) } }.distinctBy { it.name }
        val presets = installed + ShareTarget.PRESETS.filter { preset ->
            installed.none { it.name == preset.name } && (preset.name != "Jisho" || ActiveLanguage.current.isJapanese)
        }
        val labels = presets.map { it.name } + activity.getString(R.string.share_add_app) + activity.getString(R.string.share_add_url)
        AlertDialog.Builder(activity)
            .setTitle(R.string.share_add_target)
            .setItems(labels.toTypedArray()) { _, which ->
                when (which) {
                    in presets.indices -> onAdded(presets[which])
                    presets.size -> pickApp(activity) { ask(activity, it, onDone = onAdded) }
                    else -> ask(activity, ShareTarget("url", "", "https://example.com/?q={text}"), onDone = onAdded)
                }
            }
            .show()
    }

    /** The apps that take shared text or selected text ("process text"), to send to one directly; an AI's with a prompt */
    private fun apps(activity: Activity): List<ShareTarget> {
        val apps = LinkedHashMap<ComponentName, Pair<String, String>>()
        for (action in listOf(Intent.ACTION_SEND, Intent.ACTION_PROCESS_TEXT)) {
            for (info in query(activity, appIntent(action, ""))) {
                val component = ComponentName(info.activityInfo.packageName, info.activityInfo.name)
                if (component.packageName == activity.packageName || component in apps) continue
                val label = info.loadLabel(activity.packageManager).toString()
                val app = info.activityInfo.applicationInfo.loadLabel(activity.packageManager).toString()
                apps[component] = action to if (label == app) app else "$app · $label"
            }
        }
        return apps.map { (component, choice) ->
            val address = component.flattenToString()
            ShareTarget("app", choice.second, address, ShareTarget.promptFor(choice.second, address), choice.first)
        }
    }

    private fun pickApp(activity: Activity, onPicked: (ShareTarget) -> Unit) {
        val apps = apps(activity).sortedBy { it.name.lowercase() }
        AlertDialog.Builder(activity)
            .setTitle(R.string.share_add_app)
            .setItems(apps.map { it.name }.toTypedArray()) { _, which -> onPicked(apps[which]) }
            .show()
    }

    /** Asks for a target's name, what to send and its link (not for apps); [onClosed] once it's closed, after [onDone] if it was changed */
    private fun ask(activity: Activity, current: ShareTarget, onClosed: () -> Unit = {}, onDone: (ShareTarget) -> Unit) {
        val form = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(activity.dp(24f), activity.dp(4f), activity.dp(24f), 0)
        }
        fun field(label: Int, value: String, type: Int = InputType.TYPE_CLASS_TEXT): EditText {
            val field = EditText(activity).apply {
                id = View.generateViewId()
                inputType = type
                setText(value)
            }
            form.addView(label(activity, label).apply { labelFor = field.id })
            form.addView(field, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            return field
        }
        val link = current.type == "url"
        val new = current.name.isEmpty()
        val name = if (new) field(R.string.share_name, "") else null
        val template = field(
            if (current.template == ShareTarget.TEXT) R.string.share_what else R.string.share_prompt, current.template,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES,
        ).apply {
            minLines = 3
            maxLines = 8
            gravity = Gravity.TOP
        }
        form.addView(TextView(activity).apply {
            setText(R.string.share_what_help)
            textSize = 13f
        })
        val renamed = name ?: field(R.string.share_name, current.name)
        val url = if (link) field(R.string.share_the_link, current.url, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI) else null
        if (link) form.addView(TextView(activity).apply {
            setText(R.string.share_link_help)
            textSize = 13f
        })
        AlertDialog.Builder(activity)
            .setTitle(current.name.ifEmpty { activity.getString(R.string.share_add_url) })
            .setView(ScrollView(activity).apply { addView(form) })
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val to = url?.text?.toString()?.trim() ?: current.url
                val target = current.copy(
                    name = renamed.text.toString().trim().ifEmpty { current.name.ifEmpty { to } },
                    url = to,
                    template = template.text.toString().ifBlank { ShareTarget.TEXT },
                )
                if (target.name.isNotEmpty() && target.url.isNotEmpty()) onDone(target)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .apply { current.original?.let { original -> setNeutralButton(R.string.share_reset) { _, _ -> onDone(original) } } }
            .setOnDismissListener { onClosed() }
            .show()
    }

    private fun query(activity: Activity, intent: Intent) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        activity.packageManager.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
    } else {
        @Suppress("DEPRECATION")
        activity.packageManager.queryIntentActivities(intent, 0)
    }
}
