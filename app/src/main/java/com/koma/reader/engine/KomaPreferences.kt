package com.koma.reader.engine

import android.content.Context
import android.content.SharedPreferences
import com.koma.reader.model.ReadingMode
import org.json.JSONObject

/**
 * Local-only SharedPreferences store for root folder URI, read chapters,
 * last-read page map, default reading mode, auto-fetch covers toggle, and
 * online cover negative-cache cooldown timestamps.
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

    var autoFetchCovers: Boolean
        get() = prefs.getBoolean(KEY_AUTO_FETCH_COVERS, true)
        set(value) {
            prefs.edit().putBoolean(KEY_AUTO_FETCH_COVERS, value).apply()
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

    fun getCoverNegativeCache(): Map<String, Long> {
        val raw = prefs.getString(KEY_COVER_NEGATIVE_CACHE, null) ?: return emptyMap()
        return try {
            val json = JSONObject(raw)
            val map = HashMap<String, Long>()
            val keys = json.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                map[key] = json.optLong(key, 0L)
            }
            map
        } catch (_: Throwable) {
            emptyMap()
        }
    }

    fun isInCoverNegativeCooldown(seriesId: String, nowMillis: Long = System.currentTimeMillis()): Boolean {
        val failedAt = getCoverNegativeCache()[seriesId] ?: return false
        return (nowMillis - failedAt) < COVER_NEGATIVE_COOLDOWN_MS
    }

    fun markCoverFetchFailed(seriesId: String, nowMillis: Long = System.currentTimeMillis()) {
        val map = getCoverNegativeCache().toMutableMap()
        map[seriesId] = nowMillis
        val json = JSONObject()
        for ((k, v) in map) {
            json.put(k, v)
        }
        prefs.edit().putString(KEY_COVER_NEGATIVE_CACHE, json.toString()).apply()
    }

    fun clearCoverNegativeCacheFor(seriesId: String) {
        val map = getCoverNegativeCache().toMutableMap()
        if (map.remove(seriesId) != null) {
            val json = JSONObject()
            for ((k, v) in map) {
                json.put(k, v)
            }
            prefs.edit().putString(KEY_COVER_NEGATIVE_CACHE, json.toString()).apply()
        }
    }

    fun clearCoverNegativeCache() {
        prefs.edit().remove(KEY_COVER_NEGATIVE_CACHE).apply()
    }

    companion object {
        private const val PREFS_NAME = "koma_reader_prefs"
        private const val KEY_ROOT_URI = "root_folder_uri"
        private const val KEY_ROOT_NAME = "root_folder_name"
        private const val KEY_READ_CHAPTERS = "read_chapter_ids"
        private const val KEY_LAST_READ_PAGES = "last_read_page_map"
        private const val KEY_DEFAULT_MODE = "default_reading_mode"
        private const val KEY_AUTO_FETCH_COVERS = "auto_fetch_covers"
        private const val KEY_COVER_NEGATIVE_CACHE = "cover_negative_cache"
        private const val COVER_NEGATIVE_COOLDOWN_MS = 6L * 60L * 60L * 1000L // 6 hours
    }
}
