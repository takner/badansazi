package tech.levian.body.contract

import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import tech.levian.body.model.*

interface FoodRepository {
    val profile: Flow<FoodProfile?>
    val today: Flow<FoodDay?>
    val catalog: Flow<List<FoodItem>>
    suspend fun save(profile: FoodProfile): SaveResult
    /** Explicit times for this date only. Null training is a rest day. A third meal requires a third time. */
    suspend fun setDayTimes(date: LocalDate, meals: List<java.time.LocalTime>, trainingTime: java.time.LocalTime?): SaveResult =
        SaveResult.UNAVAILABLE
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
    val examples: Flow<Map<ReminderKind, ReminderMessage>>
    val settings: Flow<ReminderSettings>
    /** Null until the platform permission has been read. False means permission was checked. */
    val permission: Flow<Boolean?>
    suspend fun save(settings: ReminderSettings): SaveResult
    suspend fun moveSession(to: LocalDate): SaveResult
}
