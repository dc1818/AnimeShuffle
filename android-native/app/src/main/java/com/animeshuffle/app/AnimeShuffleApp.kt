package com.animeshuffle.app

import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.animeshuffle.app.data.ReactionRow
import com.animeshuffle.app.data.ImportedTitle
import com.animeshuffle.app.data.WatchlistBackup
import com.animeshuffle.app.domain.AnimeSummary
import com.animeshuffle.app.domain.Reaction
import com.animeshuffle.app.domain.swipeChoice
import coil3.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val CanvasColor = Color(0xFF101826)
private val HeaderColor = Color(0xFF0C161F)
private val PanelColor = Color(0xFF0E1B25)
private val AccentColor = Color(0xFF95D9EF)
private val LineColor = Color(0xFF304A58)
private val MutedColor = Color(0xFFAEBCCB)

@Composable
fun AnimeShuffleTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = AccentColor, onPrimary = Color(0xFF102739),
            background = CanvasColor, surface = PanelColor, surfaceContainer = PanelColor,
            onSurface = Color(0xFFEFF4F8), onSurfaceVariant = Color(0xFFAEBCCB),
        ),
        content = content,
    )
}

@Composable
fun AnimeShuffleApp(viewModel: ShuffleViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route ?: "discover"
    var showSettings by remember { mutableStateOf(false) }
    Scaffold(
        topBar = {
            Surface(color = HeaderColor) {
                Column(Modifier.statusBarsPadding().fillMaxWidth().padding(horizontal = 12.dp)) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        Image(painterResource(R.drawable.brand_logo), contentDescription = null, Modifier.size(44.dp, 36.dp), contentScale = ContentScale.Fit)
                        Text(buildAnnotatedString {
                            append("Anime ")
                            withStyle(SpanStyle(color = AccentColor)) { append("Shuffle") }
                        }, fontSize = 20.sp, lineHeight = 24.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
                        IconButton(onClick = { showSettings = true }) {
                            WebsiteIcon(R.drawable.ic_settings, "Settings", AccentColor, 22)
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        listOf("discover" to "Discover", "watchlist" to "Watchlist", "recommendations" to "Recommendations").forEach { (destination, label) ->
                            val selected = route == destination
                            val shape = RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp)
                            Box(
                                Modifier.weight(if (destination == "recommendations") 1.45f else 1f)
                                    .heightIn(min = 42.dp)
                                    .clip(shape)
                                    .background(if (selected) Color(0xFF193643) else Color.Transparent)
                                    .border(1.dp, if (selected) Color(0xFF26748D) else Color.Transparent, shape)
                                    .selectable(selected = selected, onClick = {
                                        if (route != destination) nav.navigate(destination) {
                                            popUpTo("discover") { saveState = true }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    }).testTag(destination),
                                contentAlignment = Alignment.Center,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(label, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold,
                                        color = if (selected) Color(0xFFF4FBFF) else Color(0xFFBFCAD8))
                                    if (destination == "watchlist" && state.watchlist.isNotEmpty()) {
                                        Text(state.watchlist.size.toString(), fontSize = 10.sp, lineHeight = 13.sp, color = AccentColor)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            Image(painterResource(R.drawable.twilight_riverside), contentDescription = null,
                contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(CanvasColor.copy(alpha = .65f)))
            NavHost(navController = nav, startDestination = "discover", modifier = Modifier.fillMaxSize()) {
                composable("discover") {
                    DiscoverScreen(state, viewModel::react, viewModel::undo, viewModel::initialize,
                        viewModel::skip, viewModel::loadMore, viewModel::details)
                }
                composable("watchlist") {
                    WatchlistScreen(state, viewModel::undo, viewModel::details, viewModel::importWatchlist)
                }
                composable("recommendations") {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Recommendations", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text("${state.reactions.size} / 50 reactions", color = AccentColor)
                        Text("Personalized recommendations are still being connected in this development build.", color = MutedColor)
                        Button(onClick = { nav.navigate("discover") { popUpTo("discover") { inclusive = true } } }) { Text("Discover more titles") }
                    }
                }
            }
        }
    }
    state.detail?.let { anime ->
        AlertDialog(onDismissRequest = viewModel::closeDetails,
            title = { Text(anime.title) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(facts(anime), color = MutedColor)
                    if (anime.genres.isNotBlank()) Text(anime.genres, color = AccentColor)
                    Text(anime.synopsis.ifBlank { "Synopsis unavailable." })
                }
            },
            confirmButton = { TextButton(onClick = viewModel::closeDetails) { Text("Close") } },
        )
    }
    if (showSettings) {
        AlertDialog(onDismissRequest = { showSettings = false }, title = { Text("Settings") },
            text = { Text("Account & MyAnimeList synchronization is still being connected. Saves in this build are stored on this device.") },
            confirmButton = { TextButton(onClick = { showSettings = false }) { Text("Done") } })
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun DiscoverScreen(
    state: ShuffleState,
    onReact: (Long, Reaction) -> Unit,
    onUndo: () -> Unit,
    onRetry: () -> Unit,
    onSkip: (Long) -> Unit,
    onLoadMore: () -> Unit,
    onDetails: (AnimeSummary) -> Unit,
) {
    val anime = state.current
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = 30.dp), horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically) {
            WebsiteIcon(R.drawable.ic_shuffle, null, AccentColor, 16)
            Spacer(Modifier.width(6.dp))
            Text(if (BuildCatalog.isFixture) "Offline development preview" else "Discover preview", color = AccentColor, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(8.dp))
            Text("${state.reactions.size} reactions", color = MutedColor, fontSize = 11.sp, lineHeight = 15.sp)
        }
        when {
            !state.ready -> {
                if (state.busy) CircularProgressIndicator()
                else Button(onClick = onRetry) { Text("Retry") }
            }
            anime == null -> {
                if (state.catalogBusy) CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
                else {
                    Text(state.catalogMessage ?: if (BuildCatalog.isFixture) "You’ve reached the end of the preview catalog."
                        else "No eligible titles on this page.", color = MutedColor)
                    if (!BuildCatalog.isFixture && state.nextOffset != null) Button(onClick = onLoadMore) {
                        Text(if (state.catalogMessage != null) "Retry" else "Load more titles")
                    }
                }
            }
            else -> key(anime.id) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = PanelColor),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, LineColor),
                ) {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0xFF405560), Color(0xFF1D2D37)))),
                            horizontalArrangement = Arrangement.Center) {
                            Poster(anime, !state.busy) { onReact(anime.id, it) }
                        }
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text("Swipe the artwork", modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
                                fontSize = 11.sp, lineHeight = 14.sp, color = MutedColor)
                            Text(anime.title, fontSize = 21.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(facts(anime), color = MutedColor, fontSize = 13.sp, lineHeight = 18.sp)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Audience", color = MutedColor, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.width(80.dp))
                                Text(anime.audience, color = MutedColor, fontSize = 12.sp, lineHeight = 16.sp)
                            }
                            if (anime.genres.isNotBlank()) {
                                Row {
                                    Text("Genres", fontSize = 12.sp, lineHeight = 16.sp, color = MutedColor, modifier = Modifier.width(80.dp))
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        anime.genres.split(" · ").take(6).forEach { genre ->
                                            Surface(color = Color(0xFF193643), shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, LineColor)) {
                                                Text(genre, modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp), fontSize = 11.sp, lineHeight = 14.sp, color = Color(0xFFC1E0EF))
                                            }
                                        }
                                    }
                                }
                            }
                            Text(anime.synopsis.ifBlank { "Synopsis unavailable." }, color = Color(0xFFD0DBE4),
                                fontSize = 14.sp, lineHeight = 20.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
                            OutlinedButton(onClick = { onDetails(anime) }, modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                                shape = RoundedCornerShape(8.dp), border = BorderStroke(1.dp, Color(0xFF526F80))) {
                                WebsiteIcon(R.drawable.ic_info, null, AccentColor, 18)
                                Spacer(Modifier.width(6.dp))
                                Text("More details", color = AccentColor, fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.width(6.dp))
                                WebsiteIcon(R.drawable.ic_chevron, null, AccentColor, 16)
                            }
                            val seenEnabled = !state.busy && anime.status != "not_yet_aired"
                            Text("Seen it", color = MutedColor, fontSize = 12.sp, lineHeight = 16.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ReactionButton(Reaction.Good, seenEnabled, Modifier.weight(1f)) { onReact(anime.id, Reaction.Good) }
                                ReactionButton(Reaction.Bad, seenEnabled, Modifier.weight(1f)) { onReact(anime.id, Reaction.Bad) }
                            }
                            Text("Not seen it", color = MutedColor, fontSize = 12.sp, lineHeight = 16.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ReactionButton(Reaction.Watch, !state.busy, Modifier.weight(1f)) { onReact(anime.id, Reaction.Watch) }
                                ReactionButton(Reaction.Nope, !state.busy, Modifier.weight(1f)) { onReact(anime.id, Reaction.Nope) }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                SecondaryButton("Undo", R.drawable.ic_undo, state.canUndo && !state.busy, Modifier.weight(1f), onUndo)
                                SecondaryButton("Skip", R.drawable.ic_skip, !state.busy, Modifier.weight(1f)) { onSkip(anime.id) }
                            }
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text(state.message.orEmpty(), Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (anime == null) TextButton(onClick = onUndo, enabled = state.canUndo && !state.busy) { Text("Undo") }
        }
    }
}

