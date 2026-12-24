package de.niposch.yomitori.downloads

import android.database.sqlite.SQLiteDatabase
import de.niposch.yomitori.dictionary.StarterDictionaries.Format
import de.niposch.yomitori.dictionary.StarterDictionaries.Starter
import de.niposch.yomitori.dictionary.WordLists
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Turns a downloaded word list into the dictionary that's imported ([WordLists]) */
object WordListFiles {
    /** The dictionary to import for [starter], whose download is [file]: that itself, or one made of it, which replaces it */
    fun dictionary(starter: Starter, file: File): File {
        if (starter.format == Format.YOMITAN) return file
        val zip = File(file.path + ".zip")
        val index = WordLists.index(starter, SimpleDateFormat("yyyy.MM.dd", Locale.ROOT).format(Date()))
        try {
            when (starter.format) {
                Format.CEDICT -> file.bufferedReader().useLines { WordLists.write(zip, index, WordLists.cedict(it)) }
                else -> SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS).use { db ->
                    db.rawQuery("SELECT written_rep, trans_list, score, importance FROM translation WHERE score >= ${WordLists.WIKDICT_SCORE} ORDER BY written_rep", null).use { c ->
                        val rows = generateSequence { if (c.moveToNext()) WordLists.Row(c.getString(0).orEmpty(), c.getString(1).orEmpty(), c.getDouble(2), c.getDouble(3)) else null }
                        WordLists.write(zip, index, WordLists.wikdict(rows, starter.into!!))
                    }
                }
            }
        } catch (e: Exception) {
            zip.delete()
            throw e
        } finally {
            file.delete()
        }
        return zip
    }
}
