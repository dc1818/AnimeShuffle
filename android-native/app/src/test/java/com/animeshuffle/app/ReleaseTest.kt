package com.animeshuffle.app

import com.animeshuffle.app.domain.*
import com.animeshuffle.app.data.ReactionRow
import org.junit.Assert.*
import org.junit.Test

class ReleaseTest {
    @Test fun releaseUsesFinalDistance() {
        for (scale in listOf(1f, 2f, 3f)) {
            val limit = swipeThreshold(390 * scale, scale)
            assertEquals(78 * scale, limit, .001f)
            assertEquals(64 * scale, swipeThreshold(300 * scale,scale),.001f)
            assertEquals(88 * scale, swipeThreshold(680 * scale,scale),.001f)
            for ((dx,dy) in listOf(-1f to 0f,1f to 0f,0f to -1f,0f to 1f)) {
                assertNotNull(swipeChoice(dx*limit,dy*limit,limit))
                assertNull(swipeChoice(dx*(limit-1),dy*(limit-1),limit))
                assertNull(swipeChoice(0f,0f,limit))
            }
            assertNull(swipeChoice(limit,limit,limit))
        }
    }

    @Test fun picksExcludeSavedSkippedAndUnseenSequels() {
        val title = AnimeSummary(1,"Example","TV",12,"finished_airing","",.7f,genres="Comedy")
        val row = ReactionRow("guest",1,"watch",1,"Example","TV",12,"finished_airing")
        val state = ShuffleState(reactions=listOf(row),skipped=setOf(2L),titles=listOf(title,title.copy(id=2),
            title.copy(id=3,prequels=listOf(1L)),title.copy(id=4),title.copy(id=5,genres="Drama")))
        assertEquals(listOf(4L,5L),state.available.map { it.id })
        assertEquals(4L,state.available.maxBy { matchScore(it,tasteScores(state,emptySet())) }.id)
        assertEquals(5L,state.available.maxBy { matchScore(it,tasteScores(state,setOf("Drama"))) }.id)
    }
}
