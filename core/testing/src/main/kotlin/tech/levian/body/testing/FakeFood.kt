package tech.levian.body.testing

import java.time.LocalDate
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import tech.levian.body.contract.FoodRepository
import tech.levian.body.model.*
import tech.levian.body.engine.isValid

internal class FakeFood(private val store: FakeStore, scenario: FakeScenario) : FoodRepository {
    private val writes = Mutex()
    private val date get() = LocalDate.now(store.clock)
    private data class DayEdits(val date: LocalDate, val profile: FoodProfile, val choiceMade: Boolean,
        val dishes: Map<Int, String>)
    override val profile = MutableStateFlow(sampleProfile(scenario))
    private val edits = MutableStateFlow<DayEdits?>(null)
    private val referralTags = setOf(HealthTag.KIDNEY, HealthTag.DIABETES, HealthTag.GLUCOSE_LOWERING_MED,
        HealthTag.PREGNANCY, HealthTag.EATING_DISORDER)
    override val today = combine(profile, edits, store.state) { saved, changes, snapshot ->
        val day = date
        val current = changes?.takeIf { it.date == day }
        val referral = referralTags.any { snapshot.screening.answers.conditions[it] != HealthAnswer.NO }
        saved?.let { sampleDay(day, current?.profile ?: it, referral, current?.dishes.orEmpty(), current?.choiceMade == true) }
    }
    override val catalog = flowOf(sampleDishes.flatMap { it.portions }.map { it.food }.distinctBy { it.id })
    private val logs = MutableStateFlow(emptyList<MealLog>())
    private var nextId = 1L

    override suspend fun save(profile: FoodProfile): SaveResult = writes.withLock {
        val window = minutesBetween(profile.windowStart, profile.windowEnd)
        val offsets = profile.meals.map { minutesBetween(profile.windowStart, it) }
        if (window == 0 || offsets.size !in 2..3 || offsets.any { it > window } ||
            offsets.zipWithNext().any { (a, b) -> a >= b } ||
            (profile.dailyProteinTargetGrams ?: 1) <= 0 || (profile.shakeProteinGrams ?: 1) <= 0 ||
            (profile.shakeMeal != null && profile.shakeMeal !in profile.meals.indices) ||
            (!profile.hasShake && (profile.shakeMeal != null || profile.shakeProteinGrams != null))) return@withLock SaveResult.INVALID_INPUT
        edits.value = null
        this.profile.value = profile
        SaveResult.SAVED
    }

    private fun dayEdits(day: LocalDate) = if (day != date) null else edits.value?.takeIf { it.date == day }
        ?: profile.value?.let { DayEdits(day, it, false, emptyMap()) }

    override suspend fun setDayTimes(date: LocalDate, meals: List<java.time.LocalTime>, trainingTime: java.time.LocalTime?) =
        writes.withLock {
            val current = dayEdits(date) ?: return@withLock SaveResult.NOT_FOUND
            val profile = current.profile.copy(meals = meals, trainingTime = trainingTime)
            if (!profile.isValid()) return@withLock SaveResult.INVALID_INPUT
            edits.value = current.copy(profile = profile, choiceMade = false, dishes = current.dishes.filterKeys { it in meals.indices })
            SaveResult.SAVED
        }

    override suspend fun choose(choice: DayChoice, date: LocalDate): SaveResult = writes.withLock {
        val current = dayEdits(date) ?: return@withLock SaveResult.NOT_FOUND
        if (choice !in today.first()?.choices.orEmpty()) return@withLock SaveResult.INVALID_INPUT
        val p = current.profile
        val updated = when (choice) {
            is DayChoice.MoveWindow -> p.copy(windowStart = choice.start, windowEnd = choice.end,
                meals = p.meals.map { choice.start.plusMinutes(minutesBetween(p.windowStart, it).toLong()) })
            is DayChoice.MoveMeal -> p.copy(meals = p.meals.mapIndexed { i, at -> if (i == choice.meal) choice.to else at })
            is DayChoice.MoveTraining -> p.copy(trainingTime = choice.to)
            DayChoice.KeepPlan -> p
        }
        edits.value = current.copy(profile = updated, choiceMade = true)
        SaveResult.SAVED
    }

    override suspend fun replace(meal: Int, dishId: String, date: LocalDate): SaveResult = writes.withLock {
        val current = dayEdits(date) ?: return@withLock SaveResult.NOT_FOUND
        val plan = today.first()?.meals?.getOrNull(meal) ?: return@withLock SaveResult.NOT_FOUND
        if (plan.alternatives.none { it.id == dishId }) return@withLock SaveResult.INVALID_INPUT
        edits.value = current.copy(dishes = current.dishes + (meal to dishId))
        SaveResult.SAVED
    }

    override fun log(from: LocalDate) = logs.map { rows -> rows.filter { it.date >= from } }
    override suspend fun addLog(date: LocalDate, meal: Int, dishId: String?, noteFa: String?): SaveResult = writes.withLock {
        val dish = sampleDishes.find { it.id == dishId }
        if (meal !in 0..2 || (dishId == null && noteFa.isNullOrBlank()) ||
            (dishId != null && dish == null)) return@withLock SaveResult.INVALID_INPUT
        logs.value = listOf(MealLog(nextId++, date, meal, dishId, dish?.nameFa, noteFa)) + logs.value
        SaveResult.SAVED
    }

    override suspend fun deleteLog(id: Long): SaveResult = writes.withLock {
        if (logs.value.none { it.id == id }) return@withLock SaveResult.NOT_FOUND
        logs.value = logs.value.filterNot { it.id == id }
        SaveResult.SAVED
    }
}
