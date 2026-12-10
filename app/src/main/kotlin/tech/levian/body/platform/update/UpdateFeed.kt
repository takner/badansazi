package tech.levian.body.platform.update

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.URI
import java.net.URISyntaxException
import java.net.URL
import java.time.Instant
import javax.net.ssl.HttpsURLConnection
import kotlinx.serialization.json.*
import tech.levian.body.model.UpdateFailure
import tech.levian.body.model.UpdateInfo

internal const val ORIGIN = "https://body.levian.tech"
internal const val MANIFEST_URL = "$ORIGIN/version.json"
internal const val MAX_MANIFEST = 64L * 1024
internal const val MAX_APK = 256L * 1024 * 1024
private val pathSegment = Regex("[A-Za-z0-9_-][A-Za-z0-9._-]*")
private val hash = Regex("[a-fA-F0-9]{64}")

internal class UpdateError(val reason: UpdateFailure) : IOException()

private fun trustedApk(url: String) = try {
    val uri = URI(url)
    val path = uri.rawPath.orEmpty()
    uri.scheme.equals("https", true) && uri.host.equals("body.levian.tech", true) &&
        (uri.port == -1 || uri.port == 443) && uri.rawUserInfo == null && uri.rawQuery == null &&
        uri.rawFragment == null && path.endsWith(".apk", ignoreCase = true) &&
        path.removePrefix("/").split('/').all(pathSegment::matches)
} catch (_: URISyntaxException) {
    false
}

internal fun UpdateInfo.validate() {
    if (!trustedApk(apkUrl)) throw UpdateError(UpdateFailure.UNTRUSTED_URL)
    if (versionCode <= 0 || minSdk <= 0 || versionName.isBlank() || notesFa.isBlank() ||
        !hash.matches(sha256) || sizeBytes !in 1..MAX_APK) throw UpdateError(UpdateFailure.INVALID_MANIFEST)
}

internal fun parseManifest(bytes: ByteArray): UpdateInfo = try {
    val fields = Json.parseToJsonElement(bytes.decodeToString(throwOnInvalidSequence = true)).jsonObject
    fun string(key: String) = fields.getValue(key).jsonPrimitive.also { require(it.isString) }.content
    fun number(key: String) = fields.getValue(key).jsonPrimitive.also { require(!it.isString) }
    UpdateInfo(number("versionCode").int, string("versionName"), string("apkUrl"), string("sha256"),
        number("sizeBytes").long, number("minSdk").int, string("notesFa"), Instant.parse(string("releasedAt")))
        .also { it.validate() }
} catch (e: UpdateError) {
    throw e
} catch (_: Exception) {
    throw UpdateError(UpdateFailure.INVALID_MANIFEST)
}

/** Enforce the byte budget even for chunked responses and dishonest Content-Length headers. */
internal fun InputStream.copyBounded(out: OutputStream, limit: Long, overflow: UpdateFailure, checkpoint: () -> Unit = {}): Long {
    val buffer = ByteArray(32 * 1024)
    var total = 0L
    while (true) {
        checkpoint()
        val read = read(buffer)
        if (read == -1) return total
        total += read
        if (total > limit) throw UpdateError(overflow)
        out.write(buffer, 0, read)
    }
}

internal class UpdateFeed(
    private val connect: (URL) -> HttpsURLConnection = { it.openConnection() as HttpsURLConnection },
) {
    fun <T> get(url: String, limit: Long, read: (InputStream) -> T): T {
        if (url != MANIFEST_URL && !trustedApk(url)) throw UpdateError(UpdateFailure.UNTRUSTED_URL)
        val connection = connect(URL(url))
        try {
            connection.apply {
                instanceFollowRedirects = false
                useCaches = false
                requestMethod = "GET"
                connectTimeout = 8_000
                readTimeout = 15_000
                setRequestProperty("User-Agent", "Badansazi")
                setRequestProperty("Accept-Encoding", "identity")
            }
            val status = connection.responseCode
            if (status in 300..399) throw UpdateError(UpdateFailure.UNTRUSTED_URL)
            if (status != 200) throw UpdateError(UpdateFailure.UNAVAILABLE)
            if (connection.contentLengthLong > limit) throw UpdateError(
                if (url == MANIFEST_URL) UpdateFailure.INVALID_MANIFEST else UpdateFailure.INCOMPLETE_DOWNLOAD
            )
            return connection.inputStream.use(read)
        } catch (_: javax.net.ssl.SSLException) {
            throw UpdateError(UpdateFailure.NETWORK)
        } catch (_: java.net.SocketException) {
            throw UpdateError(UpdateFailure.NETWORK)
        } catch (_: java.net.SocketTimeoutException) {
            throw UpdateError(UpdateFailure.NETWORK)
        } finally {
            connection.disconnect()
        }
    }
}
