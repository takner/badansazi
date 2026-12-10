package tech.levian.body.platform

import android.content.Intent

/** Pass the resulting content URI to BackupService. The picker grants access to this document only. */
object BackupDocuments {
    fun create() = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
        .putExtra(Intent.EXTRA_LOCAL_ONLY, true)
        .setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE, "badansazi.bsbak")
    fun open() = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
        .putExtra(Intent.EXTRA_LOCAL_ONLY, true)
        .setType("*/*")
}
