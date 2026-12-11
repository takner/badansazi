package tech.levian.body.testing

import java.time.Instant
import kotlinx.coroutines.flow.*
import tech.levian.body.contract.GoalRepository
import tech.levian.body.model.*

internal class FakeGoals(private val store: FakeStore, scenario: FakeScenario) : GoalRepository {
    private val writes = FixtureWrites(scenario)
    private val data = MutableStateFlow(exampleGoal(store.clock.instant(), scenario))
    private var nextId = (data.value.records.maxOfOrNull { it.id } ?: 0) + 1
    override val goal = data.map { it.goal }.distinctUntilChanged()
    private fun visible(state: GoalData, screening: HealthScreening) = state.visible ?:
        (screening.answers.conditions[HealthTag.EATING_DISORDER] == HealthAnswer.NO)
    override val numbersVisible = combine(data, store.state) { state, gym -> visible(state, gym.screening) }.distinctUntilChanged()
    override val availableKeyLifts = store.state.map { gym ->
        gym.history.sortedBy { it.type.ordinal }.flatMap { it.plannedSlots }.filter { it.order == 0 && it.clusterPattern != null }
            .map { LiftSeries(it.exercise.id, it.equipmentId, it.exercise.loadType) }.distinct()
    }
    override val report = combine(data, store.state, availableKeyLifts) { state, gym, series ->
        state.goal?.let { tech.levian.body.engine.goalReport(it, state.records, gym.history, series,
            store.clock.instant(), store.clock.zone, visible(state, gym.screening)) }
    }.distinctUntilChanged()

    override suspend fun save(goal: GoalDraft, resetStart: Boolean) = writes.commit {
        if (goal.maintainToleranceGrams?.let { it <= 0 } == true || goal.keyLifts.size > 4 ||
            listOfNotNull(goal.weight, goal.waist, goal.arm).any { it.start <= 0 || it.target <= 0 })
            return@commit SaveResult.INVALID_INPUT
        val previous = data.value.goal
        fun span(new: Span?, old: Span?) = if (resetStart || old == null) new else new?.copy(start = old.start)
        val updated = Goal(goal.direction, span(goal.weight, previous?.weight), goal.maintainToleranceGrams,
            span(goal.waist, previous?.waist), span(goal.arm, previous?.arm),
            goal.keyLifts.mapValues { (id, new) -> requireNotNull(span(new, previous?.keyLifts?.get(id))) },
            previous?.createdAt.takeUnless { resetStart } ?: store.clock.instant())
        data.value = data.value.copy(goal = updated)
        SaveResult.SAVED
    }
    override fun measurements(kind: MeasureKind) = data.map { state ->
        state.records.filter { it.kind == kind }.sortedByDescending { it.at }
    }.distinctUntilChanged()
    override suspend fun addMeasurement(kind: MeasureKind, value: Int, at: Instant) = writes.commit {
        if (value <= 0 || at > store.clock.instant()) return@commit SaveResult.INVALID_INPUT
        data.value = data.value.copy(records = data.value.records + Measurement(nextId++, kind, value, at))
        SaveResult.SAVED
    }
    override suspend fun deleteMeasurement(id: Long) = writes.commit {
        if (data.value.records.none { it.id == id }) return@commit SaveResult.NOT_FOUND
        data.value = data.value.copy(records = data.value.records.filterNot { it.id == id })
        SaveResult.SAVED
    }
    override suspend fun setNumbersVisible(visible: Boolean) = writes.commit {
        data.value = data.value.copy(visible = visible)
        SaveResult.SAVED
    }
}
