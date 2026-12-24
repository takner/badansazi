package tech.levian.body.engine

import java.time.Instant
import java.time.ZoneId
import tech.levian.body.model.*
import tech.levian.body.engine.EngineConfig as Config

internal fun muscleOptions(target: BodyMuscle, allowed: List<Exercise>): List<Exercise> {
    val direct = allowed.filter { it.muscle == target }
    return direct + allowed.filter { ex -> target in ex.helpers &&
        (direct.size < Config.minDirectOptions || ex.parts.any { it.parent == target }) }
}

internal fun distinctParts(m: BodyMuscle, a: Exercise, b: Exercise): Boolean {
    val first = a.parts.filter { it.parent == m }
    val second = b.parts.filter { it.parent == m }
    return first.any { x -> second.any { y -> x != y } } && first.toSet() != second.toSet()
}

val legs = setOf(BodyMuscle.KNEE_QUADS, BodyMuscle.QUADS, BodyMuscle.HAMSTRINGS, BodyMuscle.CALVES, BodyMuscle.GLUTES)
private val backs = listOf(BodyMuscle.LATS, BodyMuscle.UPPER_BACK, BodyMuscle.LOWER_BACK)
enum class DayAdvice { NONE, SMALLER_DAY, REST_ADVISED, WEEK_FULL }
enum class DayFocus { UPPER, KNEE_AND_BACK }
internal fun daySlot(order: Int, target: BodyMuscle, exercise: Exercise, filters: Filters, reason: Reason) =
    PlannedSlot(order, exercise, requireNotNull(filters.equipment(exercise)).id, Config.ordinarySets, null,
        normalRest(exercise.id), null, reason, target)

