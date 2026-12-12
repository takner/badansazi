package tech.levian.body.di

import android.app.Application
import kotlinx.coroutines.*
import tech.levian.body.data.openGym
import tech.levian.body.platform.RestDelivery
import tech.levian.body.platform.RestFeedback
import tech.levian.body.platform.update.AndroidUpdates

open class GymApplication : Application() {
    internal val trainingReminders by lazy { tech.levian.body.platform.TrainingReminders(this) }
    internal val restFeedback by lazy { RestFeedback(this) }
    internal val restDelivery by lazy { RestDelivery(this, { dependencies.await().timer }, restFeedback::play) }
    internal val updates by lazy { AndroidUpdates(this) }
    internal open suspend fun openContainer() = openGym(this)
    internal val dependencies = CoroutineScope(SupervisorJob() + Dispatchers.IO).async(start = CoroutineStart.LAZY) {
        openContainer().copy(updates = updates)
    }
}
