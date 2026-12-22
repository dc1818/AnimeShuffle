package com.animeshuffle.app

import androidx.core.content.edit
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.draw.blur
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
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

@Composable
fun AnimeShuffleApp(viewModel: ShuffleViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val nav = rememberNavController()
    val context = LocalContext.current
    val preferences = remember(context) { context.getSharedPreferences("app-settings", 0) }
    var swiping by remember { mutableStateOf(preferences.getBoolean("swipe", true)) }
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route ?: "discover"
    var initialTab by rememberSaveable { mutableStateOf("Synopsis") }
    fun showAnime(anime: AnimeSummary, tab: String) {
        initialTab = tab
        viewModel.details(anime)
    }
    val tabs = listOf(
        Triple("discover", "Discover", R.drawable.ic_shuffle),
        Triple("watchlist", "Watchlist", R.drawable.ic_bookmark),
        Triple("recommendations", "For you", R.drawable.ic_spark),
        Triple("settings", "Settings", R.drawable.ic_gear),
    )
    val profileName = state.account?.name ?: "Guest"
    val layer = remember { ChoiceOverlay() }
    var lastSerial by remember { mutableLongStateOf(state.serial) }
    var confirmed by remember { mutableStateOf<Preview?>(null) }
    LaunchedEffect(state.serial, route) {
        confirmed = null
        if (lastSerial != state.serial) {
            lastSerial = state.serial
            if (route == "discover") state.confirmation?.let { (name, hint) ->
                confirmed = Preview(name, hint, complete = true)
                kotlinx.coroutines.delay(500)
                confirmed = null
            }
        }
    }
    val feedback = if (route == "discover") layer.preview ?: confirmed else null
    val interestsKey = if(state.account == null) "interests" else "interests:"+state.profileKey
    var interests by remember(interestsKey) { mutableStateOf(preferences.getStringSet(interestsKey, emptySet()).orEmpty().toSet()) }
    val taste = remember(state.reactions,state.titles,state.accountTitles,interests,state.cloudGenres) { tasteScores(state, interests + state.cloudGenres) }
    var guide by remember { mutableStateOf(false) }
    var openPreferences by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.signInDestination) {
        val destination = state.signInDestination ?: return@LaunchedEffect
        openPreferences = false
        if (nav.currentDestination?.route != destination) {
            nav.navigate(destination) {
                popUpTo("discover")
                launchSingleTop = true
            }
        }
        viewModel.signInDestinationShown(destination)
    }
    val cardReady = state.ready && state.current != null && state.detail == null
    LaunchedEffect(route, cardReady) {
        if (route != "discover" || !cardReady) {
            guide = false
        } else if (!preferences.getBoolean("discover-guide-shown", false)) {
            preferences.edit { putBoolean("discover-guide-shown", true) }
            guide = swiping
        }
    }
    // Absorb the initial press on obscured controls. Discover still tracks the
    // pointer through release so a real swipe can interrupt the demonstration.
    Box(Modifier.fillMaxSize().pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            confirmed = null
            if (guide) {
                down.consume()
                guide = false
            }
        }
    }) {
        Scaffold(
            modifier = if (guide || feedback != null) Modifier.blur(7.dp) else Modifier,
            topBar = {
                Surface(color = HeaderColor) {
                    Row(Modifier.fillMaxWidth().statusBarsPadding().heightIn(min = 50.dp).padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Image(painterResource(R.drawable.brand_logo), contentDescription = null,
                            modifier = Modifier.size(40.dp, 34.dp), contentScale = ContentScale.Fit)
                        Text(buildAnnotatedString {
                            append("Anime ")
                            withStyle(SpanStyle(color = AccentColor)) { append("Shuffle") }
                        }, fontSize = 19.sp, lineHeight = 21.sp, fontWeight = FontWeight.ExtraBold,
                            maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(start = 4.dp), letterSpacing = (-.45).sp)
                        Row(Modifier.widthIn(max = 145.dp).heightIn(min = 48.dp)
                            .clickable {
                                if (route != "settings") nav.navigate("settings") { popUpTo("discover") }
                            }.padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(profileName, Modifier.weight(1f, fill = false), fontSize = 14.sp,
                                fontWeight = FontWeight.Bold, maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            Box(Modifier.size(33.dp).background(AccentColor, RoundedCornerShape(50)),
                                contentAlignment = Alignment.Center) {
                                Text(profileName.take(2).uppercase(), color = HeaderColor, fontSize = 13.sp,
                                    maxLines = 1, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            },
            bottomBar = {
                Column {
                    HorizontalDivider(thickness = 1.5.dp, color = Color(0xFF405B6F))
                    NavigationBar(containerColor = Color(0xFF112332), tonalElevation = 0.dp) {
                        tabs.forEach { (destination, label, icon) ->
                            NavigationBarItem(
                                selected = route == destination, modifier = Modifier.testTag(destination),
                                onClick = {
                                    if (route != destination) {
                                        if (destination == "discover") nav.popBackStack("discover", false)
                                        else nav.navigate(destination) {
                                            popUpTo("discover") { saveState = true }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    }
                                },
                                icon = {
                                    BadgedBox(badge = {
                                        if (destination == "watchlist" && state.watchlist.isNotEmpty()) {
                                            Badge(containerColor = AccentColor, contentColor = HeaderColor) {
                                                Text(state.watchlist.size.toString())
                                            }
                                        }
                                    }) { WebsiteIcon(icon, null, LocalContentColor.current, 23) }
                                },
                                label = {
                                    val fontScale = LocalDensity.current.fontScale
                                    Text(label, fontSize = (if (fontScale > 1.18f) 10 else 12).sp, lineHeight = 15.sp,
                                        letterSpacing = 0.sp, fontWeight = FontWeight.SemiBold)
                                },
                                colors = NavigationBarItemDefaults.colors(selectedIconColor = AccentColor,
                                    selectedTextColor = Color.White, indicatorColor = Color(0xFF245167),
                                    unselectedIconColor = MutedColor, unselectedTextColor = MutedColor),
                            )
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
                        DiscoverScreen(state, viewModel::react, viewModel::swipe, viewModel::undo, viewModel::initialize,
                            viewModel::skip, viewModel::loadMore, layer, swiping, { guide = true }, ::showAnime)
                    }
                    composable("watchlist") {
                        key(state.profileKey) { WatchlistScreen(state, taste, viewModel::undo, ::showAnime, viewModel::importWatchlist) }
                    }
                    composable("settings") {
                        SettingsHome(state, swiping, { value ->
                            swiping = value
                            preferences.edit { putBoolean("swipe", value) }
                        }, interests, { value ->
                            interests = value
                            preferences.edit { putStringSet(interestsKey, value) }
                        }, ::showAnime, { nav.popBackStack("discover",false) }, openPreferences, viewModel)
                        LaunchedEffect(Unit) { openPreferences = false }
                    }
                    composable("recommendations") {
                        Picks(state,taste,::showAnime,viewModel::ratePick,viewModel::loadMore,
                            { openPreferences = true; nav.navigate("settings") }, { nav.popBackStack("discover",false) })
                    }
                }
            }
        }
        if (feedback != null && !guide) ChoiceLayer(layer, feedback)
        if (guide) {
            BackHandler { guide = false }
            // Compose ignores blur before Android 12. Use a darker scrim there.
            val shade = if (android.os.Build.VERSION.SDK_INT >= 31) Color(0xB0061320) else Color(0xCD061320)
            Box(Modifier.fillMaxSize().background(shade).systemBarsPadding(),
                contentAlignment = Alignment.Center) {
                SwipeDemo(Modifier.fillMaxWidth().heightIn(max = 300.dp).padding(vertical = 12.dp)) {
                    guide = false
                }
            }
        }
    }
    state.detail?.let { anime ->
        key(anime.id) { AnimeDialog(anime, initialTab, route != "watchlist", matchReason(anime,taste), viewModel::closeDetails) }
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
private fun WatchlistScreen(state: ShuffleState, taste: Map<String,Int>, onUndo: () -> Unit, onDetails: (AnimeSummary, String) -> Unit,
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
    var order by rememberSaveable { mutableStateOf("Best match") }
    var format by rememberSaveable { mutableStateOf("") }
    var sorting by remember { mutableStateOf(false) }
    var filtering by remember { mutableStateOf(false) }
    val catalog = remember(state.titles,state.accountTitles,state.mal.titles) {
        (state.accountTitles + state.mal.titles + state.titles).associateBy { it.id }
    }
    val titles = remember(rows, catalog) {
        rows.map { row -> catalog[row.animeId] ?: AnimeSummary(row.animeId, row.title, row.format, row.episodes, row.status, "", .72f) }
    }
    val visible = remember(titles, search, order, format,taste) {
        val filtered = savedTitles(titles, search, order, format)
        when(order) {
            "Best match" -> filtered.sortedByDescending { matchScore(it,taste) }
            "Highest score" -> filtered.sortedByDescending { it.score }
            "Shortest runtime" -> filtered.sortedBy { (it.episodes * it.minutes).takeIf { n -> n > 0 } ?: Int.MAX_VALUE }
            else -> filtered
        }
    }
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
                Text(when { !ready -> "Opening local storage…"
                    state.account?.linked == true -> "Anime Shuffle saves and MyAnimeList plans"
                    state.account != null -> "Your Anime Shuffle saves"
                    else -> "Your saved anime on this device." },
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
                            listOf("Best match", "Highest score", "Shortest runtime", "Recently saved", "Title A–Z", "Fewest episodes").forEach { name ->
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
                        Column(Modifier.weight(1f).clickable { onDetails(anime, "Synopsis") }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            TitleBlock(anime, small = true)
                            Text(facts(anime), color = MutedColor, fontSize = 12.sp, lineHeight = 16.sp)
                            val minutes = anime.minutes.toLong() * anime.episodes
                            if (minutes > 0) Text("~${minutes / 60}h ${minutes % 60}m total", color = MutedColor, fontSize = 12.sp, lineHeight = 16.sp)
                            if (anime.genres.isNotBlank()) Text(anime.genres.split(" · ").take(3).joinToString(" · "),
                                color = MutedColor, fontSize = 12.sp, lineHeight = 16.sp)
                            matchReason(anime,taste)?.let { Text(it, color=AccentColor, fontSize=12.sp, lineHeight=16.sp) }
                        }
                    }
                    HorizontalDivider(color = LineColor)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if(anime.id in state.mal.statuses) "MyAnimeList" else "Anime Shuffle", modifier = Modifier.background(Color(0xFF203948), RoundedCornerShape(4.dp))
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
