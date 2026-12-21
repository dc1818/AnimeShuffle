package com.animeshuffle.app

import com.animeshuffle.app.domain.AnimeSummary

internal fun savedTitles(titles: List<AnimeSummary>, query: String, order: String, format: String): List<AnimeSummary> {
    val search = query.trim()
    val visible = titles.filter {
        (format.isBlank() || it.format == format) &&
            (it.title.contains(search, ignoreCase = true) || it.originalTitle.contains(search, ignoreCase = true))
    }
    return when (order) {
        "Title A–Z" -> visible.sortedBy { it.originalTitle.ifBlank { it.title }.lowercase() }
        "Fewest episodes" -> visible.sortedBy { it.episodes.takeIf { count -> count > 0 } ?: Int.MAX_VALUE }
        else -> visible
    }
}
