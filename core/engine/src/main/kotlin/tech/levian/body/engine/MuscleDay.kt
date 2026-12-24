package tech.levian.body.engine

import java.time.Instant
import java.time.ZoneId
import tech.levian.body.model.*
import tech.levian.body.engine.EngineConfig as Config

internal fun muscleOptions(target: BodyMuscle, allowed: List<Exercise>): List<Exercise> {
    val direct = allowed.filter { it.muscle == target }
    return if (direct.size >= Config.minDirectOptions) direct else direct + allowed.filter { target in it.helpers }
}

internal fun daySlot(order: Int, target: BodyMuscle, exercise: Exercise, filters: Filters, reason: Reason) =
    PlannedSlot(order, exercise, requireNotNull(filters.equipment(exercise)).id, Config.ordinarySets, null,
        normalRest(exercise.id), null, reason, target)

data class DaySelection(val muscles: List<DayMuscle>, val slots: List<PlannedSlot>, val followUps: List<PainFollowUp>)

// Rest length alone cannot distinguish e.g. a fly from a press.
private val compoundLifts = setOf(
    "incline_barbell_press", "plate_incline_chest_press", "split_smith_incline_press", "seated_barbell_shoulder_press",
    "plate_loaded_shoulder_press", "plate_loaded_chest_press", "plate_loaded_lat_pulldown", "assisted_pull_up",
    "chest_supported_t_bar_row", "assisted_dip", "v_squat", "machine_hip_thrust",
    "barbell_bench_press", "dumbbell_bench_press", "machine_chest_press", "dip",
    "incline_dumbbell_press", "smith_incline_press", "seated_dumbbell_shoulder_press", "machine_shoulder_press",
    "chest_supported_row", "seated_cable_row", "one_arm_dumbbell_row", "lat_pulldown", "pull_up",
    "barbell_back_squat", "hack_squat", "leg_press", "goblet_squat", "bulgarian_split_squat", "dumbbell_step_up",
    "romanian_deadlift", "dumbbell_romanian_deadlift", "barbell_deadlift", "dumbbell_good_morning",
)

private val quick = setOf(BodyMuscle.UPPER_ABS, BodyMuscle.LOWER_ABS, BodyMuscle.OBLIQUES,
    BodyMuscle.CALVES, BodyMuscle.FOREARMS)

private fun Exercise.credit(counts: MutableMap<BodyMuscle, Int>, sets: Int) {
    fun add(m: BodyMuscle, half: Int) { counts[m] = (counts[m] ?: 0) + sets * half }
    add(requireNotNull(muscle), Config.directHalfSets)
    helpers.forEach { add(it, Config.helperHalfSets) }
}

