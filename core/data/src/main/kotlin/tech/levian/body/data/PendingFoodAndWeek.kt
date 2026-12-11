package tech.levian.body.data

import java.time.LocalDate
import kotlinx.coroutines.flow.flowOf
import tech.levian.body.contract.*
import tech.levian.body.model.*

/** Schema 5 has no food, streak or reminder records. F2 replaces these adapters. */
internal object PendingFood : FoodRepository {
    override val profile = flowOf<FoodProfile?>(null)
    override val today = flowOf<FoodDay?>(null)
    override val catalog = flowOf(emptyList<FoodItem>())
    override fun log(from: LocalDate) = flowOf(emptyList<MealLog>())
    override suspend fun save(profile: FoodProfile) = SaveResult.UNAVAILABLE
    override suspend fun choose(choice: DayChoice, date: LocalDate) = SaveResult.UNAVAILABLE
    override suspend fun replace(meal: Int, dishId: String, date: LocalDate) = SaveResult.UNAVAILABLE
    override suspend fun addLog(date: LocalDate, meal: Int, dishId: String?, noteFa: String?) = SaveResult.UNAVAILABLE
    override suspend fun deleteLog(id: Long) = SaveResult.UNAVAILABLE
}

internal object PendingStreak : StreakRepository {
    override val week = flowOf<WeekStatus?>(null)
    override val pauses = flowOf(emptyList<Pause>())
    override suspend fun addPause(pause: PauseDraft) = SaveResult.UNAVAILABLE
    override suspend fun endPause(id: Long, lastDay: LocalDate) = SaveResult.UNAVAILABLE
}

internal object PendingReminders : ReminderRepository {
    override val settings = flowOf(ReminderSettings())
    override val permission = flowOf<Boolean?>(null)
    override suspend fun save(settings: ReminderSettings) = SaveResult.UNAVAILABLE
    override suspend fun moveSession(to: LocalDate) = SaveResult.UNAVAILABLE
}
