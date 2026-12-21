package com.animeshuffle.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.animeshuffle.app.data.PublicMedia
import com.animeshuffle.app.domain.AnimeSummary
import com.animeshuffle.app.domain.tagGroups
import kotlinx.coroutines.CancellationException

@Composable
internal fun TitleBlock(anime: AnimeSummary, small: Boolean = false, full: Boolean = false) {
    val primary = anime.originalTitle.ifBlank { anime.title }
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(primary, fontSize = (if (small) 15 else if (full) 21 else 19).sp,
            lineHeight = (if (small) 18 else 23).sp, fontWeight = FontWeight.ExtraBold,
            maxLines = if (full) Int.MAX_VALUE else if (small) 1 else 2, overflow = TextOverflow.Ellipsis)
        if (!anime.title.equals(primary, ignoreCase = true)) {
            Row(Modifier.height(IntrinsicSize.Min).background(Color(0xFF153441), RoundedCornerShape(4.dp))) {
                Spacer(Modifier.fillMaxHeight().width(3.dp).background(Color(0xFF74DDE6)))
                Text(anime.title, color = Color(0xFFB4EFF6), fontWeight = FontWeight.Bold,
                    fontSize = (if (small) 11 else 14).sp, lineHeight = (if (small) 14 else 19).sp,
                    maxLines = if (full) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TagRows(anime: AnimeSummary, compact: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        anime.tagGroups().forEach { (label, tags) ->
            if (label == "Other" && compact) return@forEach
            val (bg, fg) = when (label) {
                "Audience" -> Color(0xFF223C39) to Color(0xFFB9E0D6)
                "Themes" -> Color(0xFF312C47) to Color(0xFFDED3F6)
                else -> Color(0xFF173646) to Color(0xFFBDE3F6)
            }
            Row {
                Text(label, color = MutedColor, fontWeight = FontWeight.SemiBold,
                    fontSize = 12.sp, lineHeight = 20.sp, modifier = Modifier.width(75.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    tags.take(if (compact) 3 else tags.size).forEach { tag ->
                        Surface(color = bg, shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, fg.copy(alpha = .18f))) {
                            Text(tag, Modifier.padding(horizontal = 6.dp, vertical = 2.dp), fontWeight = FontWeight.SemiBold,
                                fontSize = 11.5.sp, lineHeight = 16.sp, color = fg)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun AnimeDialog(anime: AnimeSummary, initialTab: String, close: () -> Unit) {
    var tab by rememberSaveable { mutableStateOf(initialTab) }
    val uri = LocalUriHandler.current
    var failed by remember { mutableStateOf(false) }
    fun open(link: String) {
        failed = runCatching { uri.openUri(link) }.isFailure
    }
    val tabs = if (BuildCatalog.isFixture) listOf("Synopsis", "Details")
        else listOf("Synopsis", "Details", "Trailers", "Images", "Why this pick?")
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.widthIn(max = 560.dp).fillMaxWidth(.91f).padding(vertical = 12.dp),
            shape = RoundedCornerShape(14.dp), color = PanelColor, border = BorderStroke(1.dp, LineColor)) {
            Column(Modifier.padding(horizontal = 16.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("About this anime", Modifier.weight(1f), fontSize = 12.sp, color = MutedColor, fontWeight = FontWeight.Bold)
                    IconButton(onClick = close) { WebsiteIcon(R.drawable.ic_close, "Close", MutedColor, 18) }
                }
                key(tab) {
                    var links by remember { mutableStateOf<List<PublicMedia.Link>?>(null) }
                    var error by remember { mutableStateOf(false) }
                    var retry by remember { mutableIntStateOf(0) }
                    if (tab == "Images" || tab == "Trailers") LaunchedEffect(anime.id, retry) {
                        error = false
                        try {
                            links = PublicMedia.load(anime.id, tab == "Trailers")
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { error = true }
                    }
                    LazyColumn(contentPadding = PaddingValues(bottom = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        item { TitleBlock(anime, full = true) }
                        item {
                            Column {
                                tabs.chunked(3).forEach { group ->
                                    Row {
                                        group.forEach { name ->
                                            val active = tab == name
                                            Column(Modifier.weight(1f).clickable { tab = name; failed = false }) {
                                                Box(Modifier.fillMaxWidth().heightIn(min = 44.dp), contentAlignment = Alignment.Center) {
                                                    Text(name, textAlign = TextAlign.Center, color = if (active) AccentColor else MutedColor,
                                                        fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold)
                                                }
                                                Spacer(Modifier.fillMaxWidth().height(3.dp).background(if (active) AccentColor else Color.Transparent))
                                            }
                                        }
                                    }
                                }
                                HorizontalDivider(color = LineColor)
                            }
                        }
                        when (tab) {
                            "Synopsis" -> item {
                                Text(anime.synopsis.ifBlank { "Synopsis unavailable." }, color = Color(0xFFC6D1DE), fontSize = 16.sp, lineHeight = 27.sp)
                            }
                            "Details" -> item {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(facts(anime).ifBlank { "Details unavailable." }, fontWeight = FontWeight.Bold)
                                    if (anime.studios.isNotBlank()) Text(anime.studios, color = MutedColor)
                                    if (anime.minutes > 0) Text("${anime.minutes} min per episode", color = MutedColor)
                                    TagRows(anime, false)
                                }
                            }
                            "Why this pick?" -> item {
                                Text("Discover draws from popular titles and leaves out anime you’ve already rated, saved or skipped. Sequels appear after you’ve rated their prequels.", color = MutedColor)
                            }
                            else -> when {
                                error -> item { TextButton(onClick = { retry++ }) { Text("Couldn't load ${tab.lowercase()}. Retry") } }
                                links == null -> item { CircularProgressIndicator() }
                                links.isNullOrEmpty() -> item { Text("No ${tab.lowercase()} available.") }
                                else -> items(links.orEmpty()) { link ->
                                    if (tab == "Trailers") {
                                        OutlinedButton(onClick = { open(link.url) }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(9.dp)) {
                                            WebsiteIcon(R.drawable.ic_play, null, AccentColor, 16)
                                            Text("${link.label} · YouTube", Modifier.padding(start = 6.dp))
                                        }
                                    } else {
                                        AsyncImage(model = link.url, contentDescription = link.label, modifier = Modifier.fillMaxWidth().aspectRatio(.72f))
                                    }
                                }
                            }
                        }
                        if (!BuildCatalog.isFixture) item {
                            TextButton(onClick = { open("https://myanimelist.net/anime/${anime.id}") }) { Text("View on MyAnimeList") }
                        }
                        if (failed) item { Text("No app could open this link.", color = MutedColor) }
                    }
                }
            }
        }
    }
}