/** A snapshot for a single local date. Both preview and start construct one from current inputs. */
class MuscleDay(
    private val catalog: List<Exercise>, rules: HealthRules, inputs: PlanInputs,
    history: List<SessionSummary>, levels: Map<BodyMuscle, Int>, now: Instant, private val zone: ZoneId,
) {
    private val filters = Filters(inputs, rules.assess(inputs.screening))
    private val byId = catalog.associateBy { it.id }
    private val today = now.atZone(zone).toLocalDate().toEpochDay()
    private fun age(at: Instant) = (today - at.atZone(zone).toLocalDate().toEpochDay()).coerceAtLeast(0).toInt()
    private val volume = mutableMapOf<BodyMuscle, Int>()
    private val lastCredit = mutableMapOf<BodyMuscle, Int>()
    private val comparable = mutableMapOf<String, SetRecord>()
    private var span = 0
    val lastSessionAt: Instant?
    val daysSinceSession: Int? get() = lastSessionAt?.let(::age)
    val statuses: List<MuscleStatus>

    init {
        val direct = mutableMapOf<BodyMuscle, MutableMap<Int, Int>>()
        val used = mutableMapOf<String, Instant>()
        var latest: Instant? = null
        val recordOrder = compareBy(SetRecord::loggedAt, SetRecord::id)
        for (session in history) {
            if (session.status == SessionStatus.ACTIVE) continue
            for (set in session.records) {
                if (set.status != SetStatus.DONE || set.position.isWarmup) continue
                latest = maxOf(latest ?: session.endedAt, session.endedAt)
                val ex = byId[set.exerciseId] ?: continue
                val muscle = requireNotNull(ex.muscle)
                val days = age(set.loggedAt)
                span = maxOf(span, days + 1)
                val perDay = direct.getOrPut(muscle) { mutableMapOf() }
                perDay[days] = (perDay[days] ?: 0) + 1
                for (m in ex.helpers + muscle) lastCredit[m] = minOf(lastCredit[m] ?: days, days)
                if (days < Config.volumeDays) ex.credit(volume, 1)
                used[ex.id] = maxOf(used[ex.id] ?: set.loggedAt, set.loggedAt)
                val previous = comparable[ex.id]
                if (set.loadGrams != null && set.equipmentId == filters.equipment(ex)?.id &&
                    set.loadType == ex.loadType && set.reps.size == 1 &&
                    (previous == null || recordOrder.compare(set, previous) > 0)) comparable[ex.id] = set
            }
        }
        lastSessionAt = latest
        val allowed = catalog.filter { filters.exclude(it) == null }
        statuses = BodyMuscle.entries.map { muscle ->
            val level = levels[muscle] ?: muscle.defaultLevel
            val sets = direct[muscle].orEmpty()
            val interval = if (muscle in quick) Config.quickRecoveryDays else Config.recoveryDays
            val rest = sets.filterValues { it >= Config.recoverySets }.keys.minOrNull()
                ?.let { (interval - it).coerceAtLeast(0) } ?: 0
            val options = muscleOptions(muscle, allowed)
            val ranked = options.groupBy { it.muscle != muscle }.values.flatMap { group ->
                val last = group.filter { it.id in comparable }.maxByOrNull { comparable.getValue(it.id).loggedAt }
                group.sortedWith(compareBy({ it != last }, { used[it.id] }))
            }
            val reason = if (options.isNotEmpty()) null else
                catalog.firstOrNull { it.muscle == muscle }?.let { filters.exclude(it) } ?: Reason(ReasonCode.NO_ALLOWED_SUBSTITUTE)
            MuscleStatus(muscle, level, sets.keys.minOrNull(), volume[muscle] ?: 0,
                Config.weeklyTargets[level - 1] * Config.directHalfSets, rest == 0, rest, ranked.map { it.id }, reason)
        }
    }

    // Account for helper work as each choice is made. After a week without any
    // credit, raise urgency to prevent low-priority muscles starving indefinitely.
    private fun suggested(count: Int): List<DayPick> {
        val projected = volume.toMutableMap()
        val credited = mutableSetOf<BodyMuscle>()
        val selected = mutableSetOf<BodyMuscle>()
        val choices = statuses.filter { it.ready && it.blocked == null }.toMutableList()
        fun need(s: MuscleStatus): Double {
            val missing = (s.targetHalfSets - (projected[s.muscle] ?: 0)).coerceAtLeast(0)
            val overdue = s.muscle !in credited && (lastCredit[s.muscle] ?: span) >= Config.coverageDays
            // When only indirect work is possible it closes only half as much of the gap.
            val credit = if (byId.getValue(s.exerciseIds.first()).muscle == s.muscle) Config.directHalfSets
                else Config.helperHalfSets
            return missing.toDouble() * Config.needWeights[s.level - 1] * credit /
                (s.targetHalfSets * Config.directHalfSets) + if (overdue) Config.coverageBonus else 0
        }
        val order = compareBy<MuscleStatus>({ need(it) }, { it.daysSince ?: Int.MAX_VALUE })
        return buildList {
            while (size < count && choices.isNotEmpty()) {
                val best = choices.maxWithOrNull(order)!!
                choices.remove(best)
                val ex = byId.getValue(best.exerciseIds.first())
                val primary = requireNotNull(ex.muscle)
                if (!statuses[primary.ordinal].ready || !selected.add(primary)) continue
                add(DayPick(best.muscle, listOf(ex.id)))
                credited += primary
                credited += ex.helpers
                ex.credit(projected, Config.ordinarySets)
            }
        }
    }

    /** Invalid or stale picks reject the entire request. An explicit empty list stays empty. */
    fun select(variant: SessionVariant, picks: List<DayPick>?): DaySelection? {
        if (filters.health.gate != TrainingGate.Open) return null
        val short = variant == SessionVariant.SHORT
        val chosen = picks ?: suggested(if (short) Config.shortSlots else Config.dayMuscles)
        val picked = chosen.associate { it.muscle to it.exerciseIds }
        val ids = chosen.flatMap { it.exerciseIds }
        if (picked.size != chosen.size || ids.size > Config.maxDayExercises || ids.size != ids.distinct().size ||
            ids.size * Config.ordinarySets > Config.maxSessionSets) return null
        for ((muscle, group) in picked) {
            if (group.size > Config.maxPicksPerMuscle || !statuses[muscle.ordinal].exerciseIds.containsAll(group)) return null
        }
        val occupied = ids.toMutableSet()
        val groups = statuses.filter { it.muscle in picked || it.blocked != null }.map { status ->
            val muscle = status.muscle
            val group = picked[muscle].orEmpty()
            val shown = group.toMutableSet()
            for (id in status.exerciseIds) {
                if (shown.size >= Config.suggestions) break
                if (occupied.add(id)) shown += id
            }
            val suggestions = status.exerciseIds.filter { it in shown }.map {
                Suggestion(it, byId.getValue(it).muscle != muscle, comparable[it]?.loadGrams)
            }
            DayMuscle(muscle, status.level, status.daysSince, suggestions, group)
        }
        val reason = Reason(if (short) ReasonCode.SHORT_SESSION else ReasonCode.PLANNED)
        val slots = groups.flatMap { group -> group.picked.map { group.muscle to byId.getValue(it) } }
            .sortedWith(compareBy<Pair<BodyMuscle, Exercise>> { statuses[it.first.ordinal].level }
                .thenByDescending { it.second.id in compoundLifts })
            .mapIndexed { index, (target, ex) -> daySlot(index, target, ex, filters, reason) }
        val followUps = catalog.mapIndexedNotNull { order, ex ->
            val kind = when (filters.inputs.pain[ex.id]?.status) {
                PainStatus.NEEDS_CHECK -> PainFollowUpKind.ASK_IF_STILL_IN_PAIN
                PainStatus.SUSPENDED -> PainFollowUpKind.DISCUSS_REPEATED_PAIN_WITH_CLINICIAN
                else -> return@mapIndexedNotNull null
            }
            PainFollowUp(order, ex.id, kind)
        }
        val ordered = groups.sortedWith(compareBy<DayMuscle> { it.level }.thenBy {
            val first = slots.indexOfFirst { slot -> slot.targetMuscle == it.muscle }
            if (first == -1) Int.MAX_VALUE else first
        })
        return DaySelection(ordered, slots, followUps)
    }
}
