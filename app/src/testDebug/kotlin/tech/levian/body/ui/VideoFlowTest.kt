package tech.levian.body.ui

import android.content.Context
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import java.time.Clock
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import tech.levian.body.model.*
import tech.levian.body.platform.video.*
import tech.levian.body.ui.components.ExerciseMediaStage
import tech.levian.body.ui.theme.BadansaziTheme

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "fa-rIR-w360dp-h800dp-port-mdpi")
class VideoFlowTest {
    private val harness = ComposeTestHarness()
    @get:Rule val rule = harness.rule
    private val compose get() = harness.compose

    @Test fun playerRestrictsFramesScriptsAndFormsAndNeverGrantsPopupOrNavigationPermissions() {
        val exercise = BundledCatalogHelper.realCatalog(Clock.systemUTC()).exercise("straight_arm_pulldown")!!
        val html = playerHtml((exercise.youtube as YoutubeLink.Verified).videoId)
        val iframe = html.substringAfter("<iframe").substringBefore(">")
        assertTrue(iframe.contains("sandbox=\"allow-scripts allow-same-origin\""))
        val head = html.substringBefore("</head>")
        assertTrue(head.contains("Content-Security-Policy"))
        assertTrue(head.contains("default-src 'none'"))
        assertTrue(head.contains("form-action 'none'"))
        assertTrue(head.contains("base-uri 'none'"))
        assertTrue(head.contains("frame-src https://www.youtube-nocookie.com;"))
        val nonce = html.substringAfter("<script nonce=\"").substringBefore('"')
        assertTrue(head.contains("script-src 'nonce-$nonce' https://www.youtube.com;"))
        assertFalse(head.contains("unsafe-inline"))
    }

    @Test fun unanimatedExerciseKeepsFullCuesAndOnlyCreatesPlayerOnTap() {
        val catalog = BundledCatalogHelper.realCatalog(Clock.systemUTC())
        val exercise = requireNotNull(catalog.exercise("straight_arm_pulldown"))
        val link = exercise.youtube as YoutubeLink.Verified
        val html = playerHtml(link.videoId)
        assertTrue(html.contains("www.youtube-nocookie.com/embed/${link.videoId}"))
        assertTrue(html.contains("fs=0"))
        assertFalse(html.contains("allowfullscreen"))
        assertTrue(html.contains("onError:"))
        var created = 0
        var disposed = 0
        var external: YoutubeLink? = null
        lateinit var emit: (PlayerState) -> Unit
        val fake: PlayerContent = { id, report ->
            DisposableEffect(id) {
                assertEquals(link.videoId, id)
                created++
                emit = report
                onDispose { disposed++ }
            }
        }
        compose.setContent {
            BadansaziTheme(darkTheme = false) {
                CompositionLocalProvider(LocalPlayerContent provides fake) {
                    ExerciseMediaStage(exercise, catalog.media(exercise.id), { external = it })
                }
            }
        }
        compose.onNodeWithTag("exercise_media_animated").assertDoesNotExist()
        exercise.cuesFa.forEach { compose.onNodeWithText(it, substring = true).assertIsDisplayed() }
        assertEquals(0, created)
        compose.onNodeWithTag("youtube_button").performClick()
        compose.onNodeWithTag("youtube_iframe_container").assertHeightIsAtLeast(600.dp)
        compose.runOnIdle { emit(PlayerState.OFFLINE) }
        compose.onNodeWithText("ویدیو نیاز به اینترنت دارد").assertIsDisplayed()
        compose.onNodeWithTag("youtube_iframe_container").assertDoesNotExist()
        compose.onNodeWithTag("youtube_button").performClick()
        compose.runOnIdle { emit(PlayerState.READY) }
        compose.runOnIdle { emit(PlayerState.ERROR) }
        compose.onNodeWithTag("video_retry").performClick()
        compose.runOnIdle { emit(PlayerState.ERROR) }
        compose.onNodeWithText("باز کردن در یوتیوب").performClick()
        compose.waitForIdle()
        assertEquals(link, external)
        assertEquals(3, created)
        assertEquals(created, disposed)
    }

    @Test fun failedYoutubeSubresourceDoesNotReplacePlayingVideo() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val view = WebView(context)
        val events = mutableListOf<PlayerState>()
        val client = PlayerClient { events.add(it) }
        fun request(main: Boolean) = object : WebResourceRequest {
            override fun getUrl(): Uri = Uri.parse("https://www.youtube-nocookie.com/")
            override fun isForMainFrame() = main
            override fun isRedirect() = false
            override fun hasGesture() = false
            override fun getMethod() = "GET"
            override fun getRequestHeaders() = emptyMap<String, String>()
        }
        val failure = WebResourceResponse("text/plain", "UTF-8", 404, "Missing", emptyMap(), null)
        client.onReceivedHttpError(view, request(false), failure)
        assertTrue(events.isEmpty())
        client.onReceivedHttpError(view, request(true), failure)
        assertEquals(listOf(PlayerState.ERROR), events)
        view.destroy()
    }
}
