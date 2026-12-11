package tech.levian.body.model

import java.time.Instant

enum class BackupFailure { WRONG_PASSWORD, CORRUPT, NEWER_SCHEMA, NO_SPACE, FILE_UNAVAILABLE, EMPTY_PASSWORD, PREVIEW_REQUIRED, UNAVAILABLE }
data class BackupInfo(
    val createdAt: Instant, val sessionCount: Int, val setCount: Int, val photoCount: Int,
    val schemaVersion: Int, val appVersionCode: Int, val photosIncluded: Boolean = photoCount > 0,
)
sealed interface BackupResult {
    data class Exported(val info: BackupInfo) : BackupResult
    data class Failed(val cause: BackupFailure) : BackupResult
}
sealed interface InspectResult {
    data class Valid(val info: BackupInfo) : InspectResult
    data class Failed(val cause: BackupFailure) : InspectResult
}
sealed interface RestoreResult {
    data class Restored(val info: BackupInfo) : RestoreResult
    data class Failed(val cause: BackupFailure) : RestoreResult
}
data class UpdateInfo(
    val versionCode: Int, val versionName: String, val apkUrl: String, val sha256: String,
    val sizeBytes: Long, val minSdk: Int, val notesFa: String, val releasedAt: Instant,
)
enum class UpdateFailure { NETWORK, INVALID_MANIFEST, UNTRUSTED_URL, INSUFFICIENT_SPACE, INCOMPLETE_DOWNLOAD, UNAVAILABLE, INVALID_APK, INCOMPATIBLE_SDK }
sealed interface UpdateCheck {
    data object UpToDate : UpdateCheck
    data class Available(val info: UpdateInfo) : UpdateCheck
    data object Offline : UpdateCheck
    data class Failed(val cause: UpdateFailure) : UpdateCheck
}
sealed interface DownloadResult {
    data class Verified(val path: String) : DownloadResult
    data object HashMismatch : DownloadResult
    data class Failed(val cause: UpdateFailure) : DownloadResult
}

enum class InstallPermission { ALLOWED, REQUIRED, UNAVAILABLE }
enum class InstallerResult { OPENED, PERMISSION_REQUIRED, INVALID_APK, UNAVAILABLE }
