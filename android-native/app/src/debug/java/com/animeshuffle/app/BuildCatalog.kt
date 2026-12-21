package com.animeshuffle.app

import com.animeshuffle.app.domain.AnimeSummary

internal object BuildCatalog {
    val isFixture = true
    fun titles() = listOf(
        AnimeSummary(900000001L, "Paper Sky Railway", "TV", 12, "finished_airing", "Two friends map an abandoned railway line through quiet mountain towns.", .72f),
        AnimeSummary(900000002L, "The Lantern Library", "Movie", 1, "finished_airing", "A young apprentice restores the stories hidden inside a library of lanterns.", .83f),
        AnimeSummary(900000003L, "Tidepool Notes", "TV", 24, "currently_airing", "A coastal science club records the changing seasons and their unusual discoveries.", .67f),
        AnimeSummary(900000004L, "Orbit Garden", "OVA", 4, "finished_airing", "A gardener aboard a research station tries to grow the first orchard in orbit.", .75f),
        AnimeSummary(900000005L, "Seven Blue Letters", "TV", 13, "not_yet_aired", "A series of mysterious letters leads an aspiring illustrator on a journey.", .7f),
        AnimeSummary(900000006L, "The Quiet Summit", "Movie", 1, "finished_airing", "Three hikers discover an old observatory while exploring a remote highland.", .81f),
        AnimeSummary(900000007L, "Morning at Platform Six", "TV", 8, "finished_airing", "Commuters share unexpected moments of friendship on their daily train.", .65f),
        AnimeSummary(900000008L, "Studio Comet", "ONA", 6, "currently_airing", "A small creative team prepares its first festival film.", .8f),
    )
}
