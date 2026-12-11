package tech.levian.body.testing

import java.time.Duration
import java.time.Instant
import tech.levian.body.model.*

private data class ExampleLift(val id: String, val type: SessionType, val span: Span, val current: Int)
private val exampleLifts = listOf(
    ExampleLift("barbell_bench_press", SessionType.UPPER_A, Span(70_000, 85_000), 75_000),
    ExampleLift("barbell_back_squat", SessionType.LOWER_A, Span(90_000, 110_000), 100_000),
    ExampleLift("pull_up", SessionType.UPPER_B, Span(0, 10_000), 4_000),
    ExampleLift("barbell_deadlift", SessionType.LOWER_B, Span(110_000, 130_000), 115_000),
)

internal fun exampleLiftSessions(now: Instant) = exampleLifts.mapIndexed { index, lift ->
    val id = index + 1L
    val start = now.minus(Duration.ofDays(5L - index))
    val exercise = requireNotNull(UpperA.exercise(lift.id))
    val slot = UpperA.slot(0, exercise, exercise.equipmentType, SessionVariant.FULL, true)
        .copy(reason = Reason(ReasonCode.PLANNED))
    val records = List(slot.plannedSets) { set ->
        SetRecord(100L * id + set, SetPosition(id, 0, false, set, UpperA.pattern.lastIndex),
            lift.id, slot.equipmentId, exercise.loadType, lift.current, UpperA.pattern, SetRating.OK, 2,
            SetStatus.DONE, start.plusSeconds((set + 1) * 150L))
    }
    SessionSummary(id, lift.type, SessionVariant.FULL, SessionStatus.COMPLETED, start, records.last().loggedAt,
        slot.plannedSets, records, emptyList(), plannedSlots = listOf(slot))
}.reversed()

internal data class GoalData(val goal: Goal?, val records: List<Measurement>, val visible: Boolean? = null)

internal fun exampleGoal(now: Instant, scenario: FakeScenario): GoalData {
    val maintain = scenario in setOf(FakeScenario.GOAL_L_IN_RANGE, FakeScenario.GOAL_L_OUT_OF_RANGE)
    val complete = scenario in setOf(FakeScenario.GOAL_K, FakeScenario.NUMBERS_HIDDEN,
        FakeScenario.NO_PHOTOS, FakeScenario.FIRST_PHOTO, FakeScenario.DUE_COMPARISON)
    val current = when (scenario) {
        FakeScenario.GOAL_L_IN_RANGE -> 80_600
        FakeScenario.GOAL_L_OUT_OF_RANGE -> 82_000
        FakeScenario.OPPOSITE_DIRECTION -> 85_200
        FakeScenario.PASSED_TARGET -> 78_500
        FakeScenario.GOAL_K, FakeScenario.NUMBERS_HIDDEN, FakeScenario.NO_PHOTOS, FakeScenario.FIRST_PHOTO,
        FakeScenario.DUE_COMPARISON, FakeScenario.TOO_LITTLE_DATA,
        FakeScenario.STALE, FakeScenario.PROGRESS_SAVE_FAILURE -> 82_400
        else -> return GoalData(null, emptyList())
    }
    val created = now.minus(Duration.ofDays(42))
    val start = if (maintain) 80_000 else 84_000
    val goal = Goal(if (maintain) GoalDirection.MAINTAIN else GoalDirection.CUT, Span(start, 80_000),
        1000, Span(920, 860).takeIf { complete }, Span(320, 340).takeIf { scenario == FakeScenario.DUE_COMPARISON },
        if (complete) exampleLifts.associate { it.id to it.span } else emptyMap(), created)
    val records = buildList {
        add(Measurement(1, MeasureKind.WEIGHT, start, created))
        val age = if (scenario == FakeScenario.STALE) 12L else 0L
        val values = if (scenario == FakeScenario.TOO_LITTLE_DATA) listOf(current) else listOf(current - 200, current, current + 200)
        values.forEachIndexed { index, grams ->
            add(Measurement(2L + index, MeasureKind.WEIGHT, grams, now.minus(Duration.ofDays(age + index))))
        }
        if (complete) add(Measurement(5, MeasureKind.WAIST, 890, now.minus(Duration.ofDays(2))))
        if (goal.arm != null) add(Measurement(6, MeasureKind.ARM, 330, now.minus(Duration.ofDays(2))))
    }
    return GoalData(goal, records)
}
