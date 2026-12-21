package com.animeshuffle.app.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.text.SimpleDateFormat
import java.text.ParsePosition
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class ImportedTitle(
    val id: Long,
    val title: String,
    val format: String,
    val episodes: Int,
    val status: String,
    val addedAt: Long?,
)

object WatchlistBackup {
    private const val maxBytes = 5 * 1024 * 1024

    fun read(input: InputStream): List<ImportedTitle> {
        val bytes = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            require(bytes.size() + count <= maxBytes) { "Choose a JSON backup smaller than 5 MB." }
            bytes.write(buffer, 0, count)
        }
        val file = JSONObject(bytes.toString(Charsets.UTF_8.name()))
        val version = file.opt("version")
        require(file.opt("app") == "anime-shuffle" && version is Number && version.toDouble() == 1.0) {
            "Choose an Anime Shuffle version 1 JSON export."
        }
        if (file.has("exportedAt")) {
            val date = file.get("exportedAt")
            require(date is String && validExportDate(date)) { "The backup contains an invalid export date." }
        }
        val entries = file.getJSONArray("entries")
        require(entries.length() <= 10_000) { "The backup contains too many titles." }
        val now = System.currentTimeMillis()
        return (0 until entries.length()).map { index ->
            val entry = entries.getJSONObject(index)
            val anime = entry.getJSONObject("anime")
            val numericId = anime.get("id")
            require(numericId is Number && numericId.toDouble() == numericId.toLong().toDouble() &&
                numericId.toLong() in 1..10_000_000L) { "The backup contains an invalid anime ID." }
            val title = anime.get("title")
            require(title is String && title.isNotBlank()) { "The backup contains an invalid anime title." }
            if (anime.has("genres")) {
                val genres = anime.getJSONArray("genres")
                require((0 until genres.length()).all { genres.get(it) is String }) {
                    "The backup contains invalid genre data."
                }
            }
            ImportedTitle(
                id = numericId.toLong(),
                title = title.trim().take(200),
                format = anime.optString("format").take(30).uppercase(),
                episodes = anime.optInt("episodes").coerceAtLeast(0),
                status = anime.optString("status").take(40),
                addedAt = entry.optLong("addedAt").takeIf { it in 1..now },
            )
        }
    }

    private fun validExportDate(date: String): Boolean {
        return listOf("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", "yyyy-MM-dd'T'HH:mm:ssXXX").any { pattern ->
            val position = ParsePosition(0)
            val parser = SimpleDateFormat(pattern, Locale.US).apply { isLenient = false }
            parser.parse(date, position) != null && position.index == date.length
        }
    }

    fun export(rows: List<ReactionRow>): String {
        val entries = JSONArray()
        rows.filter { it.action == "watch" && it.animeId in 1..10_000_000L }.forEach { row ->
            entries.put(JSONObject()
                .put("anime", JSONObject().put("id", row.animeId).put("title", row.title)
                    .put("format", row.format.lowercase()).put("episodes", row.episodes).put("status", row.status))
                .put("addedAt", row.selectedAt))
        }
        val dateFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return JSONObject().put("app", "anime-shuffle").put("version", 1)
            .put("exportedAt", dateFormat.format(Date())).put("entries", entries).toString(2)
    }
}
