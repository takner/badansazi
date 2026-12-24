@file:OptIn(ExperimentalJsExport::class)

import tech.levian.body.data.*
import kotlinx.coroutines.*

@JsExport
fun trace(sql: dynamic): dynamic = CoroutineScope(Dispatchers.Default).promise {
    sqlModule = sql
    val db = GymDatabase()
    try { parityTrace(db, training) {}.toTypedArray() } finally { db.close() }
}
