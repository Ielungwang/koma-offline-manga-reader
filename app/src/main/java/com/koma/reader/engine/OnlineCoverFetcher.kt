package com.koma.reader.engine

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * Lightweight, zero-dependency online cover thumbnail lookup using standard HttpURLConnection + org.json.
 * Provider order (stops at first valid hit):
 * 1. AniList GraphQL
 * 2. MangaDex API
 * 3. Jikan / MyAnimeList API
 */
object OnlineCoverFetcher {

    private const val USER_AGENT = "KomaOfflineReader/1.0"
    private const val CONNECT_TIMEOUT_MS = 8_000
    private const val READ_TIMEOUT_MS = 10_000
    private const val MAX_COVER_BYTES = 5 * 1024 * 1024 // 5 MB safety cap
    private const val MAX_REDIRECTS = 4

    private val BRACKET_TAG_REGEX = Regex("\\[[^\\]]*\\]|\\([^\\)]*\\)")
    private val WHITESPACE_REGEX = Regex("\\s+")

    /**
     * Strips common folder naming noise like `(EN)`, `[Official]`, `[Colored]`,
     * converts underscores to spaces, and collapses whitespace.
     */
    fun cleanTitleForSearch(rawTitle: String): String {
        val withoutTags = BRACKET_TAG_REGEX.replace(rawTitle, " ")
        val normalized = withoutTags
            .replace('_', ' ')
            .replace(WHITESPACE_REGEX, " ")
            .trim()
        return normalized.ifBlank { rawTitle.replace('_', ' ').replace(WHITESPACE_REGEX, " ").trim() }
    }

    /**
     * Searches AniList -> MangaDex -> Jikan for a cover thumbnail URL and downloads its bytes.
     * Returns null safely if offline, rate-limited, or no match is found.
     */
    fun fetchCoverBytesForTitle(rawTitle: String): ByteArray? {
        val cleaned = cleanTitleForSearch(rawTitle)
        if (cleaned.isBlank()) return null

        val providers = listOf(
            { searchAniList(cleaned) },
            { searchMangaDex(cleaned) },
            { searchJikan(cleaned) }
        )

        for (search in providers) {
            val url = search() ?: continue
            val bytes = downloadCoverBytes(url)
            if (bytes != null && bytes.isNotEmpty()) {
                return bytes
            }
        }
        return null
    }

    private fun searchAniList(cleanedTitle: String): String? {
        return try {
            val query = "query (\$search: String) { Media(search: \$search, type: MANGA, sort: SEARCH_MATCH) { coverImage { extraLarge large } } }"
            val payload = JSONObject().apply {
                put("query", query)
                put("variables", JSONObject().apply { put("search", cleanedTitle) })
            }.toString()

            val response = postJson("https://graphql.anilist.co", payload) ?: return null
            parseAniListCoverUrl(response)
        } catch (_: Throwable) {
            null
        }
    }

    private fun searchMangaDex(cleanedTitle: String): String? {
        return try {
            val encoded = URLEncoder.encode(cleanedTitle, StandardCharsets.UTF_8.name())
            val url = "https://api.mangadex.org/manga?title=$encoded&limit=1&includes[]=cover_art"
            val response = getJson(url) ?: return null
            parseMangaDexCoverUrl(response)
        } catch (_: Throwable) {
            null
        }
    }