@Composable
private fun Poster(anime: AnimeSummary, enabled: Boolean, onReact: (Reaction) -> Unit) {
    var drag by remember { mutableStateOf(Offset.Zero) }
    var stamp by remember { mutableStateOf<Reaction?>(null) }
    val latestReact by rememberUpdatedState(onReact)
    val colors = listOf(
        listOf(Color(0xFF354C70), Color(0xFF758EAF)),
        listOf(Color(0xFF62465C), Color(0xFFB17172)),
        listOf(Color(0xFF31575D), Color(0xFF73A8A3)),
    )
    Box(
        Modifier.height(145.dp).aspectRatio(anime.coverRatio)
            .then(if (anime.image == null) Modifier.background(Brush.verticalGradient(colors[(anime.id % colors.size).toInt()])) else Modifier)
            .testTag("poster")
            .pointerInput(anime.id, enabled) {
                if (!enabled) return@pointerInput
                val threshold = 72.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown()
                    var cancelled = false
                    drag = Offset.Zero
                    stamp = null
                    try {
                        do {
                            val event = awaitPointerEvent()
                            val pointer = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (event.changes.any { it.id != down.id && it.pressed } || pointer.isConsumed) {
                                cancelled = true
                            }
                            if (!cancelled) {
                                drag = pointer.position - down.position
                                stamp = swipeChoice(drag.x, drag.y, threshold)
                                if (drag.getDistance() > viewConfiguration.touchSlop) pointer.consume()
                            }
                        } while (pointer.pressed)
                        if (!cancelled) stamp?.let(latestReact)
                    } finally {
                        drag = Offset.Zero
                        stamp = null
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        if (anime.image != null) AsyncImage(model = anime.image, contentDescription = anime.title,
            contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
        else Text(anime.title, modifier = Modifier.padding(12.dp), color = Color.White,
            style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, fontWeight = FontWeight.SemiBold)
        stamp?.let {
            Surface(color = Color(0xEB0C161F), shape = RoundedCornerShape(8.dp)) {
                Text(it.label, color = Color.White, modifier = Modifier.padding(8.dp), fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun ReactionButton(reaction: Reaction, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val color = when (reaction) {
        Reaction.Good -> Color(0xFF68EDB4)
        Reaction.Bad -> Color(0xFFFF798E)
        Reaction.Watch -> Color(0xFF67CAFA)
        Reaction.Nope -> Color(0xFFC7A4F2)
    }
    val icon = when (reaction) {
        Reaction.Good -> R.drawable.ic_thumbup
        Reaction.Bad -> R.drawable.ic_thumbdown
        Reaction.Watch -> R.drawable.ic_bookmark
        Reaction.Nope -> R.drawable.ic_ban
    }
    Button(onClick = onClick, enabled = enabled, modifier = modifier.heightIn(min = 44.dp),
        shape = RoundedCornerShape(10.dp), contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Color(0xFF082033))) {
        WebsiteIcon(icon, null, LocalContentColor.current, 20)
        Spacer(Modifier.width(5.dp))
        Text(reaction.label, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun SecondaryButton(label: String, icon: Int, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, enabled = enabled, modifier = modifier.heightIn(min = 42.dp),
        shape = RoundedCornerShape(8.dp), border = BorderStroke(1.dp, LineColor)) {
        WebsiteIcon(icon, null, LocalContentColor.current, 18)
        Spacer(Modifier.width(6.dp))
        Text(label)
    }
}

@Composable
private fun WebsiteIcon(id: Int, description: String?, tint: Color, size: Int) {
    Icon(painterResource(id), description, modifier = Modifier.size(size.dp), tint = tint)
}

private fun facts(anime: AnimeSummary): String =
    listOfNotNull(anime.year.takeIf { it > 0 }?.toString(), anime.format.takeIf { it.isNotBlank() },
        anime.episodes.takeIf { it > 0 }?.let { "$it episodes" }).joinToString(" · ")

@Composable
private fun WatchlistScreen(state: ShuffleState, onUndo: () -> Unit, onDetails: (AnimeSummary) -> Unit,
                            onImport: (List<ImportedTitle>) -> Unit) {
    val rows = state.watchlist
    val titles = state.titles
    val ready = state.ready
    val undoEnabled = state.canUndo && !state.busy
    var transferOpen by remember { mutableStateOf(false) }
    var pendingImport by remember { mutableStateOf<List<ImportedTitle>?>(null) }
    var transferMessage by remember { mutableStateOf<String?>(null) }
    var fileBusy by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val importFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            fileBusy = true
            scope.launch {
                try {
                    pendingImport = withContext(Dispatchers.IO) {
                        requireNotNull(context.contentResolver.openInputStream(uri)).use(WatchlistBackup::read)
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    transferMessage = "Choose a valid Anime Shuffle JSON backup under 5 MB."
                } finally { fileBusy = false }
            }
        }
    }
    val exportFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            fileBusy = true
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { output ->
                            output.write(WatchlistBackup.export(rows).toByteArray(Charsets.UTF_8))
                        }
                    }
                    transferMessage = "Watchlist exported"
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    transferMessage = "Could not export the Watchlist."
                } finally { fileBusy = false }
            }
        }
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text("Watchlist", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
            Text(if (ready) "${rows.size} saved on this device" else "Opening local storage…",
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (undoEnabled) TextButton(onClick = onUndo) { Text("Undo last choice") }
            if (!BuildCatalog.isFixture && ready) {
                TextButton(onClick = { transferOpen = !transferOpen }) {
                    Text(if (transferOpen) "Hide import / export" else "Import / export")
                }
                if (transferOpen) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Move saved titles between the website and Android with an Anime Shuffle JSON backup.", color = MutedColor, fontSize = 13.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { importFile.launch(arrayOf("*/*")) },
                            enabled = !fileBusy && !state.busy) { Text("Import") }
                        OutlinedButton(onClick = { exportFile.launch("anime-shuffle-watchlist.json") },
                            enabled = !fileBusy && !state.busy && rows.isNotEmpty()) { Text("Export") }
                    }
                    transferMessage?.let { Text(it, color = AccentColor) }
                    state.message?.let { Text(it, color = MutedColor) }
                }
            }
            if (ready && rows.isEmpty()) Text("Save a title in Discover to see it here.", Modifier.padding(top = 16.dp))
        }
        items(rows, key = { it.animeId }) { row ->
            val anime = titles.firstOrNull { it.id == row.animeId } ?: AnimeSummary(row.animeId, row.title, row.format, row.episodes, row.status, "", .72f)
            Card(colors = CardDefaults.cardColors(containerColor = PanelColor), shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, LineColor)) {
                Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (anime.image != null) AsyncImage(model = anime.image, contentDescription = null,
                        modifier = Modifier.width(76.dp).aspectRatio(.72f), contentScale = ContentScale.Fit)
                    else Box(Modifier.width(76.dp).aspectRatio(.72f).clip(RoundedCornerShape(6.dp))
                        .background(Color(0xFF304A58)), contentAlignment = Alignment.Center) {
                        WebsiteIcon(R.drawable.ic_bookmark, null, AccentColor, 24)
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(row.title, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Text(facts(anime), color = MutedColor, fontSize = 12.sp)
                        Text("Would watch", color = AccentColor, fontSize = 12.sp)
                        OutlinedButton(onClick = { onDetails(anime) }, shape = RoundedCornerShape(8.dp)) {
                            Text("More details", fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
    pendingImport?.let { entries ->
        val known = state.reactions.map { it.animeId }.toSet()
        val fresh = entries.distinctBy { it.id }.filter { it.id !in known }
        AlertDialog(onDismissRequest = { pendingImport = null },
            title = { Text("Restore a saved list") },
            text = { Text("${fresh.size} new titles to add · ${entries.size - fresh.size} duplicates or existing choices skipped.") },
            confirmButton = { TextButton(onClick = {
                onImport(fresh)
                pendingImport = null
                transferMessage = null
            }, enabled = fresh.isNotEmpty() && !state.busy) { Text("Import ${fresh.size} titles") } },
            dismissButton = { TextButton(onClick = { pendingImport = null }) { Text("Cancel") } })
    }
}
