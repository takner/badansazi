package tech.levian.body.di

import android.app.Application
import kotlinx.coroutines.*
import tech.levian.body.data.openGym

class GymApplication : Application() {
    internal val dependencies = CoroutineScope(SupervisorJob() + Dispatchers.IO).async(start = CoroutineStart.LAZY) {
        openGym(this@GymApplication)
    }
}
