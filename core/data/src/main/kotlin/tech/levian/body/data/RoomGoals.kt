package tech.levian.body.data

import android.database.sqlite.SQLiteException
import java.time.Instant
import tech.levian.body.contract.*
import tech.levian.body.engine.*
import tech.levian.body.model.*

internal suspend fun GymStore.saveProgress(write: () -> SaveResult) = try {
    transaction(write)
} catch (_: SQLiteException) {
    SaveResult.UNAVAILABLE
}

internal class RoomGoals(private val store: GymStore) : GoalRepository, FocusRepository {
    private val dao = store.progress
    private fun stations(ids: Set<String>): List<LiftSeries> {
        val inputs = store.inputs()
        return store.planner.keyLifts(inputs) + store.planner.assistanceGoals(inputs, ids)
    }
    override val goal = store.observe("GoalRow") { dao.goal()?.goal?.unpack<Goal>() }
    override val availableKeyLifts = store.observe("ProfileRow", "ScreeningRow", "LimitRow", "AnswerRow", "EquipmentRow",
        "ExercisePain") { store.planner.keyLifts(store.inputs()) }
    override val numbersVisible = store.observe("ProgressSettings", "AnswerRow", read = store::showNumbers)
    override val report = store.observe("GoalRow", "ProgressSettings", "MeasureRow", "Workout", "SetLog",
        "ScreeningRow", "LimitRow", "AnswerRow", "ProfileRow", "EquipmentRow", "ExercisePain", daily = true) {
        dao.goal()?.goal?.unpack<Goal>()?.let { goal ->
            val visible = store.showNumbers()
            val series = if (visible && goal.keyLifts.isNotEmpty()) stations(goal.keyLifts.keys) else emptyList()
            goalReport(goal, if (visible) dao.measurements().map { it.measurement() } else emptyList(),
                if (series.isEmpty()) emptyList() else store.history(), series, store.clock.instant(), store.clock.zone, visible)
        }
    }
    override fun measurements(kind: MeasureKind) = store.observe("MeasureRow") {
        dao.measurements().filter { it.kind == kind }.map { it.measurement() }.sortedByDescending { it.at }
    }
    override suspend fun addMeasurement(kind: MeasureKind, value: Int, at: Instant) = store.saveProgress {
        if (value <= 0 || at > store.clock.instant()) return@saveProgress SaveResult.INVALID_INPUT
        dao.insert(MeasureRow(kind = kind, value = value, at = at.toString()))
        SaveResult.SAVED
    }
    override suspend fun deleteMeasurement(id: Long) = store.saveProgress {
        if (dao.deleteMeasurement(id) == 0) SaveResult.NOT_FOUND else SaveResult.SAVED
    }
    override suspend fun save(goal: GoalDraft, resetStart: Boolean) = store.saveProgress {
        if (!store.validGoal(goal)) return@saveProgress SaveResult.INVALID_INPUT
        val old = dao.goal()?.goal?.unpack<Goal>()?.takeUnless { resetStart }
        fun span(new: Span?, previous: Span?) = if (previous == null) new else new?.copy(start = previous.start)
        val currentStations = stations(goal.keyLifts.keys).associateBy { it.exerciseId }
        val stations = goal.keyLifts.keys.mapNotNull { id ->
            (old?.liftStations?.get(id) ?: currentStations[id])?.let { id to it }
        }.toMap()
        val updated = Goal(goal.direction, span(goal.weight, old?.weight), goal.maintainToleranceGrams,
            span(goal.waist, old?.waist), span(goal.arm, old?.arm), goal.keyLifts.mapValues { (id, value) ->
                requireNotNull(span(value, old?.keyLifts?.get(id)))
            }, old?.createdAt ?: store.clock.instant(), stations)
        dao.put(GoalRow(goal = updated.pack()))
        SaveResult.SAVED
    }
    override suspend fun setNumbersVisible(visible: Boolean) = store.saveProgress {
        dao.put(store.settings().copy(numbersVisible = visible))
        SaveResult.SAVED
    }
    override val focus = store.observe("ProgressSettings") { store.settings().muscles.unpack<Set<Muscle>>() }
    override suspend fun setFocus(muscles: Set<Muscle>) = store.saveProgress {
        if (muscles.size > EngineConfig.maxPriorityMuscles) return@saveProgress SaveResult.INVALID_INPUT
        dao.put(store.settings().copy(muscles = muscles.pack()))
        SaveResult.SAVED
    }
}

internal fun GymStore.validGoal(goal: GoalDraft) =
    (goal.maintainToleranceGrams ?: 1) > 0 &&
        listOfNotNull(goal.weight, goal.waist, goal.arm).all { it.start > 0 && it.target > 0 } &&
        goal.keyLifts.size <= splitCycle.size && goal.keyLifts.all { (id, span) ->
            data.exercises.any { lift ->
                lift.id == id && if (lift.equipmentType == ASSISTED_STATION) maxOf(span.start, span.target) <= 0
                    else planner.supportsKeyLift(lift) && (lift.loadType == LoadType.BODYWEIGHT || minOf(span.start, span.target) >= 0)
            }
        }
