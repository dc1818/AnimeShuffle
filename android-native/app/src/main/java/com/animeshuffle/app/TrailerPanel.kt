package com.animeshuffle.app

import android.annotation.SuppressLint
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.animeshuffle.app.data.PublicMedia
import kotlinx.coroutines.CancellationException

@Composable
internal fun TrailerPanel(
    animeId: Long?,
    initial: PublicMedia.Link? = null,
    close: () -> Unit,
) {
    var attempt by remember { mutableIntStateOf(0) }
    var current by remember(animeId, initial, attempt) { mutableStateOf(initial) }
    var loading by remember(animeId, attempt) { mutableStateOf(animeId != null) }
    var failed by remember(animeId, attempt) { mutableStateOf(false) }
    val uri = LocalUriHandler.current
    LaunchedEffect(animeId, attempt) {
        if (animeId != null) {
            try { current = PublicMedia.load(animeId, true).firstOrNull() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { failed = true }
            finally { loading = false }
        }
    }
    val video = current
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    var paused by remember { mutableStateOf(false) }
    LaunchedEffect(lifecycle) {
        if (lifecycle == Lifecycle.State.CREATED) paused = true
    }
    Column(Modifier.fillMaxSize().background(HeaderColor), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = close) { Text(if (animeId == null) "Close" else "← Back to cover") }
            if (video != null) {
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { runCatching { uri.openUri(video.url) }.onFailure { failed = true } }) {
                    Text("Open YouTube")
                }
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).background(Color.Black), contentAlignment = Alignment.Center) {
            when {
                loading -> CircularProgressIndicator()
                failed -> TextButton(onClick = { attempt++ }) { Text("Couldn’t load trailer. Retry") }
                video == null -> Text("No trailer available.", color = MutedColor)
                maxHeight < 200.dp || maxWidth < 200.dp -> Text("Rotate for more space", color = MutedColor)
                paused -> TextButton(onClick = { paused = false }) { Text("Play trailer again") }
                lifecycle.isAtLeast(Lifecycle.State.STARTED) -> key(video.url, attempt) {
                    EmbeddedTrailer(video.url.substringAfter("v=")) { failed = true }
                }
            }
        }
        if (animeId == null && video != null) {
            Text(video.label, Modifier.padding(10.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = MutedColor, fontSize = 13.sp)
        }
    }
}

// Only the video surface uses the YouTube embed. It never loads the app or its account session.
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun EmbeddedTrailer(id: String, onError: () -> Unit) {
    require(Regex("[A-Za-z0-9_-]{11}").matches(id))
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { context ->
            WebView(context).apply {
                setBackgroundColor(android.graphics.Color.BLACK)
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    allowFileAccess = false
                    allowContentAccess = false
                    mediaPlaybackRequiresUserGesture = false
                }
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                        request.isForMainFrame || request.url.scheme != "https"

                    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                        if (request.isForMainFrame) onError()
                    }
                }
                val origin = "https://${context.packageName}/"
                val page = """
                    <!doctype html><meta name="viewport" content="width=device-width,initial-scale=1">
                    <style>body{margin:0;background:black}iframe{border:0;width:100%;height:100%;position:fixed}</style>
                    <iframe src="https://www.youtube-nocookie.com/embed/$id?autoplay=1&amp;mute=1&amp;playsinline=1&amp;rel=0&amp;fs=0"
                        title="Trailer" referrerpolicy="strict-origin-when-cross-origin"
                        allow="autoplay; encrypted-media; picture-in-picture"></iframe>
                """.trimIndent()
                loadDataWithBaseURL(origin, page, "text/html", "utf-8", null)
            }
        },
        onRelease = { it.stopLoading(); it.onPause(); it.destroy() },
    )
}
