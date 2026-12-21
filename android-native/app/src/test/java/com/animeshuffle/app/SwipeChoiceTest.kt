package com.animeshuffle.app

import com.animeshuffle.app.domain.Reaction
import com.animeshuffle.app.domain.swipeChoice
import org.junit.Assert.assertEquals
import org.junit.Test

class SwipeChoiceTest {
    @Test
    fun matchesWebGestureReference() {
        assertEquals(Reaction.Good, swipeChoice(-72f, 0f, 72f))
        assertEquals(Reaction.Bad, swipeChoice(72f, 0f, 72f))
        assertEquals(Reaction.Watch, swipeChoice(0f, -72f, 72f))
        assertEquals(Reaction.Nope, swipeChoice(0f, 72f, 72f))
        assertEquals(null, swipeChoice(70f, 0f, 72f))
        assertEquals(null, swipeChoice(80f, 76f, 72f))
        assertEquals(Reaction.Bad, swipeChoice(100f, 80f, 72f))
    }
}
