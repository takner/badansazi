package tech.levian.body.platform.video

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Build
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import tech.levian.body.R
import tech.levian.body.model.YoutubeLink

private val VALID_VIDEO_ID = Regex("^[a-zA-Z0-9_-]{11}$")
private const val EMBED_ORIGIN = "https://body.levian.tech/"

private val ALLOWED_HOSTS = setOf(
    "www.youtube.com",
    "youtube.com",
    "m.youtube.com",
    "www.youtube-nocookie.com",
    "youtube-nocookie.com",
    "youtu.be",
    "body.levian.tech",
)

private fun isAllowedEmbedHost(uri: Uri?): Boolean {
    val host = uri?.host?.lowercase() ?: return false
    return host in ALLOWED_HOSTS || host.endsWith(".youtube.com") || host.endsWith(".googlevideo.com")
}

private fun buildYoutubeIframeHtml(videoId: String): String {
    require(VALID_VIDEO_ID.matches(videoId)) { "Invalid YouTube video ID" }
    return """
        <!DOCTYPE html>
        <html lang="en">
        <head>
          <meta charset="utf-8" />
          <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no" />
          <style>
            * { margin: 0; padding: 0; box-sizing: border-box; }
            html, body { width: 100%; height: 100%; background: #0B0F19; overflow: hidden; }
            iframe { width: 100%; height: 100%; border: 0; display: block; }
          </style>
        </head>
        <body>
          <iframe
            src="https://www.youtube.com/embed/$videoId?rel=0&modestbranding=1&playsinline=1&fs=1"
            title="YouTube video player"
            frameborder="0"
            allow="accelerometer; autoplay; clipboard-write; encrypted-media; gyroscope; picture-in-picture; web-share; fullscreen"
            referrerpolicy="strict-origin-when-cross-origin"
            allowfullscreen>
          </iframe>
        </body>
        </html>
    """.trimIndent()
}

private fun isRobolectricRuntime(): Boolean =
    Build.FINGERPRINT.equals("robolectric", ignoreCase = true)

