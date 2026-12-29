package com.koma.reader.engine

import android.content.Context
import android.content.SharedPreferences
import com.koma.reader.model.ReadingMode
import org.json.JSONObject

/**
 * Local-only SharedPreferences store for root folder URI, read chapters,
 * last-read page map, and default reading mode.
 */
class KomaPreferences(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var rootFolderUri: String?
        get() = prefs.getString(KEY_ROOT_URI, null)
        set(value) {
            prefs.edit().putString(KEY_ROOT_URI, value).apply()
        }

    var rootFolderName: String
        get() = prefs.getString(KEY_ROOT_NAME, "") ?: ""
        set(value) {
            prefs.edit().putString(KEY_ROOT_NAME, value).apply()
        }

    var defaultReadingMode: ReadingMode
        get() {
            val raw = prefs.getString(KEY_DEFAULT_MODE, ReadingMode.VERTICAL.name)
            return runCatching { ReadingMode.valueOf(raw ?: ReadingMode.VERTICAL.name) }
                .getOrDefault(ReadingMode.VERTICAL)
        }
        set(value) {
            prefs.edit().putString(KEY_DEFAULT_MODE, value.name).apply()
        }

    fun getReadChapterIds(): Set<String> {
        return prefs.getStringSet(KEY_READ_CHAPTERS, emptySet())?.toSet() ?: emptySet()
    }

    fun setReadChapterIds(ids: Set<String>) {
        prefs.edit().putStringSet(KEY_READ_CHAPTERS, ids.toSet()).apply()
    }

    fun getLastReadPageMap(): Map<String, Int> {
        val raw = prefs.getString(KEY_LAST_READ_PAGES, null) ?: return emptyMap()
        return try {
            val json = JSONObject(raw)
            val map = HashMap<String, Int>()
            val keys = json.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                map[key] = json.optInt(key, 0)
            }
            map
        } catch (_: Throwable) {
            emptyMap()
        }
    }

    fun saveLastReadPage(chapterId: String, pageIndex: Int) {
        val map = getLastReadPageMap().toMutableMap()
        map[chapterId] = pageIndex
        val json = JSONObject()
        for ((k, v) in map) {
            json.put(k, v)
        }
        prefs.edit().putString(KEY_LAST_READ_PAGES, json.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "koma_reader_prefs"
        private const val KEY_ROOT_URI = "root_folder_uri"
        private const val KEY_ROOT_NAME = "root_folder_name"
        private const val KEY_READ_CHAPTERS = "read_chapter_ids"
        private const val KEY_LAST_READ_PAGES = "last_read_page_map"
        private const val KEY_DEFAULT_MODE = "default_reading_mode"
    }
}
