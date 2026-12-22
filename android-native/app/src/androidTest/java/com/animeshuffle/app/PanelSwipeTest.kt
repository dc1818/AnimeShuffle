package com.animeshuffle.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.animeshuffle.app.data.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.animeshuffle.app.domain.AnimeSummary
import com.animeshuffle.app.domain.Reaction
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class PanelSwipeTest {
    @get:Rule val compose = createComposeRule()

    @Test fun onlyButtonReactionsRequestAnotherConfirmation() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LocalDatabase::class.java).build()
        try {
            val api = AccountApi(context)
            val vm = compose.runOnUiThread {
                ShuffleViewModel(ReactionRepository(db), PublicCatalog(db.localDao()), api, AccountSync(db, api))
            }
            compose.waitUntil(5000) { vm.state.value.ready }
            val first = requireNotNull(vm.state.value.current).id
            compose.runOnIdle {
                vm.react(first, Reaction.Good)
                vm.react(first, Reaction.Bad)
            }
            compose.waitUntil(5000) { vm.state.value.confirmation != null }
            assertEquals("Good", vm.state.value.confirmation?.action)
            assertEquals(first, vm.state.value.confirmation?.animeId)
            assertEquals(first, vm.state.value.current?.id)
            compose.runOnIdle { vm.react(first, Reaction.Good) }
            compose.waitUntil(5000) { vm.state.value.serial == 1L }
            assertNull(vm.state.value.confirmation)
            assertNotEquals(first, vm.state.value.current?.id)
            assertEquals(1, vm.state.value.reactions.size)
            compose.runOnIdle { vm.swipe(requireNotNull(vm.state.value.current).id, Reaction.Watch) }
            compose.waitUntil(5000) { vm.state.value.serial == 2L }
            assertEquals(1, vm.state.value.watchlist.size)
            assertNull(vm.state.value.confirmation)
        } finally {
            db.close()
        }
    }

    @Test fun dragFromButtonCanCancelOrCommitExactlyOnce() {
        val layer = ChoiceOverlay()
        val actions = mutableListOf<String>()
        val state = ShuffleState(ready = true, titles = listOf(
            AnimeSummary(1, "Sample", "TV", 12, "finished_airing", "", .72f)
        ))
        compose.setContent {
            AnimeShuffleTheme {
                DiscoverScreen(state, { _, _ -> error("Unexpected tap") }, { _, r -> actions.add(r.label) }, {}, {}, { actions.add("Skip") },
                    {}, layer, true, {}, { _, _ -> })
            }
        }
        val panel = compose.onNodeWithTag("discover-panel")
        val start = compose.onNodeWithText("Skip").fetchSemanticsNode().boundsInRoot.center -
            panel.fetchSemanticsNode().boundsInRoot.topLeft
        val distance = compose.density.density * 72f
        val short = start - Offset(0f, distance * .7f)
        val far = start - Offset(0f, distance * 1.1f)
        panel.performTouchInput { down(start); moveTo(short) }
        compose.runOnIdle {
            assertNull(layer.preview)
            assertTrue(requireNotNull(layer.motion).delta.y < 0)
        }
        panel.performTouchInput { moveTo(far) }
        compose.runOnIdle {
            assertEquals("Release to confirm", layer.preview?.hint)
            assertEquals(Reaction.Watch.label, layer.preview?.action)
        }
        panel.performTouchInput { moveTo(short) }
        compose.runOnIdle { assertNull(layer.preview) }
        panel.performTouchInput { up() }
        compose.runOnIdle { assertTrue(actions.isEmpty()); assertNull(layer.motion) }
        panel.performTouchInput { down(start); moveTo(far); up() }
        compose.runOnIdle { assertEquals(listOf(Reaction.Watch.label), actions) }
        compose.onNodeWithText("Skip").performTouchInput { click() }
        compose.runOnIdle { assertEquals(listOf(Reaction.Watch.label, "Skip"), actions) }
    }
}
