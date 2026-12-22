package com.animeshuffle.app

import android.net.Uri
import com.animeshuffle.app.data.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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

data class ChoiceConfirmation(val animeId: Long?, val action: String, val hint: String, val pick: Boolean)

data class ShuffleState(
    internal val account: Identity? = null,
    internal val mal: MalLibrary = MalLibrary(),
    val profileKey: String = "",
    val accountTitles: List<AnimeSummary> = emptyList(),
    val cloudGenres: Set<String> = emptySet(),
    val signInDestination: String? = null,
    val syncMessage: String = "",
    val syncing: Boolean = false,
    val confirmation: ChoiceConfirmation? = null,
    val serial: Long = 0,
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
    val available: List<AnimeSummary>
        get() {
            val decided = reactions.map { it.animeId }.toSet() + mal.statuses.keys
            val seen = reactions.filter { it.action in setOf("good", "bad") }.map { it.animeId }.toSet() + mal.statuses.filterValues { it=="completed" }.keys
            return titles.filter { it.id !in decided && it.id !in skipped && it.prequels.all(seen::contains) }
        }
    val current: AnimeSummary?
        get() = available.let { list -> list.firstOrNull { it.id == restoredId } ?: list.firstOrNull() }
    val siteSaves get() = reactions.filter { it.action == Reaction.Watch.wireValue }
    val watchlist get() = (siteSaves + mal.plans).distinctBy { it.animeId }
    val unsent get() = siteSaves.map { it.animeId }.filterNot { it in mal.statuses }.toSet()
}

