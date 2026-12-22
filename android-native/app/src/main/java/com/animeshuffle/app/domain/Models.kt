package com.animeshuffle.app.domain

import kotlin.math.abs

@JvmInline
value class ProfileKey(val value: String)

data class AnimeSummary(
    val id: Long,
    val title: String,
    val format: String,
    val episodes: Int,
    val status: String,
    val synopsis: String,
    val coverRatio: Float,
    val image: String? = null,
    val year: Int = 0,
    val genres: String = "",
    val audience: String = "Not listed",
    val originalTitle: String = "",
    val minutes: Int = 0,
    val studios: String = "",
    val score: Double = 0.0,
    val rating: String = "",
    val prequels: List<Long> = emptyList(),
)

enum class Reaction(val wireValue: String, val label: String) {
    Good("good", "Good"),
    Bad("bad", "Bad"),
    Watch("watch", "Would watch"),
    Nope("nope", "Won’t watch");
}

fun swipeThreshold(width: Float, density: Float) = (width * .2f).coerceIn(64f * density, 88f * density)

fun swipeChoice(dx: Float, dy: Float, threshold: Float): Reaction? {
    val x = abs(dx)
    val y = abs(dy)
    if (maxOf(x, y) < threshold || maxOf(x, y) < minOf(x, y) * 1.25f) return null
    return if (x > y) {
        if (dx < 0) Reaction.Good else Reaction.Bad
    } else {
        if (dy < 0) Reaction.Watch else Reaction.Nope
    }
}