data class DaySelection(val muscles: List<DayMuscle>, val slots: List<PlannedSlot>, val followUps: List<PainFollowUp>,
    val advice: DayAdvice, val focus: DayFocus)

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
    private val filters = Filters(inputs.copy(web = true), rules.assess(inputs.screening))
    private val byId = catalog.associateBy { it.id }
    private val date = now.atZone(zone).toLocalDate()
    private val today = date.toEpochDay()
    private fun age(at: Instant) = (today - at.atZone(zone).toLocalDate().toEpochDay()).toInt()
    private val volume = mutableMapOf<BodyMuscle, Int>()
    private val comparable = mutableMapOf<String, SetRecord>()
    private var span = 0
    private var total = 0
    val trainedDays: List<String>
    val daysInRow: Int
    val lastSessionAt: Instant?
    val daysSinceSession: Int? get() = lastSessionAt?.let { age(it).coerceAtLeast(0) }
    val statuses: List<MuscleStatus>
    private val kneeDue: Boolean
    private val places: Int

    init {
        val direct = mutableMapOf<BodyMuscle, MutableMap<Int, Int>>()
        val helped = mutableMapOf<BodyMuscle, MutableMap<Int, Int>>()
        val partCounts = mutableMapOf<MusclePart, Int>()
        val partAge = mutableMapOf<MusclePart, Int>()
        val visits = mutableMapOf<Int, MutableSet<String>>()
        val used = mutableMapOf<String, Instant>()
        var latest: Instant? = null
        val recordOrder = compareBy(SetRecord::loggedAt, SetRecord::id)
        for (session in history) {
            if (session.status == SessionStatus.ACTIVE) continue
            for (set in session.records) {
                if (set.status != SetStatus.DONE || set.position.isWarmup) continue
                val days = age(set.loggedAt).coerceAtLeast(0)
                latest = maxOf(latest ?: session.endedAt, session.endedAt)
                val visit = visits.getOrPut(days) { mutableSetOf() }
                if (days < Config.volumeDays) total++
                val ex = byId[set.exerciseId] ?: continue
                val muscle = requireNotNull(ex.muscle)
                if (muscle in legs) visit += ex.id
                span = maxOf(span, days + 1)
                fun count(map: MutableMap<BodyMuscle, MutableMap<Int, Int>>, m: BodyMuscle) {
                    val daily = map.getOrPut(m) { mutableMapOf() }
                    daily[days] = (daily[days] ?: 0) + 1
                }
                count(direct, muscle)
                ex.helpers.forEach { count(helped, it) }
                if (days < Config.volumeDays) ex.credit(volume, 1)
                for (part in ex.parts) {
                    partAge[part] = minOf(partAge[part] ?: days, days)
                    if (days < Config.partDays) partCounts[part] = (partCounts[part] ?: 0) +
                        if (part.parent == muscle) Config.directHalfSets else Config.helperHalfSets
                }
                used[ex.id] = maxOf(used[ex.id] ?: set.loggedAt, set.loggedAt)
                val previous = comparable[ex.id]
                if (set.loadGrams != null && set.equipmentId == filters.equipment(ex)?.id &&
                    set.loadType == ex.loadType && set.reps.size == 1 &&
                    (previous == null || recordOrder.compare(set, previous) > 0)) comparable[ex.id] = set
            }
        }
        trainedDays = visits.keys.filter { it < Config.volumeDays }.sortedDescending().map { date.minusDays(it.toLong()).toString() }
        daysInRow = (1..visits.size).takeWhile { it in visits }.size
        places = when {
            daysInRow >= Config.restAfter -> Config.shortSlots
            daysInRow >= Config.shrinkAfter -> Config.smallerSlots
            else -> Config.dayMuscles
        }
        val lastKnee = visits.filterValues { it.size >= Config.kneeExercises }.keys.minOrNull()
        val upper = visits.keys.count { it > 0 && (lastKnee == null || it < lastKnee) }
        kneeDue = upper >= Config.upperVisits ||
            (upper >= Config.minUpperVisits && (lastKnee ?: span - 1) >= Config.volumeDays)
        lastSessionAt = latest
        val allowed = catalog.filter { filters.exclude(it) == null }
        statuses = BodyMuscle.entries.map { muscle ->
            val level = levels[muscle] ?: muscle.defaultLevel
            val sets = direct[muscle].orEmpty()
            val interval = if (muscle in quick) Config.quickRecoveryDays else Config.recoveryDays
            val rest = sets.filterValues { it >= Config.recoverySets }.keys.minOrNull()
                ?.let { (interval - it).coerceAtLeast(0) } ?: 0
            val helperRest = helped[muscle].orEmpty().filterValues { it >= Config.helperRecoverySets }.keys.minOrNull()
                ?.let { (Config.quickRecoveryDays - it).coerceAtLeast(0) } ?: 0
            val wait = maxOf(rest, helperRest)
            fun blocked(rows: List<Exercise>) = rows.firstOrNull()?.let { filters.exclude(it) } ?: Reason(ReasonCode.NO_ALLOWED_SUBSTITUTE)
            val parts = MusclePart.entries.filter { it.parent == muscle }.map { part ->
                PartStatus(part, partCounts[part] ?: 0, partAge[part].takeIf { level > 0 },
                    if (allowed.any { part in it.parts }) null else blocked(catalog.filter { part in it.parts }))
            }.sortedWith(compareBy<PartStatus> { it.halfSets14 }.thenByDescending { it.daysSince ?: Int.MAX_VALUE })
            val options = muscleOptions(muscle, allowed)
            val ranked = options.sortedWith(compareBy<Exercise> { it.muscle != muscle }
                .thenBy { ex -> parts.indexOfFirst { it.part in ex.parts }.let { if (it < 0) Int.MAX_VALUE else it } }
                .thenByDescending { comparable[it.id]?.loggedAt }.thenBy { used[it.id] })
            val diverse = mutableListOf<Exercise>()
            for (part in parts) if (diverse.none { part.part in it.parts })
                ranked.firstOrNull { part.part in it.parts }?.let { diverse += it }
            MuscleStatus(muscle, level, sets.keys.minOrNull().takeIf { level > 0 }, volume[muscle] ?: 0,
                (Config.weeklyTargets.getOrNull(level - 1) ?: 0) * Config.directHalfSets, wait == 0, wait,
                (diverse + ranked).map { it.id }.distinct(),
                if (options.isEmpty()) blocked(catalog.filter { it.muscle == muscle }) else null, parts)
        }
    }

    private fun suggested(count: Int): List<DayPick> {
        val projected = volume.toMutableMap()
        val picks = mutableMapOf<BodyMuscle, List<String>>()
        val chosen = mutableListOf<Exercise>()
        fun fits(ex: Exercise): Boolean {
            val primary = statuses[requireNotNull(ex.muscle).ordinal]
            if (!primary.ready || primary.level == 0 || ex in chosen) return false
            val cap = Config.maxWeeklyMuscleSets * Config.directHalfSets
            return (projected[primary.muscle] ?: 0) + Config.ordinarySets * Config.directHalfSets <= cap &&
                ex.helpers.all { (projected[it] ?: 0) + Config.ordinarySets * Config.helperHalfSets <= cap }
        }
        fun room() = chosen.size < count && total + (chosen.size + 1) * Config.ordinarySets <= Config.weekSets
        fun add(m: BodyMuscle, ex: Exercise) {
            picks[m] = picks[m].orEmpty() + ex.id
            chosen += ex
            ex.credit(projected, Config.ordinarySets)
        }
        fun options(m: BodyMuscle): List<Exercise> {
            val status = statuses[m.ordinal]
            if (!status.ready || status.level == 0) return emptyList()
            val previous = picks[m]?.firstOrNull()?.let(byId::getValue)
            return status.exerciseIds.map(byId::getValue).filter {
                fits(it) && (previous == null || distinctParts(m, previous, it))
            }
        }
        if (kneeDue && count > Config.shortSlots) {
            val legSlots = if (count == Config.dayMuscles) Config.fullLegSlots else Config.smallLegSlots
            fun leg(m: BodyMuscle, part: MusclePart? = null) {
                if (!room() || chosen.size == legSlots) return
                val choices = options(m)
                val ex = choices.firstOrNull { part != null && part in it.parts } ?: choices.firstOrNull() ?: return
                add(m, ex)
            }
            leg(BodyMuscle.KNEE_QUADS, MusclePart.RECTUS_FEMORIS)
            leg(BodyMuscle.KNEE_QUADS, MusclePart.VASTUS_LATERALIS)
            leg(BodyMuscle.HAMSTRINGS)
            for (m in listOf(BodyMuscle.QUADS, BodyMuscle.CALVES).sortedBy { projected[it] ?: 0 }) leg(m)
            if (chosen.size >= Config.kneeExercises) {
                for (m in backs.sortedBy { projected[it] ?: 0 }.take(count - legSlots))
                    if (room()) options(m).firstOrNull { it.muscle !in legs }?.let { add(m, it) }
                return picks.map { DayPick(it.key, it.value) }
            }
            if (chosen.isNotEmpty()) {
                chosen.clear()
                picks.clear()
                projected.clear()
                projected.putAll(volume)
            }
        }
        while (room()) {
            val candidates = statuses.mapNotNull { s ->
                val m = s.muscle
                if (m in legs || s.level == 0 || (m in picks && (s.level > 2 || picks.getValue(m).size >= Config.maxPicksPerMuscle))) return@mapNotNull null
                val options = options(m).filter { it.muscle !in legs }
                // Avoid crowding out a later direct lift with incidental work.
                val first = options.firstOrNull() ?: return@mapNotNull null
                val focusParts = first.parts.filter { it.parent == m }
                val ex = options.firstOrNull { lift -> lift.parts.containsAll(focusParts) && lift.helpers.none { helper ->
                    val other = statuses[helper.ordinal]
                    val reserve = if (other.parts.size >= Config.reserveParts && other.level in 1..2)
                        Config.reserveSets else 0
                    (projected[helper] ?: 0) >= (Config.fillSets - reserve) * Config.directHalfSets
                } } ?: first
                val load = projected[m] ?: 0
                val deficit = s.targetHalfSets - load
                val oldest = s.parts.filter { it.blocked == null && chosen.none { ex -> it.part in ex.parts } }
                    .maxOfOrNull { it.daysSince ?: span } ?: 0
                val overdue = s.level <= 3 && oldest >= Config.coverageDays
                val pressure = s.level <= 3 && oldest >= Config.partLeadDays &&
                    (deficit > 0 || s.parts.size >= Config.reserveParts)
                val score = when {
                    s.level == 1 && deficit > 0 -> Config.priorityBonus + deficit.toDouble()
                    overdue || pressure -> Config.coverageBonus + oldest.toDouble() +
                        if (m !in picks && s.parts.count { (it.daysSince ?: span) >= Config.coverageDays } > 1) Config.multiPartBonus else 0
                    s.level >= 3 && deficit < Config.ordinarySets * Config.directHalfSets -> return@mapNotNull null
                    deficit > 0 -> deficit.toDouble() * Config.needWeights[s.level - 1] / s.targetHalfSets
                    s.level <= 2 && load + Config.ordinarySets * Config.directHalfSets <= Config.fillSets * Config.directHalfSets -> -s.level.toDouble()
                    else -> return@mapNotNull null
                }
                Triple(m, ex, score)
            }
            val best = candidates.maxWithOrNull(compareBy<Triple<BodyMuscle, Exercise, Double>> { it.third }
                .thenBy { statuses[it.first.ordinal].daysSince ?: Int.MAX_VALUE }) ?: break
            add(best.first, best.second)
        }
        return picks.map { DayPick(it.key, it.value) }
    }

    /** Invalid or stale picks reject the entire request. An explicit empty list stays empty. */
    fun select(variant: SessionVariant, picks: List<DayPick>?): DaySelection? {
        if (filters.health.gate != TrainingGate.Open) return null
        val short = variant == SessionVariant.SHORT
        val chosen = picks ?: suggested(if (short) Config.shortSlots else places)
        val picked = chosen.associate { it.muscle to it.exerciseIds }
        val ids = chosen.flatMap { it.exerciseIds }
        if (picked.size != chosen.size || ids.size > Config.maxDayExercises || ids.size != ids.distinct().size ||
            ids.size * Config.ordinarySets > Config.maxSessionSets) return null
        for ((muscle, group) in picked) {
            if (group.size == 2 && !distinctParts(muscle, byId[group.first()] ?: return null, byId[group.last()] ?: return null)) return null
            if (group.size > Config.maxPicksPerMuscle || !statuses[muscle.ordinal].exerciseIds.containsAll(group)) return null
        }
        val focusOfDay = if (ids.count { byId.getValue(it).muscle in legs } >= Config.kneeExercises)
            DayFocus.KNEE_AND_BACK else DayFocus.UPPER
        val occupied = ids.toMutableSet()
        val groups = statuses.filter { it.muscle in picked || (it.level > 0 && it.blocked != null) }.map { status ->
            val muscle = status.muscle
            val group = picked[muscle].orEmpty()
            val shown = group.toMutableSet()
            for (id in status.exerciseIds) {
                if (shown.size >= Config.suggestions) break
                val ex = byId.getValue(id)
                if (statuses[requireNotNull(ex.muscle).ordinal].level == 0) continue
                if (picks == null && focusOfDay == DayFocus.UPPER && ex.muscle in legs) continue
                if (occupied.add(id)) shown += id
            }
            val suggestions = shown.map {
                Suggestion(it, byId.getValue(it).muscle != muscle, comparable[it]?.loadGrams, byId.getValue(it).parts)
            }
            DayMuscle(muscle, status.level, status.daysSince, suggestions, group)
        }
        val reason = Reason(if (short) ReasonCode.SHORT_SESSION else ReasonCode.PLANNED)
        val slots = groups.flatMap { group -> group.picked.map { group.muscle to byId.getValue(it) } }
            .sortedWith(compareBy<Pair<BodyMuscle, Exercise>> { statuses[it.first.ordinal].level }
                .thenByDescending { it.second.compound })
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
        val advice = when {
            daysInRow >= Config.restAfter -> DayAdvice.REST_ADVISED
            picks == null && slots.size < Config.shortSlots -> DayAdvice.WEEK_FULL
            daysInRow >= Config.shrinkAfter -> DayAdvice.SMALLER_DAY
            else -> DayAdvice.NONE
        }
        return DaySelection(ordered, slots, followUps, advice, focusOfDay)
    }
}
