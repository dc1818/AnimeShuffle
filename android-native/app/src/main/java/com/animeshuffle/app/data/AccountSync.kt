package com.animeshuffle.app.data

import androidx.room.withTransaction
import com.animeshuffle.app.domain.AnimeSummary
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject

data class MalLibrary(
    val name: String = "",
    val statuses: Map<Long,String> = emptyMap(),
    val plans: List<ReactionRow> = emptyList(),
    val titles: List<AnimeSummary> = emptyList()
)

internal class AccountSync(private val db: LocalDatabase, private val api: CloudClient) {
    private val dao = db.localDao()
    private val catalog = PublicCatalog(dao)
    private fun decode(key: String, anime: JSONObject, action: String, date: Long): ReactionRow =
        ReactionRow(key,anime.getLong("id"),action,date,
            anime.optString("englishTitle").takeUnless { it.isBlank() || it=="null" } ?: anime.getString("title"),
            anime.optString("format").uppercase(),anime.optInt("episodes"),anime.optString("status"))

    private fun encode(row: ReactionRow, detail: AnimeSummary?): JSONObject {
        val anime = JSONObject().put("id",row.animeId).put("title",detail?.originalTitle?.ifBlank { null } ?: row.title)
            .put("format",row.format.lowercase()).put("episodes",row.episodes).put("status",row.status)
        if (detail!=null) {
            anime.put("englishTitle",detail.title).put("year",detail.year).put("duration",detail.minutes)
                .put("genres",JSONArray(detail.genres.split(" · ").filter(String::isNotBlank)))
            detail.image?.substringAfter("/api/image?url=", "")?.takeIf(String::isNotEmpty)?.let {
                anime.put("image",java.net.URLDecoder.decode(it,"UTF-8"))
            }
        }
        return JSONObject().put("anime",anime).put("action",row.action).put("at",row.selectedAt)
    }

    // Stamp checks keep concurrent offline edits pending even if their previous version just synced.
    suspend fun reconcile(key: String, titles: List<AnimeSummary>): JSONObject {
        require(key.startsWith("account:"))
        val catalog = titles.associateBy { it.id }
        var conflicts = 0
        var remote = api.request("/api/account/state")
        var revision = remote.getLong("revision")
        var wrote = false
        while (true) {
            val changes = db.withTransaction {
                dao.pending(key).map { it to dao.reaction(key,it.animeId) }
            }
            if(changes.isEmpty()) {
                if (wrote) {
                    remote = api.request("/api/account/state")
                    revision = remote.getLong("revision")
                    wrote = false
                }
                val reactions = remote.getJSONObject("reactions")
                val rows = reactions.keys().asSequence().map { id ->
                    val r = reactions.getJSONObject(id)
                    decode(key,r.getJSONObject("anime"),r.getString("action"),r.optLong("at"))
                }.toList()
                val finished = db.withTransaction {
                    if(dao.pending(key).isNotEmpty()) false else {
                        dao.clearRows(key)
                        dao.replaceRows(rows)
                        true
                    }
                }
                if(finished) return remote
                continue
            }
            val batch = JSONArray()
            changes.forEach { (edit,row) ->
                batch.put(JSONObject().put("id",edit.animeId)
                    .put("reaction",row?.let { encode(it,catalog[it.animeId]) } ?: JSONObject.NULL))
            }
            try {
                val result = api.request("/api/account/state",JSONObject().put("revision",revision).put("changes",batch))
                revision = result.getLong("revision")
                wrote = true
                conflicts = 0
                db.withTransaction {
                    changes.forEach { (edit,_) -> dao.acknowledge(key,edit.animeId,edit.stamp) }
                }
            } catch(error: AccountError) {
                if(error.status!=409 || ++conflicts>3) throw error
                remote = api.request("/api/account/state")
                revision = remote.getLong("revision")
            }
        }
    }

    fun readList(key: String): MalLibrary {
        val name = api.request("/api/profile").getString("name")
        val statuses = mutableMapOf<Long,String>()
        val plans = mutableListOf<ReactionRow>()
        val titles = mutableListOf<AnimeSummary>()
        var offset = 0
        while(true) {
            val page = api.request("/api/list?offset=$offset")
            val entries = page.getJSONArray("data")
            for(i in 0 until entries.length()) {
                val anime = entries.getJSONObject(i)
                val status = anime.getJSONObject("listStatus").getString("status")
                statuses[anime.getLong("id")] = status
                if(status=="plan_to_watch") {
                    plans.add(decode(key,anime,"watch",0))
                    titles.add(catalog.decodeEntry(anime))
                }
            }
            if(page.isNull("nextOffset")) break
            val next = page.getInt("nextOffset")
            require(next>offset && next<=100000)
            offset = next
        }
        return MalLibrary(name,statuses,plans.distinctBy { it.animeId },titles)
    }

    suspend fun sendPlans(key: String, library: MalLibrary, ids: Set<Long>): Int {
        var added=0
        val rows = dao.observeReactions(key).first()
        for(row in rows) {
            if(row.action!="watch" || row.animeId !in ids || row.animeId in library.statuses) continue
            val result=api.request("/api/plan", JSONObject().put("id",row.animeId))
            if(result.optBoolean("added")) added++
        }
        return added
    }
}
