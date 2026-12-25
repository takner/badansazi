package tech.levian.body.data

import android.content.Context
import android.database.sqlite.SQLiteException
import kotlinx.coroutines.flow.*
import java.time.Instant
import tech.levian.body.model.BodyArea

internal object R { object array { const val equipment_names = 1; const val machine_names = 2 } }
internal object Charsets { const val UTF_8 = "UTF-8" }
internal fun Map<Int,String>.toSortedMap() = entries.sortedBy { it.key }.associate { it.toPair() }
internal data class Table(val name: String, val ddl: String, val keys: List<String>, val auto: Boolean)

internal class Cursor(private val rows: dynamic, val columnNames: Array<String>) : AutoCloseable {
    private var index = -1
    fun moveToNext() = ++index < rows.length as Int
    fun moveToFirst(): Boolean { index = -1; return moveToNext() }
    fun isNull(i: Int) = rows[index][i] == null
    fun getLong(i: Int) = (rows[index][i] as Double).toLong()
    fun getString(i: Int): String = if (isNull(i)) js("null") else rows[index][i].toString()
    fun getInt(i: Int): Int = rows[index][i]
    fun getBlob(i: Int): ByteArray {
        val bytes = rows[index][i]
        return js("new Int8Array(bytes)")
    }
    override fun close() {}
}

internal fun sqlValue(value: Any?): dynamic = when (value) {
    is Long -> value.toDouble()
    is Enum<*> -> value.name
    is Boolean -> if (value) 1 else 0
    is ByteArray -> js("new Uint8Array(value)")
    else -> value
}

internal fun newDatabase(): dynamic {
    val sql = sqlModule
    return js("new sql.Database()")
}

internal var sqlModule: dynamic = null

/** Synchronous SQLite in memory. The outer browser transaction spans all repository savepoints. */
internal class GymDatabase(val raw: dynamic = newDatabase(), private val retained: Boolean = false) {
    init {
        raw.run("PRAGMA foreign_keys=ON")
        schema.forEach { raw.exec(it.ddl) }
    }
    var legacyImages = false
    val images = mutableMapOf<Long,ByteArray>()
    // Stops are a read-only projection. Only confirmed rows belong in SQLite,
    // exports and the sync log. OTHER permits no area-specific exceptions.
    val confirmed = MemoryGymDao(this)
    var pendingPain = emptyList<PainRow>()
        private set
    fun setStops(stops: Map<String, String>) {
        pendingPain = stops.mapNotNull { (id, exercise) ->
            val set = confirmed.record(id.toLong())?.takeIf { it.exerciseId == exercise } ?: return@mapNotNull null
            PainRow(-set.id, set.sessionId, set.token, exercise, BodyArea.OTHER, null, set.loggedAt)
        }
    }
    private val gym = object : GymDao by confirmed {
        override fun pain(id: Long) = confirmed.pain(id) + pendingPain.filter { it.sessionId == id }
        override fun exercisePain(exercise: String) =
            confirmed.exercisePain(exercise) + pendingPain.filter { it.exerciseId == exercise }
    }
    private val day = MemoryDayDao(this)
    private val progress = MemoryProgressDao(this)
    fun gym(): GymDao = gym
    fun days(): DayDao = day
    fun progress(): ProgressDao = progress
    val openHelper get() = this
    val writableDatabase get() = this
    val readableDatabase get() = this
    val invalidationTracker get() = this
    private val version = MutableStateFlow(0)
    fun createFlow(vararg tables: String) = version.asStateFlow()
    fun <T> observe(read: () -> T) = version.map { read() }
    var lastId = 0L
    var deviceNumber = 0
    var millis = { Instant.now().toEpochMilli() }
    var failed = false
    private var depth = 0

    suspend fun <T> transaction(block: suspend () -> T): T {
        val mark = "action${depth++}"
        val previous = lastId
        val count = changes
        raw.run("SAVEPOINT $mark")
        try {
            val result = block()
            raw.run("RELEASE $mark")
            if (depth == 1 && count != changes) version.value++
            return result
        } catch (failure: Throwable) {
            failed = true
            lastId = previous
            raw.run("ROLLBACK TO $mark")
            raw.run("RELEASE $mark")
            throw failure
        } finally { depth-- }
    }

    private var changes = 0
    fun change(sql: String, args: Array<out Any?>): Int {
        try {
            raw.run(sql, args.map(::sqlValue).toTypedArray())
            changes++
            return raw.getRowsModified()
        } catch (_: Throwable) { throw SQLiteException() }
    }
    fun execSQL(sql: String, args: Array<out Any?> = emptyArray()) { change(sql,args) }
    fun query(sql: String, args: Array<out Any?> = emptyArray()): Cursor {
        val result = raw.exec(sql, args.map(::sqlValue).toTypedArray())
        return Cursor(if (result.length == 0) emptyArray<Any>() else result[0].values, if (result.length == 0) emptyArray() else result[0].columns)
    }
    fun <T> read(sql: String, args: Array<out Any?>, row: (Cursor) -> T) =
        query(sql, args).use { cursor -> buildList { while (cursor.moveToNext()) add(row(cursor)) } }

    fun write(kind: String, name: String, args: Array<Any?>): Long {
        val table = schema.single { it.name == name }
        val fields = columns(name)
        if (table.auto && args[0] == 0L) {
            val id = maxOf(lastId + 1, millis() * 1000 + deviceNumber)
            require(id in 1..9007199254740991L && deviceNumber in 0..999)
            args[0] = id
            lastId = id
        }
        val insert = "INSERT INTO $name VALUES (" + fields.joinToString { "?" } + ")"
        val keys = table.keys
        when (kind) {
            "Update" -> change("UPDATE $name SET " + fields.joinToString { "$it=?" } +
                " WHERE " + keys.joinToString(" AND ") { "$it=?" }, args + keys.map { args[fields.indexOf(it)] })
            "Upsert" -> change("$insert ON CONFLICT DO UPDATE SET " +
                fields.joinToString { "$it=excluded.$it" }, args)
            else -> change(insert, args)
        }
        return (args[0] as? Long) ?: 0L
    }
    private val columnCache = mutableMapOf<String,List<String>>()
    fun columns(table: String) = columnCache.getOrPut(table) {
        read("PRAGMA table_info($table)", emptyArray()) { it.getString(1) }
    }
    fun close() { if (!retained) raw.close() }
    companion object {
        fun open(context: Context, name: String) =
            GymDatabase(context.databases.getOrPut(name) { newDatabase() }, true)
    }
}
internal annotation class Volatile