class ShuffleViewModel internal constructor(
    private val repository: ReactionRepository,
    private val catalog: PublicCatalog,
    private val api: AccountApi,
    private val cloud: AccountSync,
    private val accountsEnabled: Boolean = !BuildCatalog.isFixture,
) : ViewModel() {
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

    private val cloudLock = Mutex()
    private var delayedSync: Job? = null
    private var lastRefresh = 0L
    private var pendingCallback: Uri? = null

    private suspend fun activate(identity: Identity?) {
        val key = identity?.let { ProfileKey(it.key) } ?: repository.guestProfile()
        val switching = profile != key
        if (switching) history.clear()
        profile = key
        val rows = repository.observe(key).first()
        val skipped = repository.skipped(key)
        val current = mutableState.value
        mutableState.value = current.copy(
            accountTitles=if(switching) emptyList() else current.accountTitles,
            cloudGenres=if(switching) emptySet() else current.cloudGenres,
            account=identity, profileKey=key.value, reactions=rows,
            skipped=skipped, canUndo=history.isNotEmpty(),
            restoredId=if(switching) null else current.restoredId,
            mal=if(switching || identity?.linked != true) MalLibrary() else current.mal,
            detail=if(switching) null else current.detail,
            message=if(switching) null else current.message
        )
    }

    private suspend fun fetchCloud(full: Boolean, push: Set<Long> = emptySet()) {
        val account = withContext(Dispatchers.IO) { api.refresh() }
        if(profile?.value != account.key) return
        val titles = mutableState.value.titles
        val remote = withContext(Dispatchers.IO) { cloud.reconcile(account.key,titles) }
        val accountTitles = withContext(Dispatchers.Default) {
            val data = remote.getJSONObject("reactions")
            data.keys().asSequence().map { catalog.decodeEntry(data.getJSONObject(it).getJSONObject("anime")) }.toList()
        }
        val key = ProfileKey(account.key)
        val rows = repository.observe(key).first()
        val savedGenres = remote.optJSONObject("preferences")?.optJSONArray("favoriteGenres")
        val favorites = (0 until (savedGenres?.length() ?: 0)).mapNotNull { savedGenres?.optString(it) }.toSet()
        mutableState.value = mutableState.value.copy(account=account,accountTitles=accountTitles,reactions=rows, cloudGenres=favorites,
            mal=if(account.linked) mutableState.value.mal else MalLibrary())
        var result = "Account synced"
        if (account.linked && full) {
            val library = withContext(Dispatchers.IO) { cloud.readList(account.key) }
            mutableState.value = mutableState.value.copy(mal=library)
            if (push.isNotEmpty()) {
                val added = withContext(Dispatchers.IO) { cloud.sendPlans(account.key,library,push) }
                val fresh = withContext(Dispatchers.IO) { cloud.readList(account.key) }
                mutableState.value = mutableState.value.copy(mal=fresh)
                result = "Added $added titles to MyAnimeList"
            } else result = "Account and MyAnimeList synced"
        }
        lastRefresh = System.currentTimeMillis()
        mutableState.value = mutableState.value.copy(syncMessage=result)
        if (mutableState.value.current==null && state.value.nextOffset!=null) loadMore()
    }

    // Serialize session rotation and cloud requests. Local edits remain usable during background sync.
    private fun accountTask(blocking: Boolean = true, task: suspend () -> Unit) {
        if(!accountsEnabled || !state.value.ready || (blocking && state.value.busy)) return
        if(blocking) mutableState.value = state.value.copy(busy=true)
        viewModelScope.launch {
            cloudLock.withLock {
                mutableState.value=state.value.copy(syncing=true,syncMessage="Connecting…")
                try {
                    task()
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    if(api.identity()==null && state.value.account!=null) {
                        delayedSync?.cancel()
                        activate(null)
                    }
                    mutableState.value=state.value.copy(syncMessage=if (e is AccountError) e.userMessage
                        else "Couldn't finish syncing. Check your connection and try again. Local changes are retained.")
                } finally {
                    mutableState.value=state.value.copy(syncing=false,busy=if(blocking) false else state.value.busy)
                }
            }
        }
    }

    fun syncNow(full: Boolean = true) {
        val account = state.value.account ?: return
        accountTask(false) { if(state.value.account?.id==account.id) fetchCloud(full) }
    }
    fun foreground() {
        if(!state.value.syncing && !state.value.busy && System.currentTimeMillis()-lastRefresh>60000L) syncNow()
    }
    private fun scheduleSync() {
        if(state.value.account==null) return
        delayedSync?.cancel()
        delayedSync=viewModelScope.launch { delay(1200); syncNow(false) }
    }
    fun signIn(username: String, password: String, register: Boolean) = accountTask {
        val signedIn = withContext(Dispatchers.IO) { api.login(username,password,register) }
        activate(signedIn)
        fetchCloud(true)
    }
    fun startMal(launch: (String)->Unit) = accountTask {
        val url = withContext(Dispatchers.IO) { api.startMal() }
        mutableState.value=state.value.copy(syncMessage="Approve access on MyAnimeList and return here.")
        launch(url)
    }
    fun signInDestinationShown(destination: String) {
        if (state.value.signInDestination == destination)
            mutableState.value = state.value.copy(signInDestination = null)
    }
    fun callback(url: Uri) {
        mutableState.value = state.value.copy(signInDestination = "settings")
        if(!state.value.ready) { pendingCallback=url; return }
        accountTask {
            if(!api.matches(url)) throw AccountError("This sign-in has expired or started elsewhere. Please start again in Settings.")
            val connected = withContext(Dispatchers.IO) { api.finishMal(url) }
            activate(connected)
            fetchCloud(true)
            // Only an interactive MyAnimeList return can dismiss Settings.
            if (state.value.account?.id == connected.id && state.value.account?.linked == true) {
                mutableState.value = state.value.copy(signInDestination = "discover", detail = null)
            }
        }
    }
    fun unlink() = accountTask {
        activate(withContext(Dispatchers.IO) { api.unlink() })
        mutableState.value=state.value.copy(syncMessage="MyAnimeList disconnected")
    }
    fun signOut() = accountTask {
        delayedSync?.cancel()
        val revoked = withContext(Dispatchers.IO) {
            try { api.logout(); true } catch(e: java.io.IOException) { false }
        }
        activate(null)
        mutableState.value=state.value.copy(cloudGenres=emptySet(),syncMessage=if(revoked) "Signed out" else "Signed out locally. The server session could not be revoked.")
    }
    fun mergeGuest() = accountTask {
        val user=state.value.account ?: return@accountTask
        fetchCloud(false)
        val guestRows = repository.observe(repository.guestProfile()).first()
        repository.mergeGuest(ProfileKey(user.key),guestRows)
        fetchCloud(false)
    }
    fun sendMissing(ids: Set<Long>) = accountTask {
        if(state.value.account?.linked==true) fetchCloud(true,ids)
    }


    init { initialize() }

    fun initialize() {
        if (mutableState.value.busy || mutableState.value.ready) return
        mutableState.value = mutableState.value.copy(busy = true, message = null)
        viewModelScope.launch {
            try {
                val identity = if(BuildCatalog.isFixture) null else withContext(Dispatchers.IO) { api.restore(); api.identity() }
                val guest = identity?.let { ProfileKey(it.key) } ?: repository.guestProfile()
                profile = guest
                val cached = if (BuildCatalog.isFixture) null else catalog.cached()
                mutableState.value = mutableState.value.copy(
                    account=identity, profileKey=guest.value, reactions = repository.observe(guest).first(), ready = true, busy = false,
                    skipped = repository.skipped(guest),
                    titles = cached?.titles ?: BuildCatalog.titles(),
                    nextOffset = cached?.nextOffset,
                )
                if (!BuildCatalog.isFixture && mutableState.value.current == null) loadMore()
                val incoming = pendingCallback
                pendingCallback=null
                if(incoming!=null) callback(incoming) else if(identity!=null) syncNow()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                mutableState.value = mutableState.value.copy(busy = false, message = "Could not open local storage. Try again.")
            }
        }
    }

    // Keep the original card visible and input locked until the saved choice clears.
    private suspend fun confirm(id: Long?, action: String, hint: String, pick: Boolean = false) {
        val feedback = ChoiceConfirmation(id, action, hint, pick)
        mutableState.value = state.value.copy(confirmation = feedback)
        delay(500)
    }

    private enum class Input { Button, Swipe, Pick }
    fun react(animeId: Long, reaction: Reaction) = record(animeId, reaction, Input.Button)
    fun swipe(animeId: Long, reaction: Reaction) = record(animeId, reaction, Input.Swipe)
    fun ratePick(animeId: Long, reaction: Reaction) = record(animeId, reaction, Input.Pick)
    private fun record(animeId: Long, reaction: Reaction, input: Input) {
        val currentState = mutableState.value
        val guest = profile ?: return
        val anime = (if (input == Input.Pick) currentState.available.firstOrNull { it.id == animeId } else currentState.current) ?: return
        if (currentState.busy || anime.id != animeId) return
        if (anime.status == "not_yet_aired" && reaction in listOf(Reaction.Good, Reaction.Bad)) return
        mutableState.value = currentState.copy(busy = true, message = null)
        viewModelScope.launch {
            try {
                val saved = repository.react(guest, anime, reaction)
                if (profile == guest) history.add(UndoEntry.React(saved))
                if (profile == guest && input != Input.Swipe) {
                    confirm(animeId, reaction.label, if (reaction == Reaction.Watch) "Saved to Watchlist" else "Reaction saved",
                        pick = input == Input.Pick)
                }
                val committed = repository.observe(guest).first()
                if (profile != guest) { mutableState.value = state.value.copy(busy=false, confirmation=null); return@launch }
                mutableState.value = mutableState.value.copy(
                    reactions = committed, restoredId = null, busy = false, canUndo = true,
                    serial = mutableState.value.serial + 1,
                    confirmation = null,
                )
                if (!BuildCatalog.isFixture && mutableState.value.current == null) loadMore()
                scheduleSync()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                mutableState.value = mutableState.value.copy(busy = false, confirmation = null, message = "Could not save. Try again.")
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
                confirm(animeId, "Skip", "Skipped for 7 days")
                mutableState.value = mutableState.value.copy(
                    skipped = repository.skipped(guest),
                    restoredId = null, busy = false, canUndo = true, serial = mutableState.value.serial + 1, confirmation = null,
                )
                if (!BuildCatalog.isFixture && mutableState.value.current == null) loadMore()
                scheduleSync()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                mutableState.value = mutableState.value.copy(busy = false, confirmation = null, message = "Could not skip. Try again.")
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
                scheduleSync()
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
                if (restored) confirm(state.value.current?.id, "Undo", "Previous title restored")
                mutableState.value = mutableState.value.copy(
                    reactions = repository.observe(guest).first(),
                    skipped = repository.skipped(guest),
                    restoredId = if (restored) last.id else null,
                    busy = false, canUndo = history.isNotEmpty(),
                    serial = mutableState.value.serial + 1, confirmation = null,
                    message = if (restored) null else "The choice has already changed.",
                )
                scheduleSync()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                mutableState.value = mutableState.value.copy(busy = false, confirmation = null, message = "Could not undo. Try again.")
            }
        }
    }
}
