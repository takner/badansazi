package tech.levian.body.testing

import java.time.*
import kotlinx.coroutines.flow.*
import tech.levian.body.model.*

enum class FakeScenario {
    UPPER_A, FIRST_RUN, NO_HISTORY, INTERRUPTED_SESSION, MISSED_DAY, ALL_FILTERED, HEALTH_GATE_CLOSED, SAVE_FAILURE,
    NO_GOAL, GOAL_K, GOAL_L_IN_RANGE, GOAL_L_OUT_OF_RANGE, TOO_LITTLE_DATA, STALE, OPPOSITE_DIRECTION,
    PASSED_TARGET, NUMBERS_HIDDEN, NO_PHOTOS, FIRST_PHOTO, DUE_COMPARISON, PROGRESS_SAVE_FAILURE,
    NO_FOOD_PROFILE, FOOD_INSIDE_WINDOW, FOOD_FASTED, FOOD_AFTER_WINDOW,
    FOOD_REST_DAY, DAIRY_ALLERGY, FOOD_ALL_FILTERED, FOOD_REFERRAL,
    PROTEIN_TARGET_WITH_SHAKE, THIRD_MEAL, WEEK_ON_TRACK, SHIELD_USED,
    TRAVEL_PAUSE, WEEK_AT_RISK, SESSION_MOVED, REMINDERS_NO_PERMISSION,
}

internal data class UndoFrame(val session: ActiveSession, val timer: TimerState)
internal data class Snapshot(
    val onboarding: OnboardingState, val screening: HealthScreening, val equipment: List<Equipment>,
    val missedDate: LocalDate?, val history: List<SessionSummary>,
    val session: ActiveSession? = null, val timer: TimerState = TimerState.Idle,
    val logged: Set<SetPosition> = emptySet(), val undo: UndoFrame? = null,
    val failNextLog: Boolean = false,
)

/** One atomic in-memory snapshot per action, including cursor, history and timer. */
internal class FakeStore(val clock: Clock, scenario: FakeScenario) {
    val state = MutableStateFlow(seed(clock, scenario))
    private var sequence = 1000L
    fun id() = sequence++
    fun <T> read(select: (Snapshot) -> T) = state.map(select).distinctUntilChanged()
    fun <T> transaction(action: (Snapshot) -> T): T = synchronized(this) { action(state.value) }
}

internal fun availableLoads(item: Equipment): List<Int> {
    if (!item.available || item.stepGrams <= 0 || item.maxGrams < item.minGrams) return emptyList()
    return ((item.minGrams..item.maxGrams step item.stepGrams) + item.extraLoadsGrams).distinct().sorted()
}

private fun seed(clock: Clock, scenario: FakeScenario): Snapshot {
    val now = clock.instant()
    val answers = HealthAnswers(
        HealthTag.entries.associateWith {
            when {
                scenario == FakeScenario.NUMBERS_HIDDEN && it == HealthTag.EATING_DISORDER -> HealthAnswer.YES
                scenario == FakeScenario.FOOD_REFERRAL && it == HealthTag.KIDNEY -> HealthAnswer.UNKNOWN
                else -> HealthAnswer.NO
            }
        },
        RedFlag.entries.associateWith { HealthAnswer.NO }.toMutableMap().apply {
            if (scenario == FakeScenario.HEALTH_GATE_CLOSED) put(RedFlag.EXERTIONAL_CHEST_PAIN, HealthAnswer.UNKNOWN)
        }, HealthAnswer.NO, HealthAnswer.NO,
    )
    val gym = listOf(
        Equipment("barbell", "barbell", "هالتر", true, 2500, 20000, 120000, 20000),
        Equipment("dumbbell", "dumbbell", "دمبل", true, 2500, 2500, 40000),
        Equipment("cable", "cable", "سیم‌کش", true, 5000, 5000, 85000),
        Equipment("bench", "bench", "نیمکت", true, 1, 0, 0),
        Equipment("shoulder_machine", "shoulder_machine", "دستگاه سرشانه", true, 5000, 5000, 80000),
        Equipment("pullup_bar", "pullup_bar", "میلهٔ بارفیکس", true, 2500, 0, 20000),
        Equipment("captains_chair", "captains_chair", "دستگاه زیرشکم", true, 2500, 0, 10000),
    ).map { it.copy(available = scenario != FakeScenario.ALL_FILTERED) }
    if (scenario == FakeScenario.FIRST_RUN) {
        return Snapshot(OnboardingState(), HealthScreening(HealthAnswers()), gym, null, emptyList())
    }
    val days = if (scenario == FakeScenario.MISSED_DAY) setOf(LocalDate.now(clock).minusDays(1).dayOfWeek) else setOf(DayOfWeek.SATURDAY, DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY)
    val onboarding = OnboardingState(
        OnboardingAnswer.Disclaimer(now.minusSeconds(864000)),
        OnboardingAnswer.Profile(GoalType.PERFORMANCE, 32, Experience.INTERMEDIATE, 60),
        OnboardingAnswer.Health(answers), OnboardingAnswer.Gym(gym, DumbbellEntryMode.PER_HAND),
        OnboardingAnswer.TrainingStyle(true, true), OnboardingAnswer.Schedule(days, LocalTime.of(18, 0), true),
    )
    val lastDay = LocalDate.now(clock).minusDays(1)
    val missed = generateSequence(lastDay) { it.minusDays(1) }.first { it.dayOfWeek in days }
    val history = when (scenario) {
        FakeScenario.NO_HISTORY -> emptyList()
        FakeScenario.GOAL_K, FakeScenario.NUMBERS_HIDDEN, FakeScenario.NO_PHOTOS,
        FakeScenario.FIRST_PHOTO, FakeScenario.DUE_COMPARISON -> exampleLiftSessions(now)
        else -> listOf(seedHistory(now))
    }
    return Snapshot(onboarding, HealthScreening(answers), gym, missed.takeIf { scenario == FakeScenario.MISSED_DAY },
        history, failNextLog = scenario == FakeScenario.SAVE_FAILURE)
}

private fun seedHistory(now: Instant): SessionSummary {
    val start = now.minus(Duration.ofDays(8))
    val loads = listOf(50000, 12500, 10000, 35000, 20000, 7500, 0)
    val records = buildList {
        for ((i, exercise) in UpperA.originals.withIndex()) {
            val slot = UpperA.slot(i, exercise, exercise.equipmentType, SessionVariant.FULL, true)
            repeat(slot.plannedSets) { set ->
                val position = SetPosition(1, i, false, set, slot.clusterPattern?.lastIndex)
                add(SetRecord(size + 1L, position, exercise.id, slot.equipmentId, exercise.loadType, loads[i],
                    slot.clusterPattern ?: listOf(exercise.repMin), SetRating.OK, UpperA.rir[SetRating.OK],
                    SetStatus.DONE, start.plusSeconds(120L * (size + 1))))
            }
        }
    }
    return SessionSummary(1, SessionType.UPPER_A, SessionVariant.FULL, SessionStatus.COMPLETED,
        start, start.plusSeconds(3600), records.size, records, emptyList())
}
