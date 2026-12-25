@file:OptIn(ExperimentalJsExport::class)
package tech.levian.body.data

import java.time.*
import kotlinx.serialization.json.*
import kotlin.io.encoding.Base64
import tech.levian.body.model.BackupFailure

/** Only authenticated entries with verified manifest hashes reach this disposable database. */
@JsExport
fun stage(raw: dynamic, manifest: String, entries: dynamic): dynamic {
    val db = GymDatabase(raw)
    val fields = storage.parseToJsonElement(manifest).jsonObject
    val version = fields.getValue("schemaVersion").jsonPrimitive.int
    if (version > GYM_VERSION) return json("error" to BackupFailure.NEWER_SCHEMA.name)
    checkBackup(version >= 1)
    val tables = tablesFor(version)
    val counts = storage.decodeFromJsonElement<Map<String,Int>>(fields.getValue("recordCounts"))
    checkBackup(counts.keys == tables.toSet() && counts.values.all { it >= 0 })
    val photoIds = mutableMapOf<Long,Long>()
    val consumed = mutableSetOf<String>()
    for (name in tables - "PhotoPart") {
        val path = "data/$name.json"
        val rows = storage.parseToJsonElement(entries[path] as String).jsonArray
        consumed += path
        val columns = db.read("PRAGMA table_info($name)", emptyArray()) {
            Triple(it.getString(1), it.getString(2), it.getInt(3) == 0)
        }.filterNot { name == "ActiveCursor" && version < 3 && it.first in setOf("timerStartedAt", "previousTimerStartedAt") }
        checkBackup(rows.size == counts.getValue(name) + 1 &&
            rows.first().jsonArray.map { it.jsonPrimitive.content } == columns.map { it.first })
        val sql = "INSERT INTO $name (" + columns.joinToString { it.first } + ") VALUES (" + columns.joinToString { "?" } + ")"
        for (index in 1 until rows.size) {
            val items = rows[index].jsonArray
            checkBackup(items.size == columns.size)
            val values = columns.mapIndexed { i, (column, type, nullable) ->
                val item = items[i].jsonPrimitive
                when {
                    item is JsonNull -> { checkBackup(nullable); null }
                    type == "TEXT" && item.isString -> item.content
                    type == "BLOB" && item.isString && name == "PhotoThumb" -> {
                        checkBackup(item.content.length <= photoPartSize * 2)
                        Base64.decode(item.content)
                    }
                    type == "INTEGER" && !item.isString -> {
                        val value = item.long
                        when {
                            name == "Photo" && column == "id" -> {
                                checkBackup(value > 0 && value !in photoIds)
                                (photoIds.size + 1L).also { photoIds[value] = it }
                            }
                            name == "PhotoThumb" && column == "photoId" -> photoIds.getValue(value)
                            else -> value.also { checkBackup(it in -9007199254740991L..9007199254740991L) }
                        }
                    }
                    else -> throw InvalidBackup()
                }
            }
            db.execSQL(sql, values.toTypedArray())
        }
    }
    if (version < 3) migrateRestInterval(db)
    var parts = 0
    for ((original, id) in photoIds) {
        val path = "photos/$original"
        val bytes = entries[path]
        val image: ByteArray = js("new Int8Array(bytes.buffer, bytes.byteOffset, bytes.byteLength)")
        checkBackup(image.size in 1..StoredJpeg.maxInputBytes)
        db.images[id] = image
        parts += (image.size + photoPartSize - 1) / photoPartSize
        consumed += path
    }
    checkBackup(consumed == fields.getValue("sha256").jsonObject.keys && parts == (counts["PhotoPart"] ?: 0))
    db.legacyImages = version < 5
    GymStore(db, training, Clock.system(ZoneOffset.UTC)).validateBackup(allowUnratedWork = true)
    val app = fields.getValue("appVersionCode").jsonPrimitive.int
    checkBackup(app > 0)
    val created = Instant.parse(fields.getValue("createdAt").jsonPrimitive.content)
    val sets = db.read("SELECT COUNT(*) FROM SetLog WHERE status='DONE' AND rating IS NOT NULL", emptyArray()) { it.getInt(0) }.single()
    return json("createdAt" to created.toString(), "sessionCount" to counts.getValue("Workout"),
        "setCount" to sets, "photoCount" to photoIds.size, "schemaVersion" to version, "appVersionCode" to app,
        "photosIncluded" to (db.gym().backupLog()?.includedPhotos == true))
}
