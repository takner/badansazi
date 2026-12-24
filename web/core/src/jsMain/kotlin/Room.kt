package androidx.room

import kotlin.reflect.KClass
import tech.levian.body.data.GymDatabase

annotation class Dao
annotation class Entity(val primaryKeys: Array<String> = [], val indices: Array<Index> = [], val foreignKeys: Array<ForeignKey> = [])
annotation class PrimaryKey(val autoGenerate: Boolean = false)
annotation class Index(vararg val columns: String, val unique: Boolean = false)
annotation class ForeignKey(val entity: KClass<*>, val parentColumns: Array<String>, val childColumns: Array<String>, val onDelete: Int) {
    companion object { const val CASCADE = 5 }
}
annotation class Query(val sql: String)
annotation class Insert
annotation class Update
annotation class Upsert

internal suspend fun <T> GymDatabase.withTransaction(block: suspend () -> T): T = transaction(block)
