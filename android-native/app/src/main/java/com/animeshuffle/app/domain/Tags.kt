package com.animeshuffle.app.domain

// Website tag groups in src/lib/genres.js. Classify the cached catalog on read.
private val mainGenres = setOf(
    "Action", "Adventure", "Avant Garde", "Boys Love", "Comedy", "Drama", "Fantasy", "Girls Love", "Gourmet", "Horror", "Mystery", "Romance", "Sci-Fi", "Slice of Life", "Sports",
    "Supernatural", "Suspense",
)
private val themes = setOf(
    "Adult Cast", "Anthropomorphic", "CGDCT", "Childcare", "Combat Sports", "Crossdressing",
    "Delinquents", "Detective", "Educational", "Gag Humor", "Gore", "Harem", "High Stakes Game",
    "Historical", "Idols (Female)", "Idols (Male)", "Isekai", "Iyashikei", "Love Polygon", "Love Status Quo", "Magical Sex Shift", "Mahou Shoujo", "Martial Arts", "Mecha", "Medical",
    "Military", "Music", "Mythology", "Organized Crime", "Otaku Culture", "Parody", "Performing Arts", "Pets", "Psychological", "Racing", "Reincarnation", "Reverse Harem", "Romantic Subtext", "Samurai", "School", "Showbiz", "Space", "Strategy Game", "Super Power",
    "Survival", "Team Sports", "Time Travel", "Vampire", "Video Game", "Visual Arts",
    "Workplace",
)

fun AnimeSummary.tagGroups(): Map<String, List<String>> {
    val tags = genresList()
    return linkedMapOf(
        "Audience" to audience.split(", ").filter { it.isNotBlank() && it != "Not listed" },
        "Genres" to tags.filter { it in mainGenres }.map { if (it == "Avant Garde") "Experimental" else it },
        "Themes" to tags.filter { it in themes },
        "Other" to tags.filter { it !in themes && it !in mainGenres },
    ).filterValues { it.isNotEmpty() }
}

private fun AnimeSummary.genresList() = genres.split(" · ").filter(String::isNotBlank)
