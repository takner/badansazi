package tech.levian.body.data

import java.time.LocalDate
import tech.levian.body.contract.FoodRepository
import tech.levian.body.engine.*
import tech.levian.body.model.*

internal class RoomFood(private val store: GymStore) : FoodRepository {
    private val dao = store.db.days()
    private fun saved() = dao.food()?.profile?.unpack<FoodProfile>()
    override val profile = store.observe("FoodSettings", read = ::saved)
    private fun date() = LocalDate.now(store.clock)
    private fun edit(date: LocalDate): FoodEdit? = dao.edit(date.toString()) ?: dao.food()?.let {
        FoodEdit(date.toString(), it.profile, false, emptyMap<Int, String>().pack())
    }
    private fun plan(edit: FoodEdit) = foodDay(LocalDate.parse(edit.date), edit.profile.unpack(), store.data.dishes,
        foodReferral(store.screening().answers.conditions),
        store.onboarding().profile?.durationMinutes ?: EngineConfig.fullMinutes.first, edit.dishes.unpack(), edit.chosen)
    override val today = store.observe("FoodEdit", "FoodSettings", "AnswerRow", "ProfileRow", daily = true) {
        edit(date())?.let(::plan)
    }
    override val catalog = store.observe("AnswerRow") {
        if (foodReferral(store.screening().answers.conditions)) store.data.foods.map { it.copy(proteinPer100g = null) }
        else store.data.foods
    }
    override suspend fun save(profile: FoodProfile) = store.saveProgress {
        if (!profile.isValid()) return@saveProgress SaveResult.INVALID_INPUT
        dao.put(FoodSettings(profile = profile.pack()))
        dao.clearEdits()
        SaveResult.SAVED
    }
    override suspend fun setDayTimes(date: LocalDate, meals: List<java.time.LocalTime>, trainingTime: java.time.LocalTime?) =
        store.saveProgress {
            val current = edit(date)?.takeIf { date == date() } ?: return@saveProgress SaveResult.NOT_FOUND
            val profile = current.profile.unpack<FoodProfile>().copy(meals = meals, trainingTime = trainingTime)
            if (!profile.isValid()) return@saveProgress SaveResult.INVALID_INPUT
            val selected = current.dishes.unpack<Map<Int,String>>().filterKeys { it in meals.indices }
            dao.put(current.copy(profile = profile.pack(), chosen = false, dishes = selected.pack()))
            SaveResult.SAVED
        }
    override suspend fun choose(choice: DayChoice, date: LocalDate) = store.saveProgress {
        val current = edit(date)?.takeIf { date == date() } ?: return@saveProgress SaveResult.NOT_FOUND
        if (choice !in plan(current).choices) return@saveProgress SaveResult.INVALID_INPUT
        dao.put(current.copy(chosen = true, profile = current.profile.unpack<FoodProfile>().withChoice(choice).pack()))
        SaveResult.SAVED
    }
    override suspend fun replace(meal: Int, dishId: String, date: LocalDate) = store.saveProgress {
        val current = edit(date)?.takeIf { date == date() } ?: return@saveProgress SaveResult.NOT_FOUND
        if (plan(current).meals.getOrNull(meal)?.alternatives.orEmpty().none { it.id == dishId })
            return@saveProgress SaveResult.INVALID_INPUT
        dao.put(current.copy(dishes = (current.dishes.unpack<Map<Int,String>>() + (meal to dishId)).pack()))
        SaveResult.SAVED
    }
    override fun log(from: LocalDate) = store.observe("MealEntry") { dao.meals(from.toString()).map(MealEntry::model) }
    override suspend fun addLog(date: LocalDate, meal: Int, dishId: String?, noteFa: String?) = store.saveProgress {
        val dish = store.data.dishes.find { it.dish.id == dishId }?.dish
        if (meal !in 0..2 || (dishId == null && noteFa.isNullOrBlank()) || (dishId != null && dish == null))
            return@saveProgress SaveResult.INVALID_INPUT
        dao.insert(MealEntry(date = date.toString(), meal = meal, dishId = dishId, dishName = dish?.nameFa, note = noteFa))
        SaveResult.SAVED
    }
    override suspend fun deleteLog(id: Long) = store.saveProgress {
        if (dao.deleteMeal(id) > 0) SaveResult.SAVED else SaveResult.NOT_FOUND
    }
}
