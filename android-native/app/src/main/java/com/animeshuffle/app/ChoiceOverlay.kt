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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import com.animeshuffle.app.domain.*
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.*

internal data class Preview(val action: String, val hint: String, val progress: Float? = null, val complete: Boolean = false)
internal class ChoiceOverlay {
    var preview by mutableStateOf<Preview?>(null)
    val bounds = mutableStateMapOf<String, Rect>()
    fun locate(name: String) = Modifier.onGloballyPositioned { bounds[name] = it.boundsInRoot() }
}

@Composable
internal fun ChoiceLayer(layer: ChoiceOverlay, p: Preview) {
    val choice = Reaction.entries.find { it.label == p.action }
    val color = choice?.tone ?: AccentColor
    val icon = choice?.icon ?: if (p.action == "Undo") R.drawable.ic_undo else R.drawable.ic_skip
    val shape = RoundedCornerShape(24.dp)
    val shade = if (android.os.Build.VERSION.SDK_INT >= 31) Color(0xB0061320) else Color(0xCD061320)
    Box(Modifier.fillMaxSize().background(shade)) {
        val poster = layer.bounds["poster"]
        val density = androidx.compose.ui.platform.LocalDensity.current
        val center = poster?.center
        val panel = if (center != null) Modifier.offset { IntOffset(center.x.toInt(), center.y.toInt()) }
            .wrapContentSize(Alignment.Center, unbounded = true) else Modifier.align(Alignment.Center)
        val narrow = poster != null && poster.width < with(density) { 260.dp.toPx() }
        val compact = poster != null && poster.height < with(density) { 225.dp.toPx() }
        val card = @Composable {
            Column(Modifier.width(if (narrow) 196.dp else 240.dp).clip(shape).background(Color(0xFF0A1C2D))
                .background(Brush.linearGradient(listOf(color.copy(alpha=.22f), Color.Transparent)))
                .border(1.dp, color, shape).padding(horizontal=12.dp, vertical=if(compact) 8.dp else 20.dp)
                .semantics(mergeDescendants=true) { liveRegion = LiveRegionMode.Polite },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(if(compact) 40.dp else 66.dp).background(color, RoundedCornerShape(18.dp)), contentAlignment=Alignment.Center) {
                    WebsiteIcon(icon,null,HeaderColor,if(compact) 23 else 34)
                    if (p.complete) Text("✓", Modifier.align(Alignment.BottomEnd).offset(5.dp,5.dp)
                        .background(PanelColor,CircleShape).border(2.dp,color,CircleShape).padding(horizontal=7.dp, vertical=2.dp),
                        fontWeight=FontWeight.Bold,color=color)
                }
                Text(p.action, fontSize=if(compact) 18.sp else 23.sp, color=color, fontWeight=FontWeight.ExtraBold)
                Text(p.hint, color=Color.White, fontSize=14.sp)
                p.progress?.let { f ->
                    Box(Modifier.width(148.dp).height(4.dp).clip(CircleShape).background(LineColor)) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(f.coerceIn(0f,1f)).background(color))
                    }
                }
            }
        }
        if(center!=null) Box(panel.size(0.dp).wrapContentSize(unbounded=true)) { card() } else Box(panel) { card() }
        layer.bounds[p.action]?.let { r ->
            val size = with(density) { r.width.toDp() to r.height.toDp() }
            Box(Modifier.offset { IntOffset(r.left.toInt(),r.top.toInt()) }.size(size.first,size.second),contentAlignment=Alignment.Center) {
                Box(Modifier.matchParentSize().background(Brush.radialGradient(listOf(color.copy(alpha=.69f),Color.Transparent))))
                if(choice==null) {
                    Row(Modifier.fillMaxWidth().height(43.dp).background(Color(0xFF183748),RoundedCornerShape(14.dp))
                        .border(2.dp,color,RoundedCornerShape(14.dp)), horizontalArrangement=Arrangement.Center,
                        verticalAlignment=Alignment.CenterVertically) {
                        WebsiteIcon(icon,null,color,20)
                        Text(p.action,Modifier.padding(start=6.dp),color=color,fontWeight=FontWeight.Bold)
                    }
                } else Column(horizontalAlignment=Alignment.CenterHorizontally) {
                    Box(Modifier.size(if(size.second < 84.dp) 56.dp else 64.dp).border(2.dp,color,CircleShape)
                        .padding(5.dp).background(color,CircleShape),contentAlignment=Alignment.Center) {
                        WebsiteIcon(icon,null,HeaderColor,28)
                    }
                    Text(p.action,color=color,fontWeight=FontWeight.Bold,fontSize=if(size.first<85.dp) 11.sp else 12.sp,lineHeight=15.sp)
                }
            }
        }
    }
}