    private fun searchJikan(cleanedTitle: String): String? {
        return try {
            val encoded = URLEncoder.encode(cleanedTitle, StandardCharsets.UTF_8.name())
            val url = "https://api.jikan.moe/v4/manga?q=$encoded&limit=1"
            val response = getJson(url) ?: return null
            parseJikanCoverUrl(response)
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Pure JSON parser for AniList GraphQL response.
     * Reads data.Media.coverImage.extraLarge, falling back to large.
     */
    fun parseAniListCoverUrl(json: String): String? {
        return try {
            val root = JSONObject(json)
            val coverImage = root
                .optJSONObject("data")
                ?.optJSONObject("Media")
                ?.optJSONObject("coverImage")
                ?: return null
            val extraLarge = coverImage.optString("extraLarge", "").trim()
            if (extraLarge.isNotEmpty() && extraLarge != "null") return extraLarge
            val large = coverImage.optString("large", "").trim()
            if (large.isNotEmpty() && large != "null") large else null
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Pure JSON parser for MangaDex manga search response.
     * Extracts data[0].id + cover_art relationship attributes.fileName ->
     * https://uploads.mangadex.org/covers/{mangaId}/{fileName}.512.jpg
     */
    fun parseMangaDexCoverUrl(json: String): String? {
        return try {
            val root = JSONObject(json)
            val data = root.optJSONArray("data") ?: return null
            if (data.length() == 0) return null
            val first = data.optJSONObject(0) ?: return null
            val mangaId = first.optString("id", "").trim()
            if (mangaId.isEmpty() || mangaId == "null") return null

            val relationships = first.optJSONArray("relationships") ?: return null
            for (i in 0 until relationships.length()) {
                val rel = relationships.optJSONObject(i) ?: continue
                if (rel.optString("type", "") == "cover_art") {
                    val fileName = rel.optJSONObject("attributes")
                        ?.optString("fileName", "")
                        ?.trim()
                        .orEmpty()
                    if (fileName.isNotEmpty() && fileName != "null") {
                        return "https://uploads.mangadex.org/covers/$mangaId/$fileName.512.jpg"
                    }
                }
            }
            null
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Pure JSON parser for Jikan v4 manga search response.
     * Reads data[0].images.jpg.large_image_url, falling back to image_url.
     */
    fun parseJikanCoverUrl(json: String): String? {
        return try {
            val root = JSONObject(json)
            val data = root.optJSONArray("data") ?: return null
            if (data.length() == 0) return null
            val jpg = data.optJSONObject(0)
                ?.optJSONObject("images")
                ?.optJSONObject("jpg")
                ?: return null
            val large = jpg.optString("large_image_url", "").trim()
            if (large.isNotEmpty() && large != "null") return large
            val normal = jpg.optString("image_url", "").trim()
            if (normal.isNotEmpty() && normal != "null") normal else null
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Downloads image bytes from [imageUrl] with timeouts, redirect handling,
     * User-Agent header, and a 5 MB safety cap.
     */
    fun downloadCoverBytes(imageUrl: String): ByteArray? {
        var currentUrl = imageUrl
        repeat(MAX_REDIRECTS + 1) {
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", USER_AGENT)
                    setRequestProperty("Accept", "image/*")
                }

                val code = conn.responseCode
                if (code in 300..399) {
                    val location = conn.getHeaderField("Location")?.trim()
                    conn.disconnect()
                    if (location.isNullOrEmpty()) return null
                    currentUrl = URL(URL(currentUrl), location).toString()
                    return@repeat
                }
                if (code !in 200..299) return null

                val contentLength = conn.contentLengthLong
                if (contentLength > MAX_COVER_BYTES) return null

                conn.inputStream.use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(16 * 1024)
                    var total = 0
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        total += read
                        if (total > MAX_COVER_BYTES) return null
                        out.write(buf, 0, read)
                    }
                    val bytes = out.toByteArray()
                    return if (bytes.isNotEmpty()) bytes else null
                }
            } catch (_: Throwable) {
                return null
            } finally {
                conn?.disconnect()
            }
        }
        return null
    }

    private fun getJson(urlString: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "application/json")
            }
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
        } catch (_: Throwable) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun postJson(urlString: String, jsonBody: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                doOutput = true
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
            }
            OutputStreamWriter(conn.outputStream, StandardCharsets.UTF_8).use { writer ->
                writer.write(jsonBody)
            }
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
        } catch (_: Throwable) {
            null
        } finally {
            conn?.disconnect()
        }
    }
}
