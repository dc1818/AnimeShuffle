package com.animeshuffle.app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import com.animeshuffle.app.domain.*
import androidx.activity.compose.BackHandler
import androidx.compose.ui.platform.LocalUriHandler

internal fun AnimeSummary.tags() = genres.split(" · ").filter(String::isNotBlank)

internal fun tasteScores(state: ShuffleState, interests: Set<String>): Map<String,Int> {
    val scores = interests.associateWith { 6 }.toMutableMap()
    val catalog = (state.accountTitles + state.titles).associateBy { it.id }
    state.reactions.forEach { row ->
        val weight = when (row.action) {
            "good" -> 3
            "watch" -> 1
            "bad" -> -2
            else -> -1
        }
        catalog[row.animeId]?.tags()?.forEach { scores[it] = scores.getOrDefault(it,0) + weight }
    }
    return scores
}

internal fun matchScore(title: AnimeSummary, taste: Map<String,Int>) =
    title.tags().sumOf { taste[it] ?: 0 } / kotlin.math.sqrt(title.tags().size.coerceAtLeast(1).toDouble())

internal fun matchReason(title: AnimeSummary, taste: Map<String,Int>): String? {
    val shared = title.tags().filter { (taste[it] ?: 0) > 0 }.sortedByDescending { taste[it] }.take(2)
    return if (shared.isEmpty()) null else "Matches your interest in " + shared.joinToString(" and ") + "."
}

@Composable
private fun Heading(text: String) {
    Text(text,fontSize=21.sp,lineHeight=26.sp,fontWeight=FontWeight.ExtraBold)
}

@Composable
private fun Cover(title: AnimeSummary, width: Int = 56) {
    AsyncImage(model=title.image,contentDescription=null,contentScale=ContentScale.Crop,
        modifier=Modifier.width(width.dp).aspectRatio(.7f).clip(RoundedCornerShape(6.dp)).background(LineColor))
}

