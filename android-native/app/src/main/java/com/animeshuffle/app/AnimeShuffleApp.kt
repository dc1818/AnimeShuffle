package com.animeshuffle.app

import androidx.core.content.edit
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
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

internal val CanvasColor = Color(0xFF101826)
internal val HeaderColor = Color(0xFF0C161F)
internal val PanelColor = Color(0xFF0E1B25)
internal val AccentColor = Color(0xFF94DCEF)
internal val LineColor = Color(0xFF304A58)
internal val MutedColor = Color(0xFFAEBCCB)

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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AnimeShuffleApp(viewModel: ShuffleViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val nav = rememberNavController()
    val context = LocalContext.current
    val preferences = remember(context) { context.getSharedPreferences("app-settings", 0) }
    var swiping by remember { mutableStateOf(preferences.getBoolean("swipe", true)) }
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route ?: "discover"
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var initialTab by rememberSaveable { mutableStateOf("Synopsis") }
    fun showAnime(anime: AnimeSummary, tab: String) {
        initialTab = tab
        viewModel.details(anime)
    }
    Scaffold(
        topBar = {
            Surface(color = HeaderColor) {
                Column(Modifier.statusBarsPadding().fillMaxWidth().padding(horizontal = 12.dp)) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        Image(painterResource(R.drawable.brand_logo), contentDescription = null, Modifier.size(44.dp, 36.dp), contentScale = ContentScale.Fit)
                        Text(buildAnnotatedString {
                            append("Anime ")
                            withStyle(SpanStyle(color = AccentColor)) { append("Shuffle") }
                        }, fontSize = 19.sp, lineHeight = 22.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
                        IconButton(onClick = { showSettings = true }) {
                            Box(Modifier.size(36.dp).border(1.dp, LineColor, RoundedCornerShape(50)),
                                contentAlignment = Alignment.Center) {
                                WebsiteIcon(R.drawable.ic_link, "Account and MyAnimeList", AccentColor, 18)
                            }
                        }
                        IconButton(onClick = { showSettings = true }) {
                            WebsiteIcon(R.drawable.ic_settings, "Settings", AccentColor, 22)
                        }
                    }
                    val largeText = LocalDensity.current.fontScale > 1.15f
                    FlowRow(Modifier.fillMaxWidth(), maxItemsInEachRow = if (largeText) 2 else 3,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        listOf("discover" to "Discover", "watchlist" to "Watchlist", "recommendations" to "Recommendations").forEach { (destination, label) ->
                            val selected = route == destination
                            val shape = RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp)
                            Box(
                                Modifier.weight(if (destination == "recommendations") 1.5f else 1f)
                                    .heightIn(min = 40.dp)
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
                                    Text(label, fontSize = 11.5.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold,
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
            Box(Modifier.fillMaxSize().background(CanvasColor.copy(alpha = .37f)))
            NavHost(navController = nav, startDestination = "discover", modifier = Modifier.fillMaxSize()) {
                composable("discover") {
                    DiscoverScreen(state, viewModel::react, viewModel::undo, viewModel::initialize,
                        viewModel::skip, viewModel::loadMore, swiping, ::showAnime)
                }
                composable("watchlist") {
                    WatchlistScreen(state, viewModel::undo, ::showAnime, viewModel::importWatchlist)
                }
                composable("recommendations") {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val count = state.reactions.size
                        Text("KEEP DISCOVERING", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MutedColor, letterSpacing = 1.sp)
                        Text(if (count < 50) "Your recommendations are getting closer" else "You’ve reached 50 reactions",
                            fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.ExtraBold)
                        Text("Good, Bad, Would watch and Won’t watch all count. Personalized picks aren’t available in this preview yet.",
                            fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
                        Text(if (count < 50) "$count / 50 reactions · ${50 - count} to go" else "$count reactions",
                            fontWeight = FontWeight.Bold)
                        Button(onClick = { nav.popBackStack("discover", false) }, shape = RoundedCornerShape(10.dp)) {
                            Text("Continue discovering", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
    state.detail?.let { anime ->
        key(anime.id) { AnimeDialog(anime, initialTab, viewModel::closeDetails) }
    }
    if (showSettings) {
        Dialog(onDismissRequest = { showSettings = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.widthIn(max = 520.dp).fillMaxWidth(.96f), shape = RoundedCornerShape(10.dp),
                color = PanelColor, border = BorderStroke(1.dp, LineColor)) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Settings", Modifier.weight(1f), fontSize = 21.sp, fontWeight = FontWeight.ExtraBold)
                        IconButton(onClick = { showSettings = false }) { WebsiteIcon(R.drawable.ic_close, "Close", MutedColor, 18) }
                    }
                    HorizontalDivider(color = LineColor)
                    Text("Account & MyAnimeList", fontWeight = FontWeight.Bold, color = AccentColor)
                    Text("Your choices stay on this device. Account and MyAnimeList sync are unavailable in this preview.",
                        fontSize = 14.sp, lineHeight = 21.sp, color = MutedColor)
                    if (!BuildCatalog.isFixture) Text("Use Import / export in Watchlist to transfer a JSON backup.",
                        fontSize = 14.sp, lineHeight = 21.sp, color = MutedColor)
                    HorizontalDivider(color = LineColor)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Swipe on artwork", Modifier.weight(1f), fontWeight = FontWeight.Bold)
                        Switch(checked = swiping, onCheckedChange = {
                            swiping = it
                            preferences.edit { putBoolean("swipe", swiping) }
                        })
                    }
                    Text("Left · Good     Right · Bad\nUp · Would watch     Down · Won’t watch",
                        fontSize = 14.sp, lineHeight = 22.sp, color = MutedColor)
                    Button(onClick = { showSettings = false }, shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.align(Alignment.End)) { Text("Done") }
                }
            }
        }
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
    swiping: Boolean,
    onDetails: (AnimeSummary, String) -> Unit,
) {
    val anime = state.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val short = maxHeight < 660.dp
        val lines = when {
            maxHeight < 580.dp -> 2
            short -> 3
            else -> 5
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FlowRow(Modifier.fillMaxWidth().heightIn(min = 30.dp), horizontalArrangement = Arrangement.Center,
                verticalArrangement = Arrangement.Center) {
                Row(Modifier.border(1.dp, Color(0xFF49788A), RoundedCornerShape(20.dp))
                    .padding(horizontal = 8.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    WebsiteIcon(R.drawable.ic_shuffle, null, AccentColor, 16)
                    Spacer(Modifier.width(6.dp))
                    Text(if (BuildCatalog.isFixture) "Offline preview" else "Getting to know your taste",
                        color = AccentColor, fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold)
                }
                Text(if (state.reactions.size == 1) "1 reaction" else "${state.reactions.size} reactions",
                    modifier = Modifier.padding(start = 6.dp, top = 5.dp), color = MutedColor, fontSize = 11.sp, lineHeight = 15.sp)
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
                        Column(Modifier.fillMaxWidth()) {
                            Poster(anime, !state.busy, swiping, short, { onDetails(anime, "Trailers") }) { onReact(anime.id, it) }
                            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(if (short) 1.dp else 5.dp)) {
                                TitleBlock(anime)
                                Text(facts(anime), color = MutedColor, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold)
                                TagRows(anime, compact = true)
                                Text(anime.synopsis.ifBlank { "Synopsis unavailable." }, color = Color(0xFFD0DBE4),
                                    modifier = Modifier.padding(vertical = if (short) 3.dp else 6.dp), fontSize = 14.sp, lineHeight = 21.sp,
                                    maxLines = lines, overflow = TextOverflow.Ellipsis)
                                OutlinedButton(onClick = { onDetails(anime, "Synopsis") }, modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                                    colors = ButtonDefaults.outlinedButtonColors(containerColor = Color(0xFF112733)),
                                    shape = RoundedCornerShape(8.dp), border = BorderStroke(1.dp, Color(0xFF526F80))) {
                                    WebsiteIcon(R.drawable.ic_info, null, AccentColor, 18)
                                    Spacer(Modifier.width(6.dp))
                                    Text("More details", fontSize = 13.sp, color = AccentColor, fontWeight = FontWeight.Bold)
                                    Spacer(Modifier.width(6.dp))
                                    WebsiteIcon(R.drawable.ic_chevron, null, AccentColor, 16)
                                }
                                val seenEnabled = !state.busy && anime.status != "not_yet_aired"
                                Text("Seen it", color = MutedColor, fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    ReactionButton(Reaction.Good, seenEnabled, Modifier.weight(1f)) { onReact(anime.id, Reaction.Good) }
                                    ReactionButton(Reaction.Bad, seenEnabled, Modifier.weight(1f)) { onReact(anime.id, Reaction.Bad) }
                                }
                                Text("Not seen it", color = MutedColor, fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold)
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
}

@Composable
private fun Poster(anime: AnimeSummary, enabled: Boolean, swiping: Boolean, short: Boolean, onPlay: () -> Unit, onReact: (Reaction) -> Unit) {
    var drag by remember { mutableStateOf(Offset.Zero) }
    var stamp by remember { mutableStateOf<Reaction?>(null) }
    val latestReact by rememberUpdatedState(onReact)
    val colors = listOf(
        listOf(Color(0xFF354C70), Color(0xFF758EAF)),
        listOf(Color(0xFF62465C), Color(0xFFB17172)),
        listOf(Color(0xFF31575D), Color(0xFF73A8A3)),
    )
    Box(
        Modifier.height(if (short) 100.dp else 150.dp).fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color(0xFF415864), Color(0xFF132935))))
            .then(if (anime.image == null) Modifier.background(Brush.verticalGradient(colors[(anime.id % colors.size).toInt()])) else Modifier)
            .testTag("poster")
            .then(if (BuildCatalog.isFixture) Modifier else Modifier.clickable(enabled = enabled,
                role = Role.Button, onClickLabel = "Show trailers", onClick = onPlay))
            .pointerInput(anime.id, enabled, swiping) {
                if (!enabled || !swiping) return@pointerInput
                val threshold = 72.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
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
        if (!BuildCatalog.isFixture && stamp == null) {
            Box(Modifier.size(54.dp).clip(RoundedCornerShape(50)).background(Color(0xB30A1621))
                .border(1.dp, Color(0x88CAE4F1), RoundedCornerShape(50)), contentAlignment = Alignment.Center) {
                WebsiteIcon(R.drawable.ic_play, null, Color.White, 26)
            }
        }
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
        shape = RoundedCornerShape(8.dp), border = BorderStroke(1.dp, LineColor),
        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 5.dp),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = Color(0xFF152632), contentColor = Color(0xFFEFF4F8))) {
        WebsiteIcon(icon, null, LocalContentColor.current, 18)
        Spacer(Modifier.width(6.dp))
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun WebsiteIcon(id: Int, description: String?, tint: Color, size: Int) {
    Icon(painterResource(id), description, modifier = Modifier.size(size.dp), tint = tint)
}

internal fun facts(anime: AnimeSummary): String =
    listOfNotNull(anime.year.takeIf { it > 0 }?.toString(), anime.format.takeIf { it.isNotBlank() },
        anime.episodes.takeIf { it > 0 }?.let { "$it episodes" }).joinToString(" · ")

@Composable
private fun WatchlistScreen(state: ShuffleState, onUndo: () -> Unit, onDetails: (AnimeSummary, String) -> Unit,
                            onImport: (List<ImportedTitle>) -> Unit) {
    val rows = state.watchlist
    val ready = state.ready
    val undoEnabled = state.canUndo && !state.busy
    var transferOpen by rememberSaveable { mutableStateOf(false) }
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
    var search by rememberSaveable { mutableStateOf("") }
    var order by rememberSaveable { mutableStateOf("Recently saved") }
    var format by rememberSaveable { mutableStateOf("") }
    var sorting by remember { mutableStateOf(false) }
    var filtering by remember { mutableStateOf(false) }
    val catalog = remember(state.titles) { state.titles.associateBy { it.id } }
    val titles = remember(rows, catalog) {
        rows.map { row -> catalog[row.animeId] ?: AnimeSummary(row.animeId, row.title, row.format, row.episodes, row.status, "", .72f) }
    }
    val visible = remember(titles, search, order, format) { savedTitles(titles, search, order, format) }
    val border = BorderStroke(1.dp, Color(0xFF466474))
    val shape = RoundedCornerShape(8.dp)
    val buttonColors = ButtonDefaults.outlinedButtonColors(containerColor = Color(0xFF152630), contentColor = Color(0xFFEFF4F8))
    LazyColumn(
        modifier = Modifier.fillMaxSize().imePadding(),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Watchlist", fontSize = 24.sp, lineHeight = 29.sp, fontWeight = FontWeight.ExtraBold)
                Text(if (ready) "Your saved anime on this device." else "Opening local storage…",
                    fontSize = 13.sp, lineHeight = 18.sp, color = MutedColor)
                Text("Search your watchlist", Modifier.padding(top = 6.dp), fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = MutedColor)
                BasicTextField(value = search, onValueChange = { search = it }, singleLine = true,
                    cursorBrush = SolidColor(AccentColor), textStyle = TextStyle(color = Color.White, fontSize = 15.sp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).background(Color(0xFF112735), shape)
                        .border(1.dp, Color(0xFF76BCE4), shape).padding(horizontal = 12.dp).testTag("search"),
                    decorationBox = { field ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (search.isEmpty()) Text("Search all saved anime by title…", fontSize = 15.sp, color = Color(0xFF95A7B5))
                            field()
                        }
                    })
                Text("Sort by", fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = MutedColor)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.weight(1f)) {
                        OutlinedButton(onClick = { sorting = true }, shape = shape, border = border, colors = buttonColors,
                            modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)) {
                            Text(order, Modifier.weight(1f), fontSize = 14.sp)
                            Icon(painterResource(R.drawable.ic_chevron), null, Modifier.size(16.dp).rotate(90f))
                        }
                        DropdownMenu(expanded = sorting, onDismissRequest = { sorting = false }) {
                            listOf("Recently saved", "Title A–Z", "Fewest episodes").forEach { name ->
                                DropdownMenuItem(text = { Text(name) }, onClick = { order = name; sorting = false })
                            }
                        }
                    }
                    Box {
                        OutlinedButton(onClick = { filtering = true }, shape = shape, border = border, colors = buttonColors,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)) {
                            WebsiteIcon(R.drawable.ic_filter, null, AccentColor, 19)
                            Text(if (format.isBlank()) "Filters" else format, Modifier.padding(start = 6.dp), fontSize = 13.sp)
                        }
                        DropdownMenu(expanded = filtering, onDismissRequest = { filtering = false }) {
                            (listOf("") + titles.map { it.format }.filter(String::isNotBlank).distinct().sorted()).forEach { name ->
                                DropdownMenuItem(text = { Text(name.ifBlank { "All formats" }) }, onClick = { format = name; filtering = false })
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (undoEnabled) TextButton(onClick = onUndo) { Text("Undo", fontSize = 13.sp) }
                    Spacer(Modifier.weight(1f))
                    if (!BuildCatalog.isFixture && ready) {
                        OutlinedButton(onClick = { transferOpen = !transferOpen }, shape = shape, border = border) {
                            Text("Import / export", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            Icon(painterResource(R.drawable.ic_chevron), null, Modifier.size(16.dp).rotate(if (transferOpen) 180f else 0f))
                        }
                    }
                }
                if (transferOpen) Surface(shape = shape, color = PanelColor, border = border) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Save a copy", fontWeight = FontWeight.Bold)
                        Text("Export every saved title as JSON, including titles hidden by filters.", fontSize = 13.sp, color = MutedColor)
                        OutlinedButton(onClick = { exportFile.launch("anime-shuffle-watchlist.json") },
                            shape = shape, border = border, colors = buttonColors, modifier = Modifier.fillMaxWidth(),
                            enabled = !fileBusy && !state.busy && rows.isNotEmpty()) { Text("Export watchlist") }
                        HorizontalDivider(color = LineColor)
                        Text("Restore a saved list", fontWeight = FontWeight.Bold)
                        Text("Choose an Anime Shuffle JSON backup up to 5 MB. Review new titles before adding them.", fontSize = 13.sp, color = MutedColor)
                        OutlinedButton(onClick = { importFile.launch(arrayOf("*/*")) },
                            shape = shape, border = border, colors = buttonColors, modifier = Modifier.fillMaxWidth(),
                            enabled = !fileBusy && !state.busy) { Text("Import watchlist") }
                        transferMessage?.let { Text(it, color = AccentColor) }
                        state.message?.takeIf { it.startsWith("Imported") || it.startsWith("Could not") }?.let { Text(it, color = MutedColor) }
                    }
                }
                Text("${visible.size} of ${rows.size} saved titles", color = MutedColor, fontSize = 12.sp)
                if (ready && rows.isEmpty()) Text("Save a title in Discover to see it here.")
                else if (visible.isEmpty()) TextButton(onClick = { search = ""; format = "" }) { Text("No matches · Clear search and filters") }
            }
        }
        items(visible, key = { it.id }) { anime ->
            Card(colors = CardDefaults.cardColors(containerColor = PanelColor), shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, LineColor)) {
                Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.width(86.dp).aspectRatio(.68f).clip(RoundedCornerShape(5.dp))
                            .background(LineColor).clickable { onDetails(anime, if (anime.image != null) "Trailers" else "Synopsis") },
                            contentAlignment = Alignment.Center) {
                            if (anime.image != null) {
                                AsyncImage(model = anime.image, contentDescription = anime.title, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                Box(Modifier.size(36.dp).background(Color(0xB3091724), RoundedCornerShape(50)), contentAlignment = Alignment.Center) {
                                    WebsiteIcon(R.drawable.ic_play, "Show trailers", Color.White, 17)
                                }
                            } else WebsiteIcon(R.drawable.ic_bookmark, "Details", AccentColor, 24)
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            TitleBlock(anime, small = true)
                            Text(facts(anime), color = MutedColor, fontSize = 12.sp, lineHeight = 16.sp)
                            val minutes = anime.minutes.toLong() * anime.episodes
                            if (minutes > 0) Text("~${minutes / 60}h ${minutes % 60}m total", color = MutedColor, fontSize = 12.sp, lineHeight = 16.sp)
                            if (anime.genres.isNotBlank()) Text(anime.genres.split(" · ").take(3).joinToString(" · "),
                                color = MutedColor, fontSize = 12.sp, lineHeight = 16.sp)
                        }
                    }
                    HorizontalDivider(color = LineColor)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Would watch", modifier = Modifier.background(Color(0xFF203948), RoundedCornerShape(4.dp))
                            .padding(horizontal = 6.dp, vertical = 3.dp), color = AccentColor, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.weight(1f))
                        OutlinedButton(onClick = { onDetails(anime, "Synopsis") }, shape = shape, border = border, colors = buttonColors,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)) {
                            Text("More details", fontSize = 12.sp, color = AccentColor)
                            WebsiteIcon(R.drawable.ic_chevron, null, AccentColor, 16)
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
