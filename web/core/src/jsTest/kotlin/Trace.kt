@file:OptIn(ExperimentalJsExport::class)

import tech.levian.body.data.*
import android.content.Context
import kotlinx.coroutines.*

@JsExport
fun trace(sql: dynamic): dynamic = CoroutineScope(Dispatchers.Default).promise {
    sqlModule = sql
    val db = GymDatabase()
    try { parityTrace(db, TrainingData.load(Context().assets)) {}.toTypedArray() } finally { db.close() }
}
