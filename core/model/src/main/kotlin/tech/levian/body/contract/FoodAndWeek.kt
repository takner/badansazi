package tech.levian.body.contract

import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import tech.levian.body.model.*

interface FoodRepository {
    val profile: Flow<FoodProfile?>
    val today: Flow<FoodDay?>
    val catalog: Flow<List<FoodItem>>
    suspend fun save(profile: FoodProfile): SaveResult
    suspend fun choose(choice: DayChoice, date: LocalDate): SaveResult
    suspend fun replace(meal: Int, dishId: String, date: LocalDate): SaveResult
    fun log(from: LocalDate): Flow<List<MealLog>>
    suspend fun addLog(date: LocalDate, meal: Int, dishId: String?, noteFa: String?): SaveResult
    suspend fun deleteLog(id: Long): SaveResult
}

interface StreakRepository {
    val week: Flow<WeekStatus?>
    val pauses: Flow<List<Pause>>
    suspend fun addPause(pause: PauseDraft): SaveResult
    suspend fun endPause(id: Long, lastDay: LocalDate): SaveResult
}

interface ReminderRepository {
    val settings: Flow<ReminderSettings>
    /** Null until the platform permission has been read. False means permission was checked. */
    val permission: Flow<Boolean?>
    suspend fun save(settings: ReminderSettings): SaveResult
    suspend fun moveSession(to: LocalDate): SaveResult
}
