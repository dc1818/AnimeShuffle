package com.animeshuffle.app.data

import androidx.room.withTransaction
import com.animeshuffle.app.domain.AnimeSummary
import com.animeshuffle.app.domain.ProfileKey
import com.animeshuffle.app.domain.Reaction
import java.util.UUID

class ReactionRepository(private val database: LocalDatabase) {
    private val dao = database.localDao()

    suspend fun guestProfile(): ProfileKey = database.withTransaction {
        val profile = dao.profile() ?: ProfileRow("guest:${UUID.randomUUID()}").also {
            dao.insertProfile(it)
        }
        ProfileKey(profile.profileKey)
    }

    fun observe(profile: ProfileKey) = dao.observeReactions(profile.value)

    suspend fun importWatchlist(profile: ProfileKey, entries: List<ImportedTitle>): Int = database.withTransaction {
        var imported = 0
        for (entry in entries.distinctBy { it.id }) {
            if (dao.reaction(profile.value, entry.id) != null) continue
            dao.upsert(ReactionRow(profile.value, entry.id, Reaction.Watch.wireValue,
                entry.addedAt ?: System.currentTimeMillis(), entry.title, entry.format, entry.episodes, entry.status))
            imported++
        }
        imported
    }

    suspend fun skipped(profile: ProfileKey): Set<Long> = database.withTransaction {
        val now = System.currentTimeMillis()
        dao.expireSkips(now)
        dao.skips(profile.value).filter { it.until <= now + 604800000L }.map { it.animeId }.toSet()
    }

    data class SkipReceipt(val applied: SkipRow, val previous: SkipRow?)

    suspend fun skip(profile: ProfileKey, animeId: Long): SkipReceipt = database.withTransaction {
        val previous = dao.skipFor(profile.value, animeId)
        val applied = SkipRow(profile.value, animeId, System.currentTimeMillis() + 604800000L)
        dao.skip(applied)
        SkipReceipt(applied, previous)
    }

    suspend fun undoSkip(receipt: SkipReceipt): Boolean = database.withTransaction {
        val applied = receipt.applied
        if (dao.skipFor(applied.profileKey, applied.animeId) != applied) return@withTransaction false
        if (receipt.previous == null) dao.removeSkip(applied.profileKey, applied.animeId)
        else dao.skip(receipt.previous)
        true
    }

    data class Receipt(val applied: ReactionRow, val previous: ReactionRow?)

    suspend fun react(profile: ProfileKey, anime: AnimeSummary, reaction: Reaction): Receipt =
        database.withTransaction {
            val previous = dao.reaction(profile.value, anime.id)
            val row = ReactionRow(
                profile.value, anime.id, reaction.wireValue, System.currentTimeMillis(),
                anime.title, anime.format, anime.episodes, anime.status,
            )
            dao.upsert(row)
            Receipt(row, previous)
        }

    suspend fun undo(receipt: Receipt): Boolean = database.withTransaction {
        val applied = receipt.applied
        if (dao.reaction(applied.profileKey, applied.animeId) != applied) return@withTransaction false
        if (receipt.previous == null) dao.delete(applied.profileKey, applied.animeId)
        else dao.upsert(receipt.previous)
        true
    }
}
