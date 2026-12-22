package com.animeshuffle.app

import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember

/** Store seen IDs, not a size or date. Undo, imports and overlapping MAL plans can
 * all change membership without changing the size or the original save time. */
internal class WatchlistVisits(private val prefs: SharedPreferences, profileKey: String) {
    private val key = "watchlist.seen.$profileKey"
    private val plansKey = "watchlist.plansInitialized.$profileKey"
    private var seen = prefs.getStringSet(key, null)?.toSet()
    private var plansInitialized = prefs.getBoolean(plansKey, false)

    data class Snapshot(val count: Int, val seen: Set<String>, val plansInitialized: Boolean)

    fun snapshot(saved: Set<String>, plans: Set<String>?, open: Boolean, linked: Boolean): Snapshot {
        val ids = saved + plans.orEmpty()
        // A linked library is absent until its network request succeeds. Don't
        // forget previously read plans during a cold start or an offline session.
        val previous = seen ?: ids
        val retained = if (plans == null) previous else previous.intersect(ids)
        val baseline = if (!plansInitialized && plans != null) retained + plans else retained
        val read = if (open) baseline + ids else baseline
        return Snapshot(ids.count { it !in read }, read, linked && (plansInitialized || plans != null))
    }

    fun persist(snapshot: Snapshot) {
        if (seen == snapshot.seen && plansInitialized == snapshot.plansInitialized) return
        seen = snapshot.seen
        plansInitialized = snapshot.plansInitialized
        prefs.edit {
            putStringSet(key, snapshot.seen)
            putBoolean(plansKey, plansInitialized)
        }
    }
}

@Composable
internal fun watchlistBadge(prefs: SharedPreferences, state: ShuffleState, open: Boolean): Int {
    if (!state.ready || state.profileKey.isBlank()) return 0
    val visits = remember(prefs, state.profileKey) { WatchlistVisits(prefs, state.profileKey) }
    val saved = remember(state.reactions) { state.siteSaves.map { it.animeId.toString() }.toSet() }
    val plans = remember(state.account?.linked, state.mal) {
        when {
            state.account?.linked != true -> emptySet()
            state.mal.name.isBlank() -> null
            else -> state.mal.plans.map { it.animeId.toString() }.toSet()
        }
    }
    val snapshot = remember(visits, saved, plans, open, state.account?.linked) { visits.snapshot(saved, plans, open, state.account?.linked == true) }
    SideEffect { visits.persist(snapshot) }
    return snapshot.count
}
