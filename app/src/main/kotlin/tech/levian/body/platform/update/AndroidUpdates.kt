package tech.levian.body.platform.update

import android.content.Context
import android.os.Build
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.UnknownHostException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.security.DigestInputStream
import java.security.MessageDigest
import java.time.Clock
import java.time.Duration
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import tech.levian.body.contract.UpdateService
import tech.levian.body.model.DownloadResult
import tech.levian.body.model.InstallPermission
import tech.levian.body.model.InstallerResult
import tech.levian.body.model.UpdateCheck
import tech.levian.body.model.UpdateFailure
import tech.levian.body.model.UpdateInfo

internal class AndroidUpdates(
    private val context: Context,
    private val feed: UpdateFeed = UpdateFeed(),
    private val clock: Clock = Clock.systemUTC(),
) : UpdateService {
    private val installer = AndroidInstaller(context)
    private val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
    override val automaticChecks = MutableStateFlow(prefs.getBoolean("automatic", true))
    override val latestCheck = MutableStateFlow<UpdateCheck?>(null)
    private val checks = Mutex()
    private val files = Mutex()
    private val stage = File(context.cacheDir, "update-staging")
    private val verified = File(context.cacheDir, "verified-updates")

    override suspend fun setAutomaticChecks(enabled: Boolean) = withContext(Dispatchers.IO) {
        synchronized(prefs) {
            prefs.edit().putBoolean("automatic", enabled).apply()
            automaticChecks.value = enabled
        }
    }

    suspend fun onOpen() = withContext(Dispatchers.IO) {
        files.withLock {
            stage.listFiles()?.forEach { it.delete() }
            // The installer can still be reading an earlier handoff until its version is installed.
            val current = installer.installedVersion()
            verified.listFiles()?.forEach { apk ->
                val code = apk.name.substringBefore('-').toLongOrNull()
                if (code != null && code <= current) apk.delete()
            }
        }
        checks.withLock {
            if (!automaticChecks.value) return@withLock
            val now = clock.millis()
            val last = prefs.getLong("lastAttempt", 0L)
            if (last > 0 && now - last < Duration.ofDays(1).toMillis()) return@withLock
            // Persist the attempt before the request, including failures and process death.
            if (prefs.edit().putLong("lastAttempt", now).commit()) latestCheck.value = fetchManifest()
        }
    }

    override suspend fun check(): UpdateCheck = withContext(Dispatchers.IO) {
        checks.withLock { fetchManifest().also { latestCheck.value = it } }
    }

    private fun fetchManifest(): UpdateCheck = try {
        val info = feed.get(MANIFEST_URL, MAX_MANIFEST) {
            val out = ByteArrayOutputStream()
            it.copyBounded(out, MAX_MANIFEST, UpdateFailure.INVALID_MANIFEST)
            parseManifest(out.toByteArray())
        }
        when {
            info.versionCode <= installer.installedVersion() -> UpdateCheck.UpToDate
            info.minSdk > Build.VERSION.SDK_INT -> UpdateCheck.Failed(UpdateFailure.INCOMPATIBLE_SDK)
            else -> UpdateCheck.Available(info)
        }
    } catch (e: UpdateError) {
        UpdateCheck.Failed(e.reason)
    } catch (_: UnknownHostException) {
        UpdateCheck.Offline
    } catch (_: IOException) {
        UpdateCheck.Failed(UpdateFailure.NETWORK)
    } catch (_: SecurityException) {
        UpdateCheck.Failed(UpdateFailure.UNAVAILABLE)
    }

    private fun target(info: UpdateInfo) = File(verified, "${info.versionCode}-${info.sha256.lowercase()}.apk")

    override suspend fun download(info: UpdateInfo): DownloadResult = withContext(Dispatchers.IO) {
        files.withLock {
            try {
                info.validate()
                if (info.versionCode <= installer.installedVersion()) throw UpdateError(UpdateFailure.INVALID_APK)
                if (info.minSdk > Build.VERSION.SDK_INT) throw UpdateError(UpdateFailure.INCOMPATIBLE_SDK)
                stage.mkdirs()
                stage.listFiles()?.forEach { it.delete() }
                if (stage.usableSpace < info.sizeBytes) throw UpdateError(UpdateFailure.INSUFFICIENT_SPACE)
                val temp = File.createTempFile("pending-", ".apk", stage)
                try {
                    val hash = MessageDigest.getInstance("SHA-256")
                    val count = feed.get(info.apkUrl, info.sizeBytes) { input ->
                        temp.outputStream().use { output ->
                            DigestInputStream(input, hash).copyBounded(output, info.sizeBytes, UpdateFailure.INCOMPLETE_DOWNLOAD) {
                                ensureActive()
                            }
                        }
                    }
                    ensureActive()
                    if (count != info.sizeBytes) throw UpdateError(UpdateFailure.INCOMPLETE_DOWNLOAD)
                    if (!hash.hex().equals(info.sha256, ignoreCase = true)) return@withLock DownloadResult.HashMismatch
                    if (!installer.matches(temp, info)) throw UpdateError(UpdateFailure.INVALID_APK)
                    verified.mkdirs()
                    val apk = target(info)
                    Files.move(temp.toPath(), apk.toPath(), ATOMIC_MOVE)
                    DownloadResult.Verified(apk.path)
                } finally {
                    temp.delete()
                }
            } catch (e: UpdateError) {
                DownloadResult.Failed(e.reason)
            } catch (_: UnknownHostException) {
                DownloadResult.Failed(UpdateFailure.NETWORK)
            } catch (_: IOException) {
                DownloadResult.Failed(UpdateFailure.INCOMPLETE_DOWNLOAD)
            } catch (_: SecurityException) {
                DownloadResult.Failed(UpdateFailure.UNAVAILABLE)
            }
        }
    }

    override fun installPermission() = installer.permission()
    override fun openInstallSettings() = installer.settings()

    override suspend fun install(info: UpdateInfo): InstallerResult = withContext(Dispatchers.IO) {
        files.withLock {
            try {
                info.validate()
                val apk = target(info)
                if (!apk.isFile) return@withLock InstallerResult.INVALID_APK
                if (apk.length() != info.sizeBytes) {
                    apk.delete()
                    return@withLock InstallerResult.INVALID_APK
                }
                val hash = MessageDigest.getInstance("SHA-256")
                apk.inputStream().use { input ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        hash.update(buffer, 0, count)
                    }
                }
                if (!hash.hex().equals(info.sha256, ignoreCase = true) || !installer.matches(apk, info)) {
                    apk.delete()
                    return@withLock InstallerResult.INVALID_APK
                }
                when (installPermission()) {
                    InstallPermission.REQUIRED -> InstallerResult.PERMISSION_REQUIRED
                    InstallPermission.UNAVAILABLE -> InstallerResult.UNAVAILABLE
                    InstallPermission.ALLOWED -> if (installer.open(apk)) InstallerResult.OPENED else InstallerResult.UNAVAILABLE
                }
            } catch (_: IOException) {
                InstallerResult.INVALID_APK
            } catch (_: SecurityException) {
                InstallerResult.UNAVAILABLE
            }
        }
    }

    private fun MessageDigest.hex() = digest().joinToString("") { "%02x".format(it) }
}
