package com.animeshuffle.app

import android.content.Context
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.animeshuffle.app.data.LocalDatabase
import com.animeshuffle.app.data.ReactionRepository
import com.animeshuffle.app.data.WatchlistBackup
import com.animeshuffle.app.domain.AnimeSummary
import com.animeshuffle.app.domain.Reaction
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LocalPersistenceTest {
    @Test
    fun saveUndoAndReopen() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "persistence-test.db"
        context.deleteDatabase(name)
        fun open(context: Context) = Room.databaseBuilder(context, LocalDatabase::class.java, name).build()
        val anime = AnimeSummary(42L, "Sample", "TV", 12, "finished_airing", "", .72f)
        var database = open(context)
        try {
            var repository = ReactionRepository(database)
            val guest = repository.guestProfile()
            val receipt = repository.react(guest, anime, Reaction.Watch)
            assertEquals("watch", repository.observe(guest).first().single().action)
            assertTrue(repository.undo(receipt))
            assertTrue(repository.observe(guest).first().isEmpty())
            val skip = repository.skip(guest, anime.id)
            assertTrue(anime.id in repository.skipped(guest))
            assertTrue(repository.undoSkip(skip))
            assertTrue(repository.skipped(guest).isEmpty())
            repository.react(guest, anime, Reaction.Watch)
            val backup = WatchlistBackup.export(repository.observe(guest).first())
            val restored = WatchlistBackup.read(backup.byteInputStream())
            assertEquals(42L, restored.single().id)
            assertEquals(0, repository.importWatchlist(guest, restored))
            val newEntry = restored.single().copy(id = 43L, title = "Another title")
            assertEquals(1, repository.importWatchlist(guest, listOf(newEntry, newEntry)))
            database.close()
            database = open(context)
            repository = ReactionRepository(database)
            assertEquals(guest, repository.guestProfile())
            assertEquals(setOf(42L, 43L), repository.observe(guest).first().map { it.animeId }.toSet())
        } finally {
            database.close()
            context.deleteDatabase(name)
        }
    }
}
