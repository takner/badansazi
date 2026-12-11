package tech.levian.body.platform.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File
import tech.levian.body.model.InstallPermission
import tech.levian.body.model.UpdateInfo

class UpdateFileProvider : FileProvider()

@Suppress("DEPRECATION")
internal class AndroidInstaller(private val context: Context) {
    private val pm get() = context.packageManager
    private val flags get() = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
    private fun PackageInfo.code() = if (Build.VERSION.SDK_INT >= 28) longVersionCode else versionCode.toLong()
    private fun PackageInfo.signers(): Set<Signature> = if (Build.VERSION.SDK_INT >= 28) {
        signingInfo?.apkContentsSigners.orEmpty().toSet()
    } else signatures.orEmpty().toSet()

    fun installedVersion() = pm.getPackageInfo(context.packageName, 0).code()

    fun matches(file: File, info: UpdateInfo): Boolean {
        val archive = pm.getPackageArchiveInfo(file.path, flags) ?: return false
        val installed = pm.getPackageInfo(context.packageName, flags)
        val signers = installed.signers()
        return archive.packageName == context.packageName && archive.code() == info.versionCode.toLong() &&
            archive.code() > installed.code() && signers.isNotEmpty() && archive.signers() == signers &&
            archive.applicationInfo?.minSdkVersion == info.minSdk && info.minSdk <= Build.VERSION.SDK_INT
    }

    fun permission() = try {
        if (pm.canRequestPackageInstalls()) InstallPermission.ALLOWED else InstallPermission.REQUIRED
    } catch (_: SecurityException) {
        InstallPermission.UNAVAILABLE
    }

    fun settings() = start(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")))

    fun open(file: File): Boolean {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", file)
        val intent = Intent(Intent.ACTION_INSTALL_PACKAGE).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val handler = pm.queryIntentActivities(intent, PackageManager.MATCH_SYSTEM_ONLY or PackageManager.MATCH_DEFAULT_ONLY)
            .firstOrNull { it.activityInfo.exported }?.activityInfo ?: return false
        return start(intent.setClassName(handler.packageName, handler.name))
    }

    private fun start(intent: Intent) = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: android.content.ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}
