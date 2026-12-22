package com.animeshuffle.app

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

    @Test fun dragFromButtonCanCancelOrCommitExactlyOnce() {
        val layer = ChoiceOverlay()
        val actions = mutableListOf<String>()
        val state = ShuffleState(ready = true, titles = listOf(
            AnimeSummary(1, "Sample", "TV", 12, "finished_airing", "", .72f)
        ))
        compose.setContent {
            AnimeShuffleTheme {
                DiscoverScreen(state, { _, r -> actions.add(r.label) }, {}, {}, { actions.add("Skip") },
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
