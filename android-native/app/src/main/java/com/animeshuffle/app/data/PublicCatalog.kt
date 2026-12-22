package com.animeshuffle.app.data

import com.animeshuffle.app.domain.AnimeSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder

class PublicCatalog(private val dao: LocalDao) {
    data class Page(val titles: List<AnimeSummary>, val nextOffset: Int?)

    suspend fun cached(): Page {
        val pages = dao.catalogPages()
        return Page(pages.flatMap { decode(it.payload) }.distinctBy { it.id },
            if (pages.isEmpty()) 0 else pages.last().nextOffset)
    }

    suspend fun load(offset: Int): Page = withContext(Dispatchers.IO) {
        val response = PublicMedia.get("/api/catalog?source=popular&offset=$offset")
        val next = if (response.isNull("nextOffset")) null else response.getInt("nextOffset")
        require(next == null || next in (offset + 1)..1_000_000) { "Invalid page cursor" }
        val normalized = JSONArray()
        val entries = response.getJSONArray("data")
        for (index in 0 until entries.length()) {
            val entry = entries.getJSONObject(index)
            if (safe(entry)) normalized.put(entry)
        }
        dao.cachePage(CatalogPage(offset, normalized.toString(), next))
        cached()
    }

    suspend fun detail(id: Long): AnimeSummary? = withContext(Dispatchers.IO) {
        require(id > 0)
        val entry = PublicMedia.get("/api/anime/$id")
        if (safe(entry)) decodeEntry(entry) else null
    }

    private fun safe(entry: JSONObject): Boolean {
        val genres = entry.optJSONArray("genres") ?: JSONArray()
        return entry.optLong("id") > 0 && entry.optString("title").isNotBlank() &&
            entry.optString("nsfw") == "white" && entry.optString("ageRating") !in setOf("g", "pg") &&
            (0 until genres.length()).none { genres.optString(it).equals("Kids", ignoreCase = true) } &&
            entry.optString("continuity") != "non_canon"
    }

    private fun decode(payload: String): List<AnimeSummary> {
        val array = JSONArray(payload)
        return (0 until array.length()).mapNotNull { index ->
            val entry = array.getJSONObject(index)
            if (safe(entry)) decodeEntry(entry) else null
        }
    }

    internal fun decodeEntry(entry: JSONObject): AnimeSummary {
        val genres = entry.optJSONArray("genres") ?: JSONArray()
        val prequels = entry.optJSONArray("prequels") ?: JSONArray()
        val tags = (0 until genres.length()).map { genres.optString(it) }
        val demographic = tags.filter { it.lowercase() in setOf("shounen", "shoujo", "seinen", "josei", "kids") }
        val image = PublicMedia.imageUrl(entry.optString("image"))
        val studios = entry.optJSONArray("studios") ?: JSONArray()
        return AnimeSummary(
            id = entry.getLong("id"),
            title = entry.optString("englishTitle").takeIf { it.isNotBlank() } ?: entry.getString("title"),
            originalTitle = entry.optString("title"),
            score = entry.optDouble("score", 0.0), rating = entry.optString("ageRating").uppercase(),
            minutes = entry.optInt("duration"),
            studios = (0 until studios.length()).joinToString(", ") { studios.optString(it) },
            format = entry.optString("format").uppercase(),
            episodes = entry.optInt("episodes"),
            status = entry.optString("status"),
            synopsis = entry.optString("synopsis"),
            coverRatio = .72f,
            image = image,
            year = entry.optInt("year"),
            genres = (tags - demographic.toSet()).joinToString(" · "),
            audience = demographic.joinToString(", ").ifBlank { "Not listed" },
            prequels = (0 until prequels.length()).map { prequels.optLong(it) }.filter { it > 0 },
        )
    }
}

internal object PublicMedia {
    fun get(path: String): JSONObject {
        val connection = URL("https://animeshuffle.com$path").openConnection() as HttpURLConnection
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 10_000
        connection.readTimeout = 15_000
        connection.setRequestProperty("Accept", "application/json")
        try {
            check(connection.responseCode == 200) { "Catalog request failed" }
            return JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        } finally {
            connection.disconnect()
        }
    }

    fun imageUrl(source: String): String? {
        val uri = runCatching { URI(source) }.getOrNull()
        return if (uri?.scheme == "https" && uri.host in setOf("cdn.myanimelist.net", "api-cdn.myanimelist.net") &&
            uri.path.startsWith("/images/anime/")) {
            "https://animeshuffle.com/api/image?url=" + URLEncoder.encode(source, "UTF-8")
        } else null
    }

    data class Link(val url: String, val label: String)

    suspend fun load(id: Long, trailers: Boolean): List<Link> = withContext(Dispatchers.IO) {
        require(id > 0)
        if (trailers) {
            val response = get("/api/trailer/$id")
            val items = response.optJSONArray("trailers") ?: JSONArray()
            val valid = Regex("[A-Za-z0-9_-]{11}")
            fun video(key: String, title: String): Link? = if (valid.matches(key))
                Link("https://www.youtube.com/watch?v=$key", title.ifBlank { "Preview" }) else null
            (0 until items.length()).mapNotNull {
                val item = items.optJSONObject(it) ?: return@mapNotNull null
                video(item.optString("videoId"), item.optString("title"))
            }.ifEmpty { listOfNotNull(video(response.optString("videoId"), "Preview")) }
        } else {
            val items = get("/api/pictures/$id").getJSONArray("pictures")
            (0 until items.length()).mapNotNull { i ->
                imageUrl(items.optJSONObject(i)?.optString("image").orEmpty())?.let { Link(it, "Image ${i + 1}") }
            }
        }
    }
}
