package tech.levian.body.data

import android.content.Context
import java.time.*
import tech.levian.body.contract.*
import tech.levian.body.model.Equipment

internal fun GymRepositories.backup(context: Context, versionCode: Int, files: BackupFiles = SafFiles(context)) =
    GymBackup(context, store, versionCode, files) { staged ->
        val gear = staged.gym().gear().associate { it.id to it.item.unpack<Equipment>() }
        replaceGear(gear) {
            store.transaction { replaceTables(store.db.openHelper.writableDatabase, staged.openHelper.readableDatabase) }
        }
    }

suspend fun openGym(context: Context, clock: Clock = DeviceClock): AppContainer =
    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        GymBackup.clearAbandonedStaging(context)
        val repositories = GymRepositories(GymStore(GymDatabase.open(context), TrainingData.load(context.assets, legacyAndroid = true), clock)) {
            val manager = context.getSystemService(android.app.NotificationManager::class.java)
            (android.os.Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED) && manager.areNotificationsEnabled() &&
                manager.getNotificationChannel("training_reminders")?.importance != android.app.NotificationManager.IMPORTANCE_NONE
        }
        repositories.initializeGear(context)
        @Suppress("DEPRECATION")
        val versionCode = context.packageManager.getPackageInfo(context.packageName, 0).versionCode
        repositories.container(repositories.backup(context, versionCode))
    }

private object DeviceClock : Clock() {
    override fun instant(): Instant = Instant.now()
    override fun getZone(): ZoneId = ZoneId.systemDefault()
    override fun withZone(zone: ZoneId): Clock = Clock.system(zone)
}