/**
 * Isolated embedded YouTube iframe player.
 * Never accesses app storage, health records, or photos.
 * Falls back cleanly in offline mode or JVM screenshot tests.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun YoutubeIframePlayer(
    youtube: YoutubeLink,
    exerciseNameFa: String,
    exerciseNameEn: String,
    onOpenExternal: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val videoId = (youtube as? YoutubeLink.Verified)?.videoId?.takeIf(VALID_VIDEO_ID::matches)
    val lifecycleOwner = LocalLifecycleOwner.current
    var reloadNonce by remember(videoId) { mutableIntStateOf(0) }
    var loadError by remember(videoId, reloadNonce) { mutableStateOf(false) }
    var isLoading by remember(videoId, reloadNonce) { mutableStateOf(videoId != null && !isRobolectricRuntime()) }
    var webViewRef by remember(videoId) { mutableStateOf<WebView?>(null) }

    DisposableEffect(lifecycleOwner, webViewRef) {
        val wv = webViewRef
        if (wv != null) {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_PAUSE -> wv.onPause()
                    Lifecycle.Event.ON_RESUME -> wv.onResume()
                    else -> Unit
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
            }
        } else {
            onDispose {}
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF0B0F19))
            .testTag("youtube_iframe_container"),
        contentAlignment = Alignment.Center,
    ) {
        when {
            videoId == null -> {
                YoutubeFallbackOverlay(
                    title = exerciseNameFa,
                    subtitle = stringResource(R.string.youtube_iframe_search_fallback),
                    primaryLabel = stringResource(R.string.youtube_open_external),
                    onPrimaryClick = onOpenExternal,
                )
            }

            isRobolectricRuntime() -> {
                // Deterministic 16:9 visual card in JVM/Robolectric tests where WebView does not render iframes.
                YoutubePreviewSurface(
                    title = exerciseNameFa,
                    subtitle = exerciseNameEn,
                    onClick = onOpenExternal,
                )
            }

            loadError -> {
                YoutubeFallbackOverlay(
                    title = stringResource(R.string.youtube_iframe_offline_title),
                    subtitle = stringResource(R.string.youtube_iframe_offline_body),
                    primaryLabel = stringResource(R.string.youtube_iframe_retry),
                    onPrimaryClick = {
                        loadError = false
                        reloadNonce += 1
                    },
                    secondaryLabel = stringResource(R.string.youtube_open_external),
                    onSecondaryClick = onOpenExternal,
                )
            }

            else -> {
                key(videoId, reloadNonce) {
                    AndroidView(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("youtube_iframe_webview"),
                        factory = { ctx ->
                            WebView(ctx).apply {
                                setBackgroundColor(AndroidColor.parseColor("#0B0F19"))
                                settings.apply {
                                    javaScriptEnabled = true
                                    domStorageEnabled = true
                                    mediaPlaybackRequiresUserGesture = false
                                    allowFileAccess = false
                                    allowContentAccess = false
                                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                    cacheMode = WebSettings.LOAD_DEFAULT
                                    setSupportZoom(false)
                                    builtInZoomControls = false
                                    displayZoomControls = false
                                }
                                webChromeClient = WebChromeClient()
                                webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(
                                        view: WebView?,
                                        request: WebResourceRequest?,
                                    ): Boolean {
                                        val uri = request?.url
                                        if (isAllowedEmbedHost(uri)) return false
                                        return true
                                    }

                                    override fun onPageFinished(view: WebView?, url: String?) {
                                        isLoading = false
                                    }

                                    override fun onReceivedError(
                                        view: WebView?,
                                        request: WebResourceRequest?,
                                        error: WebResourceError?,
                                    ) {
                                        val host = request?.url?.host?.lowercase().orEmpty()
                                        if (request?.isForMainFrame == true || host.contains("youtube")) {
                                            isLoading = false
                                            loadError = true
                                        }
                                    }
                                }
                                loadDataWithBaseURL(
                                    EMBED_ORIGIN,
                                    buildYoutubeIframeHtml(videoId),
                                    "text/html",
                                    "UTF-8",
                                    null,
                                )
                                webViewRef = this
                            }
                        },
                        onRelease = { view ->
                            if (webViewRef === view) webViewRef = null
                            view.stopLoading()
                            view.loadUrl("about:blank")
                            view.onPause()
                            view.removeAllViews()
                            view.destroy()
                        },
                    )
                }

                if (isLoading) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color(0xCC0B0F19)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFFFF3B30).copy(alpha = 0.92f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "▶",
                                    color = Color.White,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Black,
                                )
                            }
                            Text(
                                text = stringResource(R.string.youtube_iframe_loading),
                                color = Color(0xFFCBD5E1),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun YoutubePreviewSurface(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        color = Color.Transparent,
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.linearGradient(
                    listOf(Color(0xFF111827), Color(0xFF1E293B), Color(0xFF0F172A)),
                ),
            )
            .testTag("youtube_iframe_preview"),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xCCFF0000))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text(
                    text = "YouTube",
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFFF2E2E)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "▶",
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Black,
                    )
                }
                Text(
                    text = title,
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    color = Color(0xFF94A3B8),
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun YoutubeFallbackOverlay(
    title: String,
    subtitle: String,
    primaryLabel: String,
    onPrimaryClick: () -> Unit,
    secondaryLabel: String? = null,
    onSecondaryClick: (() -> Unit)? = null,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(listOf(Color(0xFF131926), Color(0xFF0B0F19))),
            )
            .padding(16.dp)
            .testTag("youtube_iframe_fallback"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = title,
            color = Color(0xFFF8FAFC),
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = subtitle,
            color = Color(0xFF94A3B8),
            fontSize = 12.sp,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(12.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                onClick = onPrimaryClick,
                shape = RoundedCornerShape(999.dp),
                color = Color(0xFFFF5E36),
                modifier = Modifier.heightIn(min = 38.dp),
            ) {
                Box(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                    Text(
                        text = primaryLabel,
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            if (secondaryLabel != null && onSecondaryClick != null) {
                Surface(
                    onClick = onSecondaryClick,
                    shape = RoundedCornerShape(999.dp),
                    color = Color(0xFF1E293B),
                    modifier = Modifier.heightIn(min = 38.dp),
                ) {
                    Box(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                        Text(
                            text = secondaryLabel,
                            color = Color(0xFFE2E8F0),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }
}
