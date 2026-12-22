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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.*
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
import kotlinx.coroutines.launch
import androidx.compose.animation.core.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.draw.clipToBounds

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
    onSwipe: (Long, Reaction) -> Unit,
    onUndo: () -> Unit,
    onRetry: () -> Unit,
    onSkip: (Long) -> Unit,
    onLoadMore: () -> Unit,
    layer: ChoiceOverlay,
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

    var playing by remember(anime.id) { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(playing) { playing = false }
    var origin by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    val unreleased = anime.status == "not_yet_aired"
    fun allowed(choice: Reaction) = !unreleased || choice == Reaction.Watch || choice == Reaction.Nope
    var exited by remember(anime.id) { mutableStateOf(false) }
    LaunchedEffect(state.busy) { if (!state.busy) exited = false }
    val swipe by rememberUpdatedState(onSwipe)
    val scope = rememberCoroutineScope()
    var settling by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    DisposableEffect(anime.id, swiping, state.busy) {
        onDispose {
            settling?.cancel()
            layer.motion = null
            layer.preview = null
        }
    }
    // Keep pointer coordinates stable while the whole panel moves underneath.
    val gestures = Modifier.pointerInput(anime.id, swiping, state.busy, playing) {
        if (state.busy) return@pointerInput
        val threshold = swipeThreshold(density)
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (settling?.isActive == true) {
                down.consume()
                return@awaitEachGesture
            }
            val viewport = Rect(origin, origin + Offset(size.width.toFloat(), size.height.toFloat()))
            val initial = SwipeMotion(viewport, layer.bounds.toMap())
            // Drags across the video rate this title. Leave the player's seek area alone.
            val poster = initial.anchors["poster"]
            val point = down.position + origin
            if (playing && poster != null && poster.contains(point) &&
                (!swiping || point.y >= poster.bottom - 76.dp.toPx())) return@awaitEachGesture
            var dragging = false
            var cancelled = false
            var released: Reaction? = null
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val pointer = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (event.changes.size != 1 || pointer.isConsumed) cancelled = true
                    val delta = pointer.position - down.position
                    if (delta.getDistance() > viewConfiguration.touchSlop) dragging = true
                    if (dragging || cancelled) event.changes.forEach { it.consume() }
                    val moving = swiping && dragging && !cancelled
                    val choice = if (moving) swipeChoice(delta.x, delta.y, threshold) else null
                    if (moving) layer.motion = initial.copy(delta = delta)
                    if (dragging || cancelled) layer.preview = choice?.let {
                        Preview(it.label, if (allowed(it)) "Release to confirm" else "Not yet aired")
                    }
                    if (!pointer.pressed) {
                        released = choice?.takeIf(::allowed)
                        break
                    }
                }
            } finally {
                val from = layer.motion
                val action = released
                if (action == null) layer.preview = null
                if (from != null) {
                    val target = when (action) {
                        Reaction.Good -> Offset(-viewport.width, 0f)
                        Reaction.Bad -> Offset(viewport.width, 0f)
                        Reaction.Watch -> Offset(0f, -viewport.height)
                        Reaction.Nope -> Offset(0f, viewport.height)
                        null -> Offset.Zero
                    }
                    settling = scope.launch {
                        val exit = action != null
                        animate(0f, 1f, animationSpec = tween(if (exit) 160 else 180,
                            easing = if (exit) FastOutLinearInEasing else LinearOutSlowInEasing)) { fraction, _ ->
                            layer.motion = from.copy(delta = from.delta + (target - from.delta) * fraction,
                                opacity = if (exit) 1f - fraction else 1f)
                        }
                        layer.preview = null
                        if (action != null) {
                            exited = true
                            swipe(anime.id, action)
                        }
                        layer.motion = null
                    }
                }
            }
        }
    }
    var notice by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(state.message, anime.id) {
        notice = state.message
        delay(1200)
        notice = null
    }
    BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInRoot() }.then(gestures).clipToBounds().testTag("discover-panel")) {
        // Scaffold insets can leave a short portrait phone wider than its content height.
        val landscape = maxWidth >= 460.dp && maxWidth > maxHeight * 1.2f
        val compact = maxHeight < 530.dp || maxWidth < 355.dp
        val gap = if (compact) 8.dp else 13.dp
        val controls = @Composable { modifier: Modifier ->
            Column(modifier.background(Color(0xEC0B1B2A)),
                horizontalAlignment = Alignment.CenterHorizontally) {
                HorizontalDivider(color = Color(0xFF425F71))
                Row(Modifier.fillMaxWidth().padding(horizontal = 5.dp).padding(top = if (compact) 2.dp else 5.dp)) {
                    Reaction.entries.forEach { choice ->
                        val enabled = allowed(choice) && !state.busy
                        val highlight = layer.preview?.action == choice.label
                        Column(Modifier.weight(1f).then(layer.locate(choice.label)).clip(RoundedCornerShape(12.dp)).clickable(enabled = enabled,
                            role = Role.Button) {
                                onReact(anime.id, choice)
                            }.padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.size(if (compact) 56.dp else 62.dp)
                                .then(if (highlight) Modifier.border(2.dp, choice.tone, CircleShape) else Modifier)
                                .padding(4.dp).background(if (allowed(choice)) choice.tone else LineColor, CircleShape),
                                contentAlignment = Alignment.Center) {
                                WebsiteIcon(choice.icon, null, HeaderColor, if (compact) 23 else 26)
                            }
                            Text(choice.label, fontSize = (if (compact) 11 else 12).sp, lineHeight = 15.sp,
                                fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp, textAlign = TextAlign.Center,
                                color = if (highlight) choice.tone else if (allowed(choice)) Color.White else MutedColor)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(top = 1.dp, bottom = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    SecondaryAction(layer, "Undo", R.drawable.ic_undo, state.canUndo && !state.busy, onUndo)
                    SecondaryAction(layer, "Skip", R.drawable.ic_skip, !state.busy) { onSkip(anime.id) }
                }
            }
        }
        val poster = @Composable { modifier: Modifier ->
            DiscoverPoster(anime, modifier.then(layer.locate("poster")), notice, state.reactions.size,
                playing, { playing = it }, { onDetails(anime, it) }, showGuide)
        }
        val moving = Modifier.fillMaxSize().then(layer.moving())
            .then(if (exited && state.busy) Modifier.alpha(0f) else Modifier)
        if (landscape) {
            Row(moving.padding(horizontal = gap), verticalAlignment = Alignment.CenterVertically) {
                poster(Modifier.weight(1f).fillMaxHeight())
                controls(Modifier.weight(1f).padding(start = gap))
            }
        } else {
            Column(moving.padding(top = gap)) {
                poster(Modifier.weight(1f).fillMaxWidth().padding(horizontal = gap))
                Spacer(Modifier.height(gap - 3.dp))
                controls(Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun RowScope.SecondaryAction(layer: ChoiceOverlay, label: String, icon: Int, enabled: Boolean, action: () -> Unit) {
    OutlinedButton(
        onClick = action, enabled = enabled, modifier = Modifier.weight(1f).then(layer.locate(label)).height(48.dp),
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
    anime: AnimeSummary, modifier: Modifier, notice: String?,
    reactionCount: Int, playing: Boolean, setPlaying: (Boolean) -> Unit,
    details: (String) -> Unit, showGuide: () -> Unit,
) {
    val shape = RoundedCornerShape(21.dp)
    BoxWithConstraints(modifier.clip(shape).background(Color(0xFF152E40))
        .border(1.dp, LineColor, shape).testTag("poster")) {
        if (playing) {
            if (maxHeight < 256.dp || maxWidth < 200.dp) {
                androidx.compose.ui.window.Dialog(
                    onDismissRequest = { setPlaying(false) },
                    properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
                ) { TrailerPanel(anime.id) { setPlaying(false) } }
            } else TrailerPanel(anime.id) { setPlaying(false) }
            return@BoxWithConstraints
        }
        val tiny = maxHeight < 285.dp
        val narrow = maxWidth < 325.dp
        val tight = maxWidth < 270.dp
        val enlarged = LocalDensity.current.fontScale > 1.2f
        val footer = if (tiny) 40.dp else if (enlarged) 84.dp else 70.dp
        if (anime.image != null) {
            AsyncImage(model = anime.image, contentDescription = null,
                modifier = Modifier.fillMaxSize().padding(bottom = footer), alignment = Alignment.BottomCenter,
                contentScale = ContentScale.Crop)
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            0f to Color.Transparent, .40f to Color.Transparent, .72f to Color(0xC80A1623), .86f to Color(0xFF0A1623))))
        Box(Modifier.align(Alignment.TopStart).padding(6.dp).height(46.dp),
            contentAlignment = Alignment.Center) {
            Row(Modifier.background(Color(0xDF07111D), CircleShape)
                .border(1.dp, Color(0x62FFFFFF), CircleShape).padding(horizontal = 10.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                WebsiteIcon(R.drawable.ic_shuffle, null, AccentColor, 15)
                Text(when {
                    tight || enlarged || (narrow && reactionCount > 999) -> reactionCount.toString()
                    reactionCount == 1 -> "1 reaction"
                    else -> "$reactionCount reactions"
                },
                    color = Color(0xFFD2E8F3), fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        if (!BuildCatalog.isFixture) {
            Box(Modifier.align(Alignment.TopEnd).padding(6.dp).height(46.dp)
                .clickable(role = Role.Button) { setPlaying(true) }, contentAlignment = Alignment.Center) {
                Row(Modifier.background(Color(0xDF07111D), CircleShape).border(1.dp, Color(0x62FFFFFF), CircleShape)
                    .padding(horizontal = 11.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    WebsiteIcon(R.drawable.ic_play, null, Color.White, 15)
                    Text("Watch trailer", Modifier.padding(start = 5.dp), fontSize = 12.sp, lineHeight = 16.sp,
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
                    Text(if (tight || enlarged) "Details" else "More details", fontWeight = FontWeight.Bold,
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
        if (!notice.isNullOrBlank()) {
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
