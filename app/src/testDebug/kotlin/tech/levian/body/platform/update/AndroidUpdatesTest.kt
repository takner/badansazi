package tech.levian.body.platform.update

import android.content.Intent
import android.content.pm.*
import android.os.Build
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.net.URL
import java.net.UnknownHostException
import java.security.MessageDigest
import java.security.cert.Certificate
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLHandshakeException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import tech.levian.body.model.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@Suppress("DEPRECATION")
class AndroidUpdatesTest {
    private val app = RuntimeEnvironment.getApplication()
    private val pm = shadowOf(app.packageManager)
    private val bytes = "synthetic APK contents".toByteArray()
    private val digest = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    private val info = UpdateInfo(2, "0.2", "$ORIGIN/releases/body-2.apk", digest, bytes.size.toLong(),
        26, "آزمون", Instant.parse("2026-12-10T00:00:00Z"))
    private val manifest = """{"versionCode":2,"versionName":"0.2","apkUrl":"${info.apkUrl}","sha256":"$digest",
        "sizeBytes":${bytes.size},"minSdk":26,"notesFa":"آزمون","releasedAt":"${info.releasedAt}"}"""
    private val requests = mutableListOf<String>()
    private var status = 200
    private var length = -1L
    private var failure: IOException? = null
    private var body = bytes
    private var candidate = archive()
    private val staging = File(app.cacheDir, "update-staging")
    private val feed = UpdateFeed { url ->
        requests.add(url.toString())
        FakeConnection(url)
    }

    private inner class FakeConnection(url: URL) : HttpsURLConnection(url) {
        override fun getResponseCode(): Int {
            assertFalse(instanceFollowRedirects)
            assertFalse(useCaches)
            assertEquals("GET", requestMethod)
            assertEquals(setOf("User-Agent", "Accept-Encoding"), requestProperties.keys)
            assertEquals("Badansazi", getRequestProperty("User-Agent"))
            failure?.let { throw it }
            return status
        }
        override fun getInputStream() = body.inputStream().also {
            if (url.toString() == info.apkUrl) {
                pm.setPackageArchiveInfo(staging.listFiles()!!.single().path, candidate)
            }
        }
        override fun getContentLengthLong() = length
        override fun connect() {}
        override fun disconnect() {}
        override fun usingProxy() = false
        override fun getCipherSuite() = ""
        override fun getLocalCertificates(): Array<Certificate>? = null
        override fun getServerCertificates(): Array<Certificate> = emptyArray()
    }

    private fun archive(name: String = app.packageName, code: Long = 2, vararg signer: String = arrayOf("01")) =
        PackageInfo().apply {
            packageName = name
            applicationInfo = ApplicationInfo().apply { packageName = name; minSdkVersion = 26 }
            signatures = signer.map(::Signature).toTypedArray()
            if (Build.VERSION.SDK_INT >= 28) {
                longVersionCode = code
                signingInfo = SigningInfo().also { shadowOf(it).setSignatures(signatures) }
            } else versionCode = code.toInt()
        }

    private fun installCurrent(code: Long) {
        val original = app.packageManager.getPackageInfo(app.packageName,
            PackageManager.GET_PROVIDERS or PackageManager.GET_META_DATA)
        pm.installPackage(archive(code = code).apply {
            applicationInfo = original.applicationInfo
            providers = original.providers
        })
    }

    private fun service(at: Instant = info.releasedAt) = AndroidUpdates(app, feed, Clock.fixed(at, ZoneOffset.UTC))

    @Test fun checkValidatesAllFieldsAndDoesNotFetchApk() = runBlocking {
        installCurrent(1)
        val updates = service()
        body = manifest.toByteArray()
        assertEquals(UpdateCheck.Available(info), updates.check())
        val incompatible = info.copy(minSdk = Build.VERSION.SDK_INT + 1)
        body = manifest.replace("\"minSdk\":26", "\"minSdk\":${incompatible.minSdk}").toByteArray()
        assertEquals(UpdateCheck.Failed(UpdateFailure.INCOMPATIBLE_SDK), updates.check())
        assertEquals(DownloadResult.Failed(UpdateFailure.INCOMPATIBLE_SDK), updates.download(incompatible))
        body = manifest.toByteArray()
        installCurrent(2)
        assertEquals(UpdateCheck.UpToDate, updates.check())
        for (invalid in listOf(manifest.replace("آزمون", ""), manifest.replace(":2,", ":\"2\","),
            manifest.replace("\"minSdk\"", "\"missing\""), manifest.replace(digest, "x"),
            manifest.replace(":${bytes.size},", ":${MAX_APK + 1},"))) {
            body = invalid.toByteArray()
            assertEquals(UpdateCheck.Failed(UpdateFailure.INVALID_MANIFEST), updates.check())
        }
        assertEquals(setOf(MANIFEST_URL), requests.toSet())
    }

