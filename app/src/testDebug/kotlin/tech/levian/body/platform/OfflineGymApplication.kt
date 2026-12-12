package tech.levian.body.platform

import tech.levian.body.di.GymApplication

/** Activity tests start with automatic update checks disabled. */
open class OfflineGymApplication : GymApplication() {
    override fun onCreate() {
        super.onCreate()
        getSharedPreferences("updates", MODE_PRIVATE).edit().putBoolean("automatic", false).commit()
    }
}