@Composable
internal fun SettingsHome(state: ShuffleState, swiping:Boolean, setSwipe:(Boolean)->Unit,
    interests:Set<String>, setInterests:(Set<String>)->Unit, details:(AnimeSummary,String)->Unit, done:()->Unit,
    openPreferences: Boolean, vm: ShuffleViewModel) {
    val account = "Account & MyAnimeList"
    val prefs = "Viewing preferences"
    var section by rememberSaveable { mutableStateOf(if (openPreferences) prefs else account) }
    var menu by remember { mutableStateOf(false) }
    val count = state.reactions.size
    val uri = LocalUriHandler.current
    BackHandler(section != account) { section = account }
    if (section == "Profile") {
        val titles = remember(state.titles,state.accountTitles,state.mal.titles) {
            (state.accountTitles + state.mal.titles + state.titles).associateBy { it.id }
        }
        LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(14.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
            item { TextButton(onClick={section=account}) { Text("← Settings") } }
            item { ProfileEntry(state.account?.name ?: "Guest",count,state.watchlist.size,null) }
            for ((action,label) in listOf("good" to "The different sides of your taste","watch" to "Curious about")) {
                val shows = (if(action=="watch") state.watchlist else state.reactions.filter { it.action==action }).mapNotNull { titles[it.animeId] }
                val groups = shows.flatMap { a -> a.tags().map { it to a } }.groupBy({it.first},{it.second})
                    .entries.sortedByDescending { it.value.size }.take(6)
                item { Heading(label) }
                if(groups.isEmpty()) item {
                    Text(if(action=="good") "Mark shows you enjoyed as Good to see shared interests here." else "Save anime with Would watch to explore your interests.",color=MutedColor)
                }
                items(groups) { group ->
                    var expanded by remember { mutableStateOf(false) }
                    Surface(shape=RoundedCornerShape(14.dp),color=PanelColor,border=BorderStroke(1.dp,LineColor)) {
                        Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                            Row(Modifier.fillMaxWidth().clickable { expanded=!expanded }.padding(vertical=6.dp)) {
                                Text(group.key,Modifier.weight(1f),fontWeight=FontWeight.Bold)
                                Text(if(expanded) "−" else "+",color=AccentColor)
                            }
                            Text("${group.value.size} " + if(action=="good") "marked Good" else "on your Watchlist",color=MutedColor,fontSize=13.sp)
                            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                                group.value.take(if(expanded) group.value.size else 3).forEach { a ->
                                    Column(Modifier.width(90.dp).clickable { details(a,"Synopsis") }) {
                                        Cover(a,90)
                                        Text(a.title,fontSize=12.sp,lineHeight=16.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        return
    }
    Column(Modifier.fillMaxSize().background(Color(0xFF132331))) {
        Box(Modifier.fillMaxWidth().background(PanelColor).padding(16.dp)) { Heading("Settings") }
        Box(Modifier.padding(horizontal=14.dp,vertical=8.dp)) {
            OutlinedButton(onClick={ menu=true },modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(7.dp)) {
                Text(section,Modifier.weight(1f))
                Text("▾")
            }
            DropdownMenu(expanded=menu,onDismissRequest={menu=false}) {
                listOf(account,"Profile",prefs,"Help").forEach { name ->
                    DropdownMenuItem(text={Text(name)},onClick={section=name;menu=false})
                }
            }
        }
        key(section) {
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(15.dp),
                verticalArrangement=Arrangement.spacedBy(14.dp)) {
                when(section) {
                    account -> {
                        ProfileEntry(state.account?.name ?: "Guest",count,state.watchlist.size) { section="Profile" }
                        Heading(account)
                        AccountControls(state, vm)
                        OutlinedButton(onClick={section=prefs},modifier=Modifier.fillMaxWidth()) { Text(prefs) }
                    }
                    prefs -> {
                        Heading(prefs)
                        Text("Anime interests",fontWeight=FontWeight.Bold)
                        Text("Choose genres and themes to prioritize in For you and Best match.",color=MutedColor)
                        var search by rememberSaveable { mutableStateOf("") }
                        OutlinedTextField(search,{search=it},label={Text("Search interests")},singleLine=true,modifier=Modifier.fillMaxWidth())
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Text("${interests.size} selected",Modifier.weight(1f))
                            TextButton(onClick={setInterests(emptySet())}) { Text("Clear all") }
                        }
                        val tags = remember(state.titles,interests) { (state.titles.flatMap { it.tags() } + interests).distinct().sorted() }
                        tags.filter { it.contains(search,true) }.forEach { tag ->
                            val selected = tag in interests
                            Row(Modifier.fillMaxWidth().clickable { setInterests(if(selected) interests-tag else interests+tag) }
                                .heightIn(min=42.dp),verticalAlignment=Alignment.CenterVertically) {
                                Checkbox(selected,null)
                                Text(tag,Modifier.padding(start=12.dp))
                            }
                        }
                    }
                    else -> {
                        Heading("Phone swipes")
                        Text("Left for Good, right for Bad, up for Would watch, down for Won’t watch. Slide back before lifting to cancel.")
                        Text("Tap Swipe guide on Discover to replay the demonstration. Undo restores your previous choice. Skip hides a title for seven days.")
                        TextButton(onClick={runCatching { uri.openUri("https://animeshuffle.com/privacy.html") }}) { Text("Privacy policy ↗") }
                    }
                }
                HorizontalDivider(color=LineColor)
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text("Swipe in Discover",Modifier.weight(1f))
                    Switch(swiping,setSwipe)
                }
            }
        }
        Row(Modifier.fillMaxWidth().background(PanelColor).padding(horizontal=14.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically) {
            Text(if(section==account) state.account?.name ?: "Guest" else "Saved on this device",Modifier.weight(1f),color=MutedColor,fontSize=12.sp)
            Button(onClick={if(section!=account) section=account else done()},shape=RoundedCornerShape(8.dp)) { Text("Done") }
        }
    }
}

@Composable
private fun ProfileEntry(name:String, count:Int, saved:Int, open:(()->Unit)?) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Brush.linearGradient(listOf(Color(0xFF1C4051),Color(0xFF102637))))
        .then(if(open!=null) Modifier.clickable(onClick=open) else Modifier).padding(14.dp),
        verticalAlignment=Alignment.CenterVertically, horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(46.dp).background(AccentColor,CircleShape),contentAlignment=Alignment.Center) {
            Text(name.take(2).uppercase(),color=HeaderColor,fontWeight=FontWeight.ExtraBold)
        }
        Column(Modifier.weight(1f)) {
            Text(if(open!=null) "View profile" else name,fontWeight=FontWeight.Bold)
            Text("$count reactions · $saved saved",color=MutedColor,fontSize=13.sp)
        }
        if(open!=null) WebsiteIcon(R.drawable.ic_chevron,null,AccentColor,18)
    }
}

@Composable
internal fun Picks(state: ShuffleState, taste: Map<String,Int>, details:(AnimeSummary,String)->Unit,
    rate:(Long,Reaction)->Unit, load:()->Unit, settings:()->Unit, discover:()->Unit) {
    val count=state.reactions.size
    var help by rememberSaveable { mutableStateOf(false) }
    var batch by rememberSaveable { mutableIntStateOf(0) }
    val sorted = remember(state.titles,state.reactions,state.skipped,state.mal.statuses,taste) {
        if(count<50) emptyList() else state.available.sortedByDescending { matchScore(it,taste) }
    }
    val start = (batch*25).takeIf { it<sorted.size } ?: 0
    val picks=sorted.drop(start).take(25)
    var opened by rememberSaveable(picks.firstOrNull()?.id) { mutableStateOf(picks.firstOrNull()?.id) }
    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(horizontal=12.dp,vertical=20.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        if(count<50) item {
            Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
                Text("KEEP DISCOVERING",fontSize=12.sp,color=MutedColor,fontWeight=FontWeight.Bold,letterSpacing=1.sp)
                Text("Your recommendations are getting closer",fontSize=30.sp,lineHeight=36.sp,fontWeight=FontWeight.ExtraBold)
                Text("React to 50 anime to unlock your top recommendations. Good, Bad, Would watch and Won’t watch all count.")
                Text("$count / 50 reactions · ${50-count} to go",fontWeight=FontWeight.Bold)
                Button(onClick=discover,shape=RoundedCornerShape(10.dp)) { Text("Continue discovering") }
            }
        } else {
            item {
                Heading("Recommendations")
                Text("${picks.size} picks · Saved, seen and skipped titles are excluded.",color=MutedColor)
                Button(onClick={batch=if(start+25<sorted.size) batch+1 else 0; if(state.nextOffset!=null) load()},
                    modifier=Modifier.fillMaxWidth(),enabled=!state.catalogBusy,shape=RoundedCornerShape(9.dp)) {
                    Text(if(state.catalogBusy) "Loading…" else "Refresh picks")
                }
                Row {
                    TextButton(onClick=settings,modifier=Modifier.weight(1f)) {Text("Viewing preferences")}
                    TextButton(onClick={help=!help},modifier=Modifier.weight(1f)){Text("How picks work")}
                }
                if(help) Text("On this device, genres and themes from Good and Would watch raise a title’s rank. Bad and Won’t watch lower it. Your chosen interests get extra weight.",color=MutedColor)
                state.catalogMessage?.let { Text(it) }
                if(picks.isEmpty()) Text("No eligible titles here. Refresh to check for more.")
            }
            items(picks,key={it.id}) { anime ->
                Surface(color=PanelColor,shape=RoundedCornerShape(12.dp),border=BorderStroke(1.dp,LineColor)) {
                    val feedback = state.confirmation?.takeIf { it.pick && it.animeId == anime.id }
                    Box {
                        Column(Modifier.fillMaxWidth().then(if (feedback != null) Modifier.blur(6.dp) else Modifier).padding(12.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                            Row(Modifier.fillMaxWidth().clickable(enabled = feedback == null) { opened=if(opened==anime.id) null else anime.id },
                                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)) {
                                Text((picks.indexOf(anime)+1).toString(),color=AccentColor)
                                Cover(anime,40)
                                Column(Modifier.weight(1f)) { TitleBlock(anime,small=true);Text(facts(anime),fontSize=12.sp,color=MutedColor) }
                                Text(if(opened==anime.id) "−" else "+")
                            }
                            if(opened==anime.id) {
                                HorizontalDivider(color=LineColor)
                                Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                                    Box(Modifier.clickable {details(anime,"Trailers")},contentAlignment=Alignment.Center) {
                                        Cover(anime,88)
                                        Box(Modifier.background(HeaderColor,CircleShape).padding(8.dp)){ WebsiteIcon(R.drawable.ic_play,"Trailers",Color.White,18) }
                                    }
                                    Column(Modifier.weight(1f)) {
                                        TitleBlock(anime)
                                        Text(matchReason(anime,taste) ?: "Explore a popular title.",color=AccentColor,fontSize=13.sp)
                                    }
                                }
                                TagRows(anime,true)
                                Text(anime.synopsis,maxLines=3,overflow=TextOverflow.Ellipsis,fontSize=14.sp)
                                Row {
                                    TextButton(onClick={details(anime,"Synopsis")}) {Text("More details")}
                                    TextButton(onClick={details(anime,"Why this pick?")}) {Text("Why this pick?")}
                                }
                                Row {
                                    Reaction.entries.forEach { r ->
                                        IconButton(onClick={rate(anime.id,r)},modifier=Modifier.weight(1f),
                                            enabled=!state.busy && (anime.status!="not_yet_aired" || r==Reaction.Watch || r==Reaction.Nope)) {
                                            WebsiteIcon(r.icon,r.label,r.tone,26)
                                        }
                                    }
                                }
                            }
                        }
                        if (feedback != null) {
                            Box(Modifier.matchParentSize().background(Color(0xC0061320))
                                .pointerInput(Unit) { awaitPointerEventScope {
                                    while (true) awaitPointerEvent().changes.forEach { it.consume() }
                                } },
                                contentAlignment = Alignment.Center) {
                                ChoiceCard(Preview(feedback.action, feedback.hint, complete = true), 210.dp, true)
                                Row(Modifier.align(Alignment.BottomCenter).padding(12.dp)) {
                                    Reaction.entries.forEach { r ->
                                        Box(Modifier.weight(1f).height(48.dp), contentAlignment = Alignment.Center) {
                                            if (r.label == feedback.action) {
                                                Box(Modifier.size(46.dp).border(2.dp,r.tone,CircleShape)
                                                    .padding(4.dp).background(r.tone,CircleShape),
                                                    contentAlignment = Alignment.Center) {
                                                    WebsiteIcon(r.icon,null,HeaderColor,24)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
