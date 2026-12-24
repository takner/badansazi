package tech.levian.body.platform.video

import android.content.Context
import android.net.Uri
import android.net.http.SslCertificate
import android.net.http.SslError
import android.webkit.SslErrorHandler
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import androidx.test.core.app.ApplicationProvider
import java.util.Date
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow
import tech.levian.body.BuildConfig

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], shadows = [PlayerClientTest.SslHandler::class])
class PlayerClientTest {
    @Implements(SslErrorHandler::class)
    class SslHandler {
        var cancelled = 0
        @Implementation fun cancel() { cancelled++ }
        @Implementation fun proceed() { fail("An untrusted certificate must never be accepted") }
    }

    private val origin = "https://${BuildConfig.APPLICATION_ID}"
    private val embed = "https://www.youtube-nocookie.com/embed/hWbUlkb5Ms4?enablejsapi=1&origin=$origin"
    private val essentials = listOf(
        "$origin/", embed, "https://www.youtube.com/iframe_api",
        "https://www.youtube.com/s/player/version/www-widgetapi.vflset/www-widgetapi.js",
    )
    private val optional = listOf(
        "$origin/favicon.ico", "https://body.levian.tech/favicon.ico", "https://i.ytimg.com/thumbnail.jpg",
        "https://www.youtube-nocookie.com/embed/establish_zw", "https://www.youtube.com/youtubei/v1/log_event",
        "https://example.org/iframe_api",
    )

    @Test fun wrapperIdentifiesTheInstalledApp() {
        val html = playerHtml("hWbUlkb5Ms4")
        assertTrue(html.contains(embed.replace("&", "&amp;")))
        assertTrue(html.contains("strict-origin-when-cross-origin"))
    }

    @Suppress("DEPRECATION")
    @Test fun cancelEverySslFailureButOnlyStopForEssentialResources() {
        val view = WebView(ApplicationProvider.getApplicationContext<Context>())
        val events = mutableListOf<PlayerState>()
        val client = PlayerClient { events.add(it) }
        val cert = SslCertificate("CN=Test", "CN=Test", Date(0), Date(1))
        for (url in optional + essentials) {
            val handler = Shadow.newInstanceOf(SslErrorHandler::class.java)
            client.onReceivedSslError(view, handler, SslError(SslError.SSL_UNTRUSTED, cert, url))
            assertEquals(url, 1, Shadow.extract<SslHandler>(handler).cancelled)
            assertEquals(url, if (url in essentials) listOf(PlayerState.ERROR) else emptyList(), events)
            events.clear()
        }
        view.destroy()
    }

    @Test fun httpFailuresDistinguishEmbeddedPlayerAndApiFromOtherSubresources() {
        val view = WebView(ApplicationProvider.getApplicationContext<Context>())
        val events = mutableListOf<PlayerState>()
        val client = PlayerClient { events.add(it) }
        val failure = WebResourceResponse("text/plain", "UTF-8", 404, "Missing", emptyMap(), null)
        for (url in optional + essentials) {
            val request = object : WebResourceRequest {
                override fun getUrl() = Uri.parse(url)
                override fun isForMainFrame() = url == "$origin/"
                override fun isRedirect() = false
                override fun hasGesture() = false
                override fun getMethod() = "GET"
                override fun getRequestHeaders() = emptyMap<String, String>()
            }
            client.onReceivedHttpError(view, request, failure)
            assertEquals(url, if (url in essentials) listOf(PlayerState.ERROR) else emptyList(), events)
            events.clear()
        }
        view.destroy()
    }
}
