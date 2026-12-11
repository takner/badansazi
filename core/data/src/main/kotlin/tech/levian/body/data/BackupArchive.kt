package tech.levian.body.data

import androidx.sqlite.db.SupportSQLiteDatabase
import java.io.*
import java.security.DigestInputStream
import java.security.DigestOutputStream
import java.time.Instant
import java.util.zip.*
import kotlinx.serialization.json.*
import tech.levian.body.model.*

internal class BackupArchive(private val db: SupportSQLiteDatabase) {
    // DONE working sets have a rating. Warm-ups and skipped sets do not.
    private fun doneWorkSets() = db.query("SELECT COUNT(*) FROM SetLog WHERE status='DONE' AND rating IS NOT NULL").use {
        it.moveToFirst()
        it.getInt(0)
    }

    private fun photoIds() = db.query("SELECT id FROM Photo ORDER BY id").use { c ->
        buildList { while (c.moveToNext()) add(c.getLong(0)) }
    }

    fun write(file: File, created: Instant, versionCode: Int, photos: Boolean, closedCount: Int): BackupInfo {
        val log = BackupLog(createdAt = created.toString(), includedPhotos = photos, sessionCountAtBackup = closedCount)
        val counts = mutableMapOf<String, Int>()
        val hashes = mutableMapOf<String, String>()
        ZipOutputStream(file.outputStream().buffered()).use { zip ->
            fun entry(name: String, write: (OutputStream) -> Unit) {
                zip.putNextEntry(ZipEntry(name))
                val digest = sha256()
                write(DigestOutputStream(zip, digest))
                zip.closeEntry()
                hashes[name] = digest.digest().hex()
            }
            for (table in backupTables - "PhotoPart") entry("data/$table.json") {
                counts[table] = writeTable(db, table, it, !photos && table in setOf("Photo", "PhotoThumb"), log)
            }
            var parts = 0
            if (photos) for (id in photoIds()) entry("photos/$id") { out ->
                db.query("SELECT part, bytes FROM PhotoPart WHERE photoId=? ORDER BY part", arrayOf(id)).use { c ->
                    var index = 0
                    while (c.moveToNext()) {
                        val bytes = c.getBlob(1)
                        checkBackup(c.getInt(0) == index++ && bytes.isNotEmpty() && bytes.size <= photoPartSize &&
                            (c.isLast || bytes.size == photoPartSize))
                        out.write(bytes)
                        parts++
                    }
                    checkBackup(index > 0)
                }
            }
            counts["PhotoPart"] = parts
            val manifest = buildJsonObject {
                put("schemaVersion", GYM_VERSION)
                put("appVersionCode", versionCode)
                put("createdAt", created.toString())
                put("recordCounts", storage.encodeToJsonElement(counts.toMap()))
                put("sha256", storage.encodeToJsonElement(hashes.toMap()))
            }
            zip.putNextEntry(ZipEntry("manifest.json"))
            zip.write(manifest.toString().toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        return BackupInfo(created, counts.getValue("Workout"), doneWorkSets(),
            counts.getValue("Photo"), GYM_VERSION, versionCode, photos)
    }

    /** Populate an empty, disposable database. No write here can reach the owner's database. */
    fun read(file: File): BackupInfo = ZipFile(file).use { zip ->
        val entries = zip.entries().asSequence().toList()
        val names = entries.map { it.name }.toSet()
        checkBackup(entries.size == names.size && entries.none { it.isDirectory })
        val manifestEntry = zip.getEntry("manifest.json") ?: throw InvalidBackup()
        checkBackup(manifestEntry.size in 1..4_194_304)
        val manifest = zip.getInputStream(manifestEntry).bufferedReader(Charsets.UTF_8).use {
            storage.parseToJsonElement(it.readText()).jsonObject
        }
        val version = manifest.getValue("schemaVersion").jsonPrimitive.int
        if (version > GYM_VERSION) throw InvalidBackup(BackupFailure.NEWER_SCHEMA)
        checkBackup(version >= 1)
        val tables = when (version) {
            1 -> versionOneTables
            2, 3 -> versionTwoTables
            4 -> versionFourTables
            5 -> versionFiveTables
            else -> backupTables
        }
        val counts = storage.decodeFromJsonElement<Map<String, Int>>(manifest.getValue("recordCounts"))
        val hashes = storage.decodeFromJsonElement<Map<String, String>>(manifest.getValue("sha256"))
        checkBackup(names == hashes.keys + "manifest.json" && counts.keys == tables.toSet() && counts.values.all { it >= 0 })
        val consumed = mutableSetOf<String>()
        fun entry(name: String, read: (InputStream) -> Unit) {
            val item = zip.getEntry(name) ?: throw InvalidBackup()
            val digest = sha256()
            DigestInputStream(zip.getInputStream(item), digest).use { stream ->
                read(stream)
                checkBackup(stream.read() == -1)
            }
            checkBackup(digest.digest().hex() == hashes[name])
            consumed += name
        }
        for (table in tables - "PhotoPart") entry("data/$table.json") {
            checkBackup(readTable(db, table, it, version) == counts[table])
        }
        if (version < 3) migrateRestInterval(db)
        var parts = 0
        for (id in photoIds()) entry("photos/$id") { input ->
            val buffer = ByteArray(photoPartSize)
            val stream = java.io.BufferedInputStream(input)
            var index = 0
            while (true) {
                var length = 0
                while (length < buffer.size) {
                    val n = stream.read(buffer, length, buffer.size - length)
                    if (n < 0) break
                    length += n
                }
                if (length == 0) break
                checkBackup(index.toLong() * photoPartSize + length <= PhotoCodec.maxInputBytes)
                db.execSQL("INSERT INTO PhotoPart VALUES(?,?,?)", arrayOf(id, index++, buffer.copyOf(length)))
                parts++
            }
            checkBackup(index > 0)
        }
        checkBackup(consumed == hashes.keys && parts == (counts["PhotoPart"] ?: 0))
        if (version < 5) upgradePhotoImages(db)
        val app = manifest.getValue("appVersionCode").jsonPrimitive.int
        checkBackup(app > 0)
        BackupInfo(Instant.parse(manifest.getValue("createdAt").jsonPrimitive.content), counts.getValue("Workout"),
            doneWorkSets(), counts["Photo"] ?: 0, version, app, db.query("SELECT includedPhotos FROM BackupLog WHERE id=1").use {
                it.moveToFirst() && it.getInt(0) == 1
            })
    }
}
