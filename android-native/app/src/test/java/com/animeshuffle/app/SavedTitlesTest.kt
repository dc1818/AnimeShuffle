package com.animeshuffle.app

import com.animeshuffle.app.domain.AnimeSummary
import com.animeshuffle.app.domain.tagGroups
import org.junit.Assert.assertEquals
import org.junit.Test

class SavedTitlesTest {
    private val a = AnimeSummary(1, "Open Sky", "TV", 24, "", "", .7f, originalTitle = "Aozora",
        audience = "Shounen", genres = "Drama · Military · Suspense · Award Winning")
    private val b = a.copy(id = 2, title = "Sky Train", originalTitle = "Blue Train", format = "MOVIE", episodes = 1)
    private val c = a.copy(id = 3, title = "Other", originalTitle = "", episodes = 0)
    private val source = listOf(c, b, a)

    @Test fun matchesEitherTitleAndRespectsFormat() {
        assertEquals(listOf(a), savedTitles(source, " SKY ", "Recently saved", "TV"))
        assertEquals(listOf(b), savedTitles(source, "blue", "Recently saved", ""))
        assertEquals(emptyList<AnimeSummary>(), savedTitles(source, "aozora", "Title A–Z", "MOVIE"))
    }

    @Test fun ordersWithoutDroppingUnknownEpisodesOrChangingExportOrder() {
        assertEquals(listOf(b, a, c), savedTitles(source, "", "Fewest episodes", ""))
        assertEquals(listOf(a, b, c), savedTitles(source, "", "Title A–Z", ""))
        assertEquals(listOf(c, b, a), savedTitles(source, "", "Recently saved", ""))
    }

    @Test fun groupsLikeMobileSite() {
        assertEquals(mapOf("Audience" to listOf("Shounen"), "Genres" to listOf("Drama", "Suspense"),
            "Themes" to listOf("Military"), "Other" to listOf("Award Winning")), a.tagGroups())
    }
}
