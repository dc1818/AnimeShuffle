package com.animeshuffle.app

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.animeshuffle.app.domain.*
import kotlinx.coroutines.delay

internal val Reaction.tone get() = when (this) {
    Reaction.Good -> Color(0xFF69E9B5)
    Reaction.Bad -> Color(0xFFFF8094)
    Reaction.Watch -> Color(0xFF6ACCFF)
    Reaction.Nope -> Color(0xFFCBA9F6)
}

internal val Reaction.icon get() = when (this) {
    Reaction.Good -> R.drawable.ic_thumbup
    Reaction.Bad -> R.drawable.ic_thumbdown
    Reaction.Watch -> R.drawable.ic_bookmark
    Reaction.Nope -> R.drawable.ic_ban
}

@Composable
internal fun DiscoverScreen(
    state: ShuffleState,
    onReact: (Long, Reaction) -> Unit,
    onUndo: () -> Unit,
    onRetry: () -> Unit,
    onSkip: (Long) -> Unit,
    onLoadMore: () -> Unit,
    swiping: Boolean,
    showGuide: () -> Unit,
    onDetails: (AnimeSummary, String) -> Unit,
) {
    val anime = state.current
    if (!state.ready || anime == null) {
        Column(Modifier.fillMaxSize().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center) {
            when {
                state.busy || state.catalogBusy -> CircularProgressIndicator()
                !state.ready -> Button(onClick = onRetry) { Text("Retry") }
                else -> {
                    Text(state.catalogMessage ?: if (BuildCatalog.isFixture) "You’ve reached the end of the preview catalog."
                        else "No eligible titles on this page.", color = MutedColor)
                    if (!BuildCatalog.isFixture && state.nextOffset != null) Button(onClick = onLoadMore) {
                        Text(if (state.catalogMessage != null) "Retry" else "Load more titles")
                    }
                }
            }
            if (state.canUndo) TextButton(onClick = onUndo, enabled = !state.busy) { Text("Undo") }
        }
        return
    }

    var stamp by remember(anime.id) { mutableStateOf<Reaction?>(null) }
    var readyToRelease by remember(anime.id) { mutableStateOf(false) }
    val unreleased = anime.status == "not_yet_aired"
    fun allowed(choice: Reaction) = !unreleased || choice == Reaction.Watch || choice == Reaction.Nope
    val react by rememberUpdatedState(onReact)
    // Intercept a drag before child buttons respond. A tap passes through unchanged.
    val gestures = Modifier.pointerInput(anime.id, swiping, state.busy) {
        if (!swiping || state.busy) return@pointerInput
        val threshold = 72.dp.toPx()
        val previewThreshold = 16.dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var dragging = false
            var cancelled = false
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val pointer = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (event.changes.size != 1 || pointer.isConsumed) cancelled = true
                    val delta = pointer.position - down.position
                    if (!dragging && delta.getDistance() > viewConfiguration.touchSlop) {
                        dragging = true
                    }
                    if (dragging || cancelled) event.changes.forEach { it.consume() }
                    val choice = if (dragging && !cancelled) swipeChoice(delta.x, delta.y, threshold) else null
                    stamp = if (dragging && !cancelled) swipeChoice(delta.x, delta.y, previewThreshold) else null
                    readyToRelease = choice != null
                    if (!pointer.pressed) {
                        if (choice != null && allowed(choice)) react(anime.id, choice)
                        break
                    }
                }
            } finally {
                stamp = null
                readyToRelease = false
            }
        }
    }
    var notice by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(state.message, anime.id) {
        notice = state.message
        delay(1200)
        notice = null
    }
    BoxWithConstraints(Modifier.fillMaxSize().then(gestures)) {
        val landscape = maxWidth > maxHeight && maxHeight < 380.dp
        val compact = maxHeight < 530.dp || maxWidth < 355.dp
        val gap = if (compact) 8.dp else 13.dp
        val controls = @Composable { modifier: Modifier ->
            Column(modifier.background(Color(0xEC0B1B2A)),
                horizontalAlignment = Alignment.CenterHorizontally) {
                HorizontalDivider(color = Color(0xFF425F71))
                Row(Modifier.fillMaxWidth().padding(horizontal = 5.dp).padding(top = if (compact) 2.dp else 5.dp)) {
                    Reaction.entries.forEach { choice ->
                        val enabled = allowed(choice) && !state.busy
                        val highlight = stamp == choice
                        Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(enabled = enabled,
                            role = Role.Button) {
                                onReact(anime.id, choice)
                            }.padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.size(if (compact) 56.dp else 62.dp)
                                .then(if (highlight) Modifier.border(2.dp, choice.tone, CircleShape) else Modifier)
                                .padding(4.dp).background(if (enabled) choice.tone else LineColor, CircleShape),
                                contentAlignment = Alignment.Center) {
                                WebsiteIcon(choice.icon, null, HeaderColor, if (compact) 23 else 26)
                            }
                            Text(choice.label, fontSize = (if (compact) 11 else 12).sp, lineHeight = 15.sp,
                                fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp, textAlign = TextAlign.Center,
                                color = if (highlight) choice.tone else if (enabled) Color.White else MutedColor)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(top = 1.dp, bottom = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    SecondaryAction("Undo", R.drawable.ic_undo, state.canUndo && !state.busy, onUndo)
                    SecondaryAction("Skip", R.drawable.ic_skip, !state.busy) { onSkip(anime.id) }
                }
            }
        }
        val poster = @Composable { modifier: Modifier ->
            DiscoverPoster(anime, modifier, stamp, readyToRelease, notice, ::allowed, { onDetails(anime, it) }, showGuide)
        }
        if (landscape) {
            Row(Modifier.fillMaxSize().padding(horizontal = gap), verticalAlignment = Alignment.CenterVertically) {
                poster(Modifier.weight(1f).fillMaxHeight())
                controls(Modifier.weight(1f).padding(start = gap))
            }
        } else {
            Column(Modifier.fillMaxSize().padding(top = gap)) {
                poster(Modifier.weight(1f).fillMaxWidth().padding(horizontal = gap))
                Spacer(Modifier.height(gap - 3.dp))
                controls(Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun RowScope.SecondaryAction(label: String, icon: Int, enabled: Boolean, action: () -> Unit) {
    OutlinedButton(
        onClick = action, enabled = enabled, modifier = Modifier.weight(1f).height(48.dp),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, Color(0xFF395568).copy(alpha = if (enabled) 1f else .4f)),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = Color(0xFF172C3B), disabledContainerColor = Color(0x66172C3B),
            contentColor = AccentColor, disabledContentColor = AccentColor.copy(alpha = .4f)),
        contentPadding = PaddingValues(horizontal = 4.dp),
    ) {
        WebsiteIcon(icon, null, LocalContentColor.current, 19)
        Text(label, Modifier.padding(start = 6.dp))
    }
}

@Composable
private fun DiscoverPoster(
    anime: AnimeSummary, modifier: Modifier, stamp: Reaction?, readyToRelease: Boolean, notice: String?,
    allowed: (Reaction) -> Boolean, details: (String) -> Unit, showGuide: () -> Unit,
) {
    val shape = RoundedCornerShape(21.dp)
    BoxWithConstraints(modifier.clip(shape).background(Color(0xFF152E40))
        .border(if (stamp == null) 1.dp else 3.dp, stamp?.tone ?: LineColor, shape).testTag("poster")) {
        val tiny = maxHeight < 285.dp
        val narrow = maxWidth < 325.dp
        val enlarged = LocalDensity.current.fontScale > 1.2f
        val footer = if (tiny) 40.dp else if (enlarged) 84.dp else 70.dp
        if (anime.image != null) {
            AsyncImage(model = anime.image, contentDescription = null,
                modifier = Modifier.fillMaxSize().padding(bottom = footer), alignment = Alignment.BottomCenter,
                contentScale = ContentScale.Crop)
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            0f to Color.Transparent, .40f to Color.Transparent, .72f to Color(0xC80A1623), .86f to Color(0xFF0A1623))))
        if (!BuildCatalog.isFixture) {
            Box(Modifier.align(Alignment.TopEnd).padding(6.dp).height(46.dp)
                .clickable(role = Role.Button) { details("Trailers") }, contentAlignment = Alignment.Center) {
                Row(Modifier.background(Color(0xDF07111D), CircleShape).border(1.dp, Color(0x62FFFFFF), CircleShape)
                    .padding(horizontal = 11.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    WebsiteIcon(R.drawable.ic_play, null, Color.White, 15)
                    Text("Trailer", Modifier.padding(start = 5.dp), fontSize = 12.sp, lineHeight = 16.sp,
                        color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
        }
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = if (narrow) 12.dp else 16.dp)) {
            Text(anime.title, fontSize = (if (narrow || tiny) 22 else 27).sp, lineHeight = (if (narrow || tiny) 25 else 31).sp,
                maxLines = if (tiny || enlarged) 1 else 2, overflow = TextOverflow.Ellipsis,
                color = Color.White, fontWeight = FontWeight.ExtraBold, letterSpacing = (-.45).sp)
            if (!tiny) Text(facts(anime), modifier = Modifier.padding(top = 5.dp), fontSize = 13.sp, lineHeight = 18.sp,
                fontWeight = FontWeight.Medium, color = Color(0xFFCDDFED), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!tiny && !enlarged) PosterTags(anime)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.heightIn(min = 48.dp).clickable(role = Role.Button) { details("Synopsis") },
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(if (enlarged) "Details" else "More details", fontWeight = FontWeight.Bold,
                        color = AccentColor, fontSize = 14.sp, letterSpacing = 0.sp)
                    WebsiteIcon(R.drawable.ic_chevron, null, AccentColor, 16)
                }
                Row(Modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClick = showGuide),
                    verticalAlignment = Alignment.CenterVertically) {
                    WebsiteIcon(R.drawable.ic_swipe, null, MutedColor, 16)
                    Text("Swipe guide", Modifier.padding(start = 5.dp), fontSize = 12.sp,
                        color = Color(0xFFC3D6E5), fontWeight = FontWeight.Medium, letterSpacing = 0.sp)
                }
            }
        }
        if (stamp != null) {
            val canConfirm = readyToRelease && allowed(stamp)
            Surface(modifier = Modifier.align(Alignment.Center), color = Color(0xF2081621), shape = RoundedCornerShape(20.dp),
                border = if (canConfirm) BorderStroke(2.dp, stamp.tone) else null) {
                Column(Modifier.padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    WebsiteIcon(stamp.icon, null, stamp.tone, 32)
                    Text(stamp.label, color = stamp.tone, fontWeight = FontWeight.Bold, fontSize = 19.sp)
                    Text(when {
                        !allowed(stamp) -> "Not yet aired"
                        canConfirm -> "Release to confirm"
                        else -> "Keep swiping"
                    }, fontSize = 12.sp, color = Color.White)
                }
            }
        } else if (!notice.isNullOrBlank()) {
            Text(notice, Modifier.padding(10.dp).background(Color(0xED0A1927), CircleShape)
                .padding(horizontal = 10.dp, vertical = 7.dp), fontSize = 12.sp, color = AccentColor)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PosterTags(anime: AnimeSummary) {
    val groups = remember(anime) { anime.tagGroups() }
    FlowRow(Modifier.fillMaxWidth().padding(top = 9.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), maxLines = 1) {
        listOf("Audience", "Genres", "Themes").forEach { group ->
            val (bg, fg) = when (group) {
                "Audience" -> Color(0xFF183B38) to Color(0xFFB7EBD3)
                "Themes" -> Color(0xFF342E4D) to Color(0xFFDFD1FA)
                else -> Color(0xFF1B394A) to Color(0xFFB7E6F9)
            }
            groups[group].orEmpty().take(if (group == "Genres") 2 else 1).forEach { name ->
                Text(name, Modifier.background(bg, CircleShape).padding(horizontal = 9.dp, vertical = 4.dp),
                    color = fg, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, lineHeight = 15.sp, letterSpacing = 0.sp)
            }
        }
    }
}
