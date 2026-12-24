package de.niposch.yomitori.marks

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.BaseAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import de.niposch.yomitori.R
import de.niposch.yomitori.SearchActivity
import de.niposch.yomitori.dp
import de.niposch.yomitori.keepColumn
import de.niposch.yomitori.settings.Profiles
import de.niposch.yomitori.themeColorOf
import kotlin.concurrent.thread

/** The words of a line on the Anki page ([knownWordsView]), each with how well it's known; tapping one searches it */
class KnownWordsActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        actionBar?.setDisplayHomeAsUpEnabled(true)
        val group = WordGroup.valueOf(intent.getStringExtra(EXTRA_GROUP)!!)
        setTitle(group.title)
        val list = ListView(this).apply {
            fitsSystemWindows = true
            clipToPadding = false
            divider = null
            isFastScrollEnabled = true
            keepColumn()
        }
        setContentView(list)
        val profile = Profiles(this).edited
        thread(name = "yomitori-known-words") {
            val words = KnownWords.breakdown(this, profile)?.let(group.words).orEmpty()
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                list.adapter = Words(words)
                list.setOnItemClickListener { _, _, i, _ ->
                    startActivity(Intent(this, SearchActivity::class.java).putExtra(SearchActivity.EXTRA_QUERY, words[i].word))
                }
            }
        }
    }

    override fun onNavigateUp(): Boolean {
        finish()
        return true
    }

    /** A word at the left, its dots at the right as in a result's Anki tag */
    private class Words(private val words: List<KnownBreakdown.Word>) : BaseAdapter() {
        override fun getCount() = words.size
        override fun getItem(position: Int) = words[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, old: View?, parent: ViewGroup): View {
            val context = parent.context
            val row = old as? LinearLayout ?: LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(context.dp(24f), context.dp(10f), context.dp(24f), context.dp(10f))
                addView(TextView(context).apply {
                    textSize = 20f
                    setTextColor(context.themeColorOf(android.R.attr.textColorPrimary))
                }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                addView(TextView(context).apply { textSize = 13f }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = context.dp(12f) })
            }
            val word = words[position]
            (row.getChildAt(0) as TextView).text = word.word
            (row.getChildAt(1) as TextView).apply {
                val level = word.memory?.level
                val count = NoteMemory.LEVEL_DAYS.size
                text = if (level == null) "" else "●".repeat(level + 1) + "○".repeat(count - level - 1)
                contentDescription = level?.let { context.getString(R.string.known_level, it + 1, count) }
            }
            return row
        }
    }

    companion object {
        private const val EXTRA_GROUP = "group"

        fun open(context: Context, group: WordGroup) = context.startActivity(Intent(context, KnownWordsActivity::class.java).putExtra(EXTRA_GROUP, group.name))
    }
}