    @Test fun rejectsForeignOrAmbiguousUrlsBeforeAnyApkRequest() = runBlocking {
        val updates = service()
        for (url in listOf("http://body.levian.tech/a.apk", "$ORIGIN.evil/a.apk", "$ORIGIN@evil/a.apk",
            "$ORIGIN:8443/a.apk", "$ORIGIN/../a.apk", "$ORIGIN/a.apk?owner=x", "$ORIGIN/a.apk#x",
            "$ORIGIN/a%2fb.apk", "https://evil/a.apk", "$ORIGIN/version.json")) {
            body = manifest.replace(info.apkUrl, url).toByteArray()
            assertEquals(UpdateCheck.Failed(UpdateFailure.UNTRUSTED_URL), updates.check())
            assertEquals(DownloadResult.Failed(UpdateFailure.UNTRUSTED_URL), updates.download(info.copy(apkUrl = url)))
        }
        assertEquals(setOf(MANIFEST_URL), requests.toSet())
    }

    @Test fun dnsTls404AndRedirectAreQuietAndBounded() = runBlocking {
        val updates = service()
        failure = UnknownHostException()
        assertEquals(UpdateCheck.Offline, updates.check())
        failure = SSLHandshakeException("fixture")
        assertEquals(UpdateCheck.Failed(UpdateFailure.NETWORK), updates.check())
        failure = null
        status = 404
        assertEquals(UpdateCheck.Failed(UpdateFailure.UNAVAILABLE), updates.check())
        status = 302
        assertEquals(UpdateCheck.Failed(UpdateFailure.UNTRUSTED_URL), updates.check())
        status = 200
        length = MAX_MANIFEST + 1
        assertEquals(UpdateCheck.Failed(UpdateFailure.INVALID_MANIFEST), updates.check())
        length = -1L
        body = ByteArray(MAX_MANIFEST.toInt() + 1)
        assertEquals(UpdateCheck.Failed(UpdateFailure.INVALID_MANIFEST), updates.check())
        assertEquals(List(6) { MANIFEST_URL }, requests)
    }

    @Test fun automaticChecksUseDurableAttemptTimeAndOptOut() = runBlocking {
        val now = info.releasedAt
        status = 404
        service(now).onOpen()
        service(now.plusSeconds(86_399)).onOpen()
        assertEquals(1, requests.size)
        service(now.plusSeconds(86_400)).onOpen()
        assertEquals(2, requests.size)
        service().setAutomaticChecks(false)
        val later = service(now.plusSeconds(2 * 86_400))
        assertFalse(later.automaticChecks.value)
        later.onOpen()
        assertEquals(2, requests.size)
        later.check()
        assertEquals(3, requests.size)
    }

    @Test fun partialOversizeHashMismatchAndRedirectsNeverReachInstaller() = runBlocking {
        installCurrent(1)
        val updates = service()
        for (size in listOf(bytes.size - 1, bytes.size + 1)) {
            body = bytes.copyOf(size)
            assertEquals(DownloadResult.Failed(UpdateFailure.INCOMPLETE_DOWNLOAD), updates.download(info))
        }
        body = ByteArray(bytes.size)
        assertEquals(DownloadResult.HashMismatch, updates.download(info))
        status = 307
        assertEquals(DownloadResult.Failed(UpdateFailure.UNTRUSTED_URL), updates.download(info))
        status = 200
        failure = SSLHandshakeException("fixture")
        assertTrue(updates.download(info) is DownloadResult.Failed)
        assertEquals(InstallerResult.INVALID_APK, updates.install(info))
        assertTrue(staging.listFiles().orEmpty().isEmpty())
        assertNull(shadowOf(app).nextStartedActivity)
    }

