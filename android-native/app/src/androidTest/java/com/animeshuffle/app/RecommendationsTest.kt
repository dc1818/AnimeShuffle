package com.animeshuffle.app

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.*
import androidx.compose.runtime.mutableStateOf
import com.animeshuffle.app.data.ReactionRow
import com.animeshuffle.app.domain.AnimeSummary
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.assertEquals

class RecommendationsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun fiftyReactionsUnlockRealCandidates() {
        val state = ShuffleState(
            ready=true,
            reactions=(1L..50L).map { ReactionRow("fixture", it, "good", it, "Seen $it", "TV", 12, "finished_airing") },
            titles=listOf(AnimeSummary(51L, "Next title", "TV", 12, "finished_airing", "Sample synopsis", .7f, genres="Drama"))
        )
        var opened = 0L
        val screen = mutableStateOf(state)
        compose.setContent {
            AnimeShuffleTheme { Picks(screen.value,mapOf("Drama" to 3),{ a,_ -> opened=a.id },{ id, choice ->
                screen.value = state.copy(busy=true, confirmation=ChoiceConfirmation(id,choice.label,"Reaction saved",true))
            },{},{},{}) }
        }
        compose.onNodeWithText("Recommendations").assertExists()
        compose.onNodeWithText("More details").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(51L,opened) }
        compose.onNodeWithContentDescription("Good").performScrollTo().performClick()
        compose.onAllNodesWithText("Reaction saved").assertCountEquals(1)
        compose.onNodeWithContentDescription("Good").assertIsNotEnabled()
        compose.runOnIdle { screen.value = state.copy(confirmation=ChoiceConfirmation(52,"Good","Reaction saved",true)) }
        compose.onNodeWithText("Reaction saved").assertDoesNotExist()
    }
}
