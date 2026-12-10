package tech.levian.body.di

import android.app.Application
import kotlinx.coroutines.*
import tech.levian.body.data.openGym
import tech.levian.body.platform.RestDelivery
import tech.levian.body.platform.RestFeedback

class GymApplication : Application() {
    internal val restFeedback by lazy { RestFeedback(this) }
    internal val restDelivery by lazy { RestDelivery(this, { dependencies.await().timer }, restFeedback::play) }
    internal val dependencies = CoroutineScope(SupervisorJob() + Dispatchers.IO).async(start = CoroutineStart.LAZY) {
        openGym(this@GymApplication)
    }
}