    @Test fun reopeningRemovesInterruptedFilesAndRetiresAnInstalledVersion() = runBlocking {
        installCurrent(1)
        val updates = service()
        val apk = File((updates.download(info) as DownloadResult.Verified).path)
        val partial = File(staging, "interrupted.apk").apply { writeBytes(bytes.copyOf(1)) }
        updates.setAutomaticChecks(false)
        service().onOpen()
        assertFalse(partial.exists())
        assertTrue(apk.exists())
        installCurrent(2)
        service().onOpen()
        assertFalse(apk.exists())
        assertEquals(listOf(info.apkUrl), requests)
    }

    @Test fun aTruncatedCacheFileIsRemovedBeforeHandoff() = runBlocking {
        installCurrent(1)
        val updates = service()
        val apk = File((updates.download(info) as DownloadResult.Verified).path)
        apk.writeBytes(bytes.copyOf(1))
        assertEquals(InstallerResult.INVALID_APK, updates.install(info))
        assertFalse(apk.exists())
        assertNull(shadowOf(app).nextStartedActivity)
    }

    @Test fun signingPackageAndVersionMustMatchAndBeNewer() = runBlocking {
        installCurrent(1)
        val updates = service()
        for (invalid in listOf(archive(name = "local.other"), archive(code = 3),
            archive(code = 0x100000002L), archive(signer = arrayOf("02")),
            archive(signer = arrayOf("01", "02")), archive(signer = emptyArray()))) {
            candidate = invalid
            assertEquals(DownloadResult.Failed(UpdateFailure.INVALID_APK), updates.download(info))
        }
        installCurrent(2)
        val count = requests.size
        assertEquals(DownloadResult.Failed(UpdateFailure.INVALID_APK), updates.download(info))
        assertEquals(count, requests.size)
        assertTrue(staging.listFiles().orEmpty().isEmpty())
    }

    @Test @Config(sdk = [26])
    fun oldestSupportedAndroidChecksBothLegacySignerArrays() = runBlocking {
        installCurrent(1)
        val updates = service()
        candidate = archive(signer = arrayOf("02"))
        assertEquals(DownloadResult.Failed(UpdateFailure.INVALID_APK), updates.download(info))
        candidate = archive()
        assertTrue(updates.download(info) is DownloadResult.Verified)
    }

    @Test fun verifiedApkRequiresPermissionAndOnlyGrantsReadAccessToSystemHandler() = runBlocking {
        installCurrent(1)
        val updates = service()
        val apk = File((updates.download(info) as DownloadResult.Verified).path)
        pm.setPackageArchiveInfo(apk.path, candidate)
        pm.setCanRequestPackageInstalls(false)
        assertEquals(InstallPermission.REQUIRED, updates.installPermission())
        assertEquals(InstallerResult.PERMISSION_REQUIRED, updates.install(info))
        assertNull(shadowOf(app).nextStartedActivity)
        assertTrue(updates.openInstallSettings())
        assertEquals("package:${app.packageName}", shadowOf(app).nextStartedActivity.dataString)
        pm.setCanRequestPackageInstalls(true)
        val uri = FileProvider.getUriForFile(app, "${app.packageName}.updates", apk)
        val intent = Intent(Intent.ACTION_INSTALL_PACKAGE).setDataAndType(uri, "application/vnd.android.package-archive")
        val handler = ResolveInfo().apply {
            isDefault = true
            activityInfo = ActivityInfo().apply {
                packageName = "local.installer"; name = "Install"; exported = true
                applicationInfo = ApplicationInfo().apply { flags = ApplicationInfo.FLAG_SYSTEM }
            }
        }
        pm.addResolveInfoForIntent(intent, handler)
        assertEquals(InstallerResult.OPENED, updates.install(info))
        val opened = shadowOf(app).nextStartedActivity
        assertEquals(uri, opened.data)
        assertEquals("local.installer", opened.component?.packageName)
        assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, opened.flags and
            (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION))
        apk.writeBytes(ByteArray(bytes.size))
        assertEquals(InstallerResult.INVALID_APK, updates.install(info))
        assertFalse(apk.exists())
        assertNull(shadowOf(app).nextStartedActivity)
    }
}
