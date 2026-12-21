package com.animeshuffle.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.animeshuffle.app.data.ReactionRepository
import com.animeshuffle.app.data.ReactionRow
import com.animeshuffle.app.data.PublicCatalog
import com.animeshuffle.app.data.ImportedTitle
import com.animeshuffle.app.domain.AnimeSummary
import com.animeshuffle.app.domain.ProfileKey
import com.animeshuffle.app.domain.Reaction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

data class ShuffleState(
    val ready: Boolean = false,
    val reactions: List<ReactionRow> = emptyList(),
    val titles: List<AnimeSummary> = emptyList(),
    val restoredId: Long? = null,
    val skipped: Set<Long> = emptySet(),
    val catalogBusy: Boolean = false,
    val nextOffset: Int? = 0,
    val catalogMessage: String? = null,
    val detail: AnimeSummary? = null,
    val busy: Boolean = false,
    val canUndo: Boolean = false,
    val message: String? = null,
) {
    val current: AnimeSummary?
        get() {
            val decided = reactions.map { it.animeId }.toSet()
            val seen = reactions.filter { it.action in setOf("good", "bad") }.map { it.animeId }.toSet()
            val eligible = titles.filter { it.id !in decided && it.id !in skipped && it.prequels.all(seen::contains) }
            return eligible.firstOrNull { it.id == restoredId } ?: eligible.firstOrNull()
        }
    val watchlist get() = reactions.filter { it.action == Reaction.Watch.wireValue }
}

class ShuffleViewModel(private val repository: ReactionRepository, private val catalog: PublicCatalog) : ViewModel() {
    private val mutableState = MutableStateFlow(ShuffleState(titles = BuildCatalog.titles()))
    val state = mutableState.asStateFlow()
    private var profile: ProfileKey? = null
    private sealed interface UndoEntry {
        val id: Long
        data class React(val receipt: ReactionRepository.Receipt) : UndoEntry {
            override val id get() = receipt.applied.animeId
        }
        data class Skip(val receipt: ReactionRepository.SkipReceipt) : UndoEntry {
            override val id get() = receipt.applied.animeId
        }
    }
    private val history = mutableListOf<UndoEntry>()

    init { initialize() }

    fun initialize() {
        if (mutableState.value.busy || mutableState.value.ready) return
        mutableState.value = mutableState.value.copy(busy = true, message = null)
        viewModelScope.launch {
            try {
                val guest = repository.guestProfile()
                profile = guest
                val cached = if (BuildCatalog.isFixture) null else catalog.cached()
                mutableState.value = mutableState.value.copy(
                    reactions = repository.observe(guest).first(), ready = true, busy = false,
                    skipped = repository.skipped(guest),
                    titles = cached?.titles ?: BuildCatalog.titles(),
                    nextOffset = cached?.nextOffset,
                )
                if (!BuildCatalog.isFixture && mutableState.value.current == null) loadMore()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                mutableState.value = mutableState.value.copy(busy = false, message = "Could not open local storage. Try again.")
            }
        }
    }

    fun react(animeId: Long, reaction: Reaction) {
        val currentState = mutableState.value
        val guest = profile ?: return
        val anime = currentState.current ?: return
        if (currentState.busy || anime.id != animeId) return
        if (anime.status == "not_yet_aired" && reaction in listOf(Reaction.Good, Reaction.Bad)) return
        mutableState.value = currentState.copy(busy = true, message = null)
        viewModelScope.launch {
            try {
                val saved = repository.react(guest, anime, reaction)
                history.add(UndoEntry.React(saved))
                val committed = repository.observe(guest).first()
                mutableState.value = mutableState.value.copy(
                    reactions = committed, restoredId = null, busy = false, canUndo = true,
                    message = if (reaction == Reaction.Watch) "Saved to Watchlist" else "${reaction.label} recorded",
                )
                if (!BuildCatalog.isFixture && mutableState.value.current == null) loadMore()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                mutableState.value = mutableState.value.copy(busy = false, message = "Could not save. Try again.")
            }
        }
    }

    fun skip(animeId: Long) {
        val current = mutableState.value
        val guest = profile ?: return
        if (current.busy || current.current?.id != animeId) return
        mutableState.value = current.copy(busy = true, message = null)
        viewModelScope.launch {
            try {
                val skipped = repository.skip(guest, animeId)
                history.add(UndoEntry.Skip(skipped))
                mutableState.value = mutableState.value.copy(
                    skipped = repository.skipped(guest),
                    restoredId = null, busy = false, canUndo = true, message = "Skipped for 7 days",
                )
                if (!BuildCatalog.isFixture && mutableState.value.current == null) loadMore()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                mutableState.value = mutableState.value.copy(busy = false, message = "Could not skip. Try again.")
            }
        }
    }

    fun loadMore() {
        val current = mutableState.value
        val offset = current.nextOffset ?: return
        if (BuildCatalog.isFixture || current.catalogBusy) return
        mutableState.value = current.copy(catalogBusy = true, catalogMessage = null)
        viewModelScope.launch {
            try {
                val page = catalog.load(offset)
                mutableState.value = mutableState.value.copy(
                    titles = page.titles, nextOffset = page.nextOffset, catalogBusy = false,
                )
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                mutableState.value = mutableState.value.copy(catalogBusy = false,
                    catalogMessage = "Could not reach Anime Shuffle. Try again when connected.")
            }
        }
    }

    fun details(anime: AnimeSummary) {
        mutableState.value = mutableState.value.copy(detail = anime)
        if (BuildCatalog.isFixture) return
        viewModelScope.launch {
            try {
                val refreshed = catalog.detail(anime.id)
                if (refreshed != null && mutableState.value.detail?.id == anime.id) {
                    mutableState.value = mutableState.value.copy(detail = refreshed)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // Keep the already available summary when the detail read is unavailable.
            }
        }
    }

    fun closeDetails() {
        mutableState.value = mutableState.value.copy(detail = null)
    }

    fun importWatchlist(entries: List<ImportedTitle>) {
        val guest = profile ?: return
        if (mutableState.value.busy) return
        mutableState.value = mutableState.value.copy(busy = true, message = null)
        viewModelScope.launch {
            try {
                val added = repository.importWatchlist(guest, entries)
                mutableState.value = mutableState.value.copy(reactions = repository.observe(guest).first(),
                    busy = false, message = "Imported $added titles")
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                mutableState.value = mutableState.value.copy(busy = false, message = "Could not import the backup.")
            }
        }
    }

    fun undo() {
        val last = history.lastOrNull() ?: return
        val guest = profile ?: return
        if (mutableState.value.busy) return
        mutableState.value = mutableState.value.copy(busy = true, message = null)
        viewModelScope.launch {
            try {
                val restored = when (last) {
                    is UndoEntry.React -> repository.undo(last.receipt)
                    is UndoEntry.Skip -> repository.undoSkip(last.receipt)
                }
                history.removeAt(history.lastIndex)
                mutableState.value = mutableState.value.copy(
                    reactions = repository.observe(guest).first(),
                    skipped = repository.skipped(guest),
                    restoredId = if (restored) last.id else null,
                    busy = false, canUndo = history.isNotEmpty(),
                    message = if (restored) "Choice undone" else "The choice has already changed.",
                )
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                mutableState.value = mutableState.value.copy(busy = false, message = "Could not undo. Try again.")
            }
        }
    }
}
