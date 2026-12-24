package tech.levian.body.platform.video

import android.annotation.SuppressLint
import android.net.Uri
import android.net.http.SslError
import android.view.ViewGroup.LayoutParams
import android.webkit.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import tech.levian.body.BuildConfig
import tech.levian.body.R

// YouTube identifies a WebView client by its installed app ID. Keep the base URL
// (which supplies Referer) and the iframe's origin parameter identical.
private const val ORIGIN = "https://${BuildConfig.APPLICATION_ID}"
private val validId = Regex("[a-zA-Z0-9_-]{11}")

// The local document has no JS interface to Android.
internal fun playerHtml(id: String): String {
    require(validId.matches(id))
    val nonce = java.util.UUID.randomUUID().toString()
    return """
        <!doctype html><html><head>
        <meta http-equiv="Content-Security-Policy" content="default-src 'none'; base-uri 'none'; form-action 'none';
          frame-src https://www.youtube-nocookie.com; script-src 'nonce-$nonce' https://www.youtube.com;
          style-src 'nonce-$nonce'">
        <meta name="viewport" content="width=device-width, initial-scale=1">
        <meta name="referrer" content="strict-origin-when-cross-origin">
        <style nonce="$nonce">html,body,iframe{border:0;margin:0;width:100%;height:100%;display:block;overflow:hidden}</style>
        </head><body>
        <iframe id="video" sandbox="allow-scripts allow-same-origin" allow="encrypted-media"
          src="https://www.youtube-nocookie.com/embed/$id?enablejsapi=1&amp;origin=$ORIGIN&amp;playsinline=1&amp;fs=0&amp;rel=0"></iframe>
        <script nonce="$nonce">
          var player;
          function onYouTubeIframeAPIReady() {
            player = new YT.Player('video', {events:{
              onReady:function(){ document.title='video-ready'; },
              onError:function(){ document.title='video-error'; }
            }});
          }
          var api = document.createElement('script');
          api.src = 'https://www.youtube.com/iframe_api';
          api.onerror = function(){ document.title='video-offline'; };
          document.head.appendChild(api);
        </script>
        </body></html>
    """.trimIndent()
}

internal enum class PlayerState { LOADING, READY, ERROR, OFFLINE }

// Only the local wrapper, the embed document and the iframe API are essential.
// In particular a favicon shares the wrapper's origin, and telemetry shares the embed host.
private fun Uri.isPlayerResource(): Boolean {
    val path = encodedPath ?: return false
    return when (host) {
        "www.youtube-nocookie.com" -> path.startsWith("/embed/") && validId.matches(path.removePrefix("/embed/"))
        "www.youtube.com" -> path == "/iframe_api" ||
            (path.startsWith("/s/player/") && path.endsWith("/www-widgetapi.js"))
        else -> toString() == "$ORIGIN/"
    }
}

internal class PlayerClient(private val report: (PlayerState) -> Unit) : WebViewClient() {
    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
        request.isForMainFrame || request.url.scheme != "https" ||
            request.url.host !in setOf("www.youtube-nocookie.com", "www.youtube.com")

    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
        if (request.isForMainFrame || request.url.isPlayerResource()) {
            report(when (error.errorCode) {
                ERROR_HOST_LOOKUP, ERROR_CONNECT -> PlayerState.OFFLINE
                else -> PlayerState.ERROR
            })
        }
    }

    override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
        if (request.isForMainFrame || request.url.isPlayerResource()) report(PlayerState.ERROR)
    }

    override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
        handler.cancel()
        if (Uri.parse(error.url).isPlayerResource()) report(PlayerState.ERROR)
    }

    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
        report(PlayerState.ERROR)
        return true
    }
}

internal typealias PlayerContent = @Composable (String, (PlayerState) -> Unit) -> Unit
internal val LocalPlayerContent = staticCompositionLocalOf<PlayerContent> {
    { id, report -> EmbeddedPlayer(id, report) }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun EmbeddedPlayer(id: String, report: (PlayerState) -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var player by remember { mutableStateOf<WebView?>(null) }
    DisposableEffect(player, lifecycle) {
        val view = player
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    view?.evaluateJavascript("if (window.player && player.pauseVideo) player.pauseVideo()", null)
                    view?.onPause()
                }
                Lifecycle.Event.ON_RESUME -> view?.onResume()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    AndroidView(
        modifier = Modifier.fillMaxSize().testTag("youtube_iframe_webview"),
        factory = { context ->
            WebView(context).apply {
                // WRAP_CONTENT can give Chromium a zero-height CSS viewport even
                // when Compose measures the AndroidView at the full dialog size.
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    allowFileAccess = false
                    allowContentAccess = false
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                }
                webViewClient = PlayerClient(report)
                webChromeClient = object : WebChromeClient() {
                    override fun onReceivedTitle(view: WebView, title: String?) {
                        when (title) {
                            "video-ready" -> report(PlayerState.READY)
                            "video-error" -> report(PlayerState.ERROR)
                            "video-offline" -> report(PlayerState.OFFLINE)
                        }
                    }
                }
                player = this
                loadDataWithBaseURL("$ORIGIN/", playerHtml(id), "text/html", "UTF-8", null)
            }
        },
        onRelease = {
            player = null
            it.stopLoading()
            it.onPause()
            it.removeAllViews()
            it.destroy()
        },
    )
}

@Composable
internal fun YoutubeDialog(id: String, onDismiss: () -> Unit, onExternal: () -> Unit, onOffline: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).safeDrawingPadding()
            .testTag("youtube_iframe_container")) {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("video_close")) {
                Text(stringResource(R.string.keypad_close))
            }
            var attempt by remember { mutableIntStateOf(0) }
            key(id, attempt) {
                var state by remember { mutableStateOf(if (validId.matches(id)) PlayerState.LOADING else PlayerState.ERROR) }
                var slow by remember { mutableStateOf(false) }
                LaunchedEffect(state) {
                    when (state) {
                        PlayerState.OFFLINE -> onOffline()
                        PlayerState.LOADING -> {
                            delay(12_000)
                            slow = true
                        }
                        else -> Unit
                    }
                }
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (state == PlayerState.LOADING || state == PlayerState.READY) {
                        LocalPlayerContent.current(id) { event ->
                            if (state == PlayerState.LOADING || event == PlayerState.ERROR) state = event
                        }
                    }
                    if (state != PlayerState.READY) {
                        Surface(Modifier.fillMaxSize()) {
                            Column(
                                Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                val failed = state == PlayerState.ERROR
                                Text(stringResource(if (failed) R.string.youtube_player_error else R.string.youtube_iframe_loading))
                                if (failed || slow) {
                                    Button(onClick = { attempt++ }, modifier = Modifier.testTag("video_retry")) {
                                        Text(stringResource(R.string.youtube_iframe_retry))
                                    }
                                    OutlinedButton(onClick = { onDismiss(); onExternal() }) {
                                        Text(stringResource(R.string.youtube_open_external))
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
