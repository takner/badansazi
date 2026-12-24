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

val legs = legOrder.toSet()
enum class DayAdvice { NONE, SMALLER_DAY, REST_ADVISED, WEEK_FULL }
fun Exercise.forMuscleDay(): Exercise {
    val (range, _) = Config.prescription(this)
    return copy(repMin = range.first, repMax = range.last)
}
internal fun daySlot(order: Int, target: BodyMuscle, exercise: Exercise, filters: Filters, reason: Reason) =
    PlannedSlot(order, exercise.forMuscleDay(), requireNotNull(filters.equipment(exercise)).id, Config.ordinarySets, null,
        Config.prescription(exercise).second, null, reason, target)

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
    private val calfTurn: Boolean
    private val lastSplit: DayFocus?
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
                visit += ex.id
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
        val worked = visits.mapValues { (_, ids) -> ids.map { requireNotNull(byId.getValue(it).muscle) } }
        val types = worked.mapValues { trainedFocus(it.value) }
        lastSplit = types.filterValues { it in circle }.minByOrNull { it.key }?.value
        val lastKnee = types.filterValues { it == DayFocus.KNEE_AND_BACK }.keys.minOrNull()
        calfTurn = lastKnee != null && BodyMuscle.CALVES !in worked.getValue(lastKnee)
        val upper = visits.keys.count { it > 0 && (lastKnee == null || it < lastKnee) }
        kneeDue = upper >= Config.upperVisits ||
            (upper >= Config.minUpperVisits && (lastKnee ?: span - 1) >= Config.volumeDays)
        lastSessionAt = latest
        val allowed = catalog.filter { filters.exclude(it) == null }
        statuses = BodyMuscle.entries.map { muscle ->
            val level = levels[muscle] ?: muscle.defaultLevel
            val sets = direct[muscle].orEmpty()
            val interval = when (muscle) {
                in quick -> Config.quickRecoveryDays
                BodyMuscle.LOWER_BACK -> Config.lowerBackRecoveryDays
                else -> Config.recoveryDays
            }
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
                .thenBy { it.loadType == LoadType.PER_HAND && it.bodyPosition != BodyPosition.SUPPORTED }
                .thenByDescending { comparable[it.id]?.loggedAt }
                .thenByDescending { it.compound }.thenBy { used[it.id] })
            val diverse = mutableListOf<Exercise>()
            for (part in parts) if (diverse.none { part.part in it.parts })
                ranked.firstOrNull { part.part in it.parts }?.let { diverse += it }
            MuscleStatus(muscle, level, sets.keys.minOrNull().takeIf { level > 0 }, volume[muscle] ?: 0,
                (Config.weeklyTargets.getOrNull(level - 1) ?: 0) * Config.directHalfSets, wait == 0, wait,
                (diverse + ranked).map { it.id }.distinct(),
                if (options.isEmpty()) blocked(catalog.filter { it.muscle == muscle }) else null, parts)
        }
    }

    private fun rotation(): List<DayFocus> {
        val start = (circle.indexOf(lastSplit) + 1) % circle.size
        val order = circle.drop(start) + circle.take(start)
        fun ready(f: DayFocus) = placesByFocus.getValue(f).map { statuses[it.ordinal].ready }
        val first = order.firstOrNull { ready(it).take(Config.firstPlaces).all { r -> r } }
            ?: order.maxBy { ready(it).count { r -> r } }
        return listOf(first) + (order - first)
    }

    private fun suggested(focus: DayFocus, count: Int): List<DayPick> {
        val projected = volume.toMutableMap()
        val chosen = mutableListOf<Exercise>()
        val picks = mutableMapOf<BodyMuscle, List<String>>()
        val knee = focus == DayFocus.KNEE_AND_BACK
        val needPosture = focus == DayFocus.PULL || focus == DayFocus.SHOULDERS_ARMS
        val cap = Config.maxWeeklyMuscleSets * Config.directHalfSets
        val cost = Config.ordinarySets * Config.directHalfSets
        fun room() = chosen.size < count && total + (chosen.size + 1) * Config.ordinarySets <= Config.weekSets
        fun option(m: BodyMuscle): Exercise? {
            val s = statuses[m.ordinal]
            if (!s.ready || s.level == 0) return null
            val group = picks[m].orEmpty()
            if (group.size >= Config.maxPicksPerMuscle || (group.isNotEmpty() && s.level > 2 && m != BodyMuscle.KNEE_QUADS)) return null
            val load = projected[m] ?: 0
            val due = s.level <= 3 && s.parts.any { p -> p.blocked == null &&
                (p.daysSince ?: span) >= Config.coverageDays && chosen.none { p.part in it.parts } }
            if (!knee && !due && load + cost > if (s.level <= 2) Config.fillSets * Config.directHalfSets else s.targetHalfSets) return null
            val options = s.exerciseIds.map(byId::getValue).filter { ex ->
                ex.muscle == m && ex !in chosen && load + cost <= cap &&
                    group.all { distinctParts(m, byId.getValue(it), ex) } &&
                    ex.helpers.all { (projected[it] ?: 0) + Config.ordinarySets * Config.helperHalfSets <= cap }
            }
            // Leave room for the direct arm places when an equivalent guided
            // chest movement can avoid additional triceps work.
            if (focus != DayFocus.FULL_UPPER && (m == BodyMuscle.UPPER_CHEST || m == BodyMuscle.CHEST)) {
                val arms = statuses[BodyMuscle.TRICEPS.ordinal]
                val reserve = placesByFocus.getValue(focus).count { it == arms.muscle } * cost
                if ((projected[arms.muscle] ?: 0) + reserve >= arms.targetHalfSets) {
                    val first = options.firstOrNull() ?: return null
                    options.firstOrNull { it.parts == first.parts && arms.muscle !in it.helpers }?.let { return it }
                }
            }
            if (needPosture && m == BodyMuscle.UPPER_BACK && !statuses[BodyMuscle.REAR_DELT.ordinal].ready)
                options.firstOrNull { it.id in postureLifts }?.let { return it }
            if (needPosture && m == BodyMuscle.REAR_DELT && chosen.none { it.id in postureLifts })
                options.firstOrNull { it.id in postureLifts }?.let { return it }
            if (m == BodyMuscle.KNEE_QUADS && group.isEmpty())
                options.firstOrNull { MusclePart.RECTUS_FEMORIS in it.parts }?.let { return it }
            return options.firstOrNull()
        }
        fun add(m: BodyMuscle): Boolean {
            if (!room()) return false
            val ex = option(m) ?: return false
            picks[m] = picks[m].orEmpty() + ex.id
            chosen += ex
            ex.credit(projected, Config.ordinarySets)
            return true
        }
        val fixed = placesByFocus.getValue(focus).toMutableList()
        if (knee) {
            if (calfTurn) fixed[Config.fullLegSlots - 1] = BodyMuscle.CALVES
            if (count == Config.smallerSlots) fixed.removeAt(Config.fullLegSlots - 1)
        }
        for (muscle in fixed) if (room()) add(muscle)
        fun deficit(m: BodyMuscle): Double {
            val s = statuses[m.ordinal]
            return (s.targetHalfSets - (projected[m] ?: 0)).toDouble() / s.targetHalfSets * Config.needWeights[s.level - 1]
        }
        while (room()) {
            val spare = spares.getValue(focus).filter { option(it) != null }
                .maxWithOrNull(compareBy<BodyMuscle> { deficit(it) }
                    .thenBy { statuses[it.ordinal].daysSince ?: Int.MAX_VALUE }) ?: break
            add(spare)
        }
        return picks.map { DayPick(it.key, it.value) }
    }

    /** Invalid or stale picks reject the entire request. An explicit empty list stays empty. */
    fun select(variant: SessionVariant, picks: List<DayPick>?, focus: DayFocus? = null): DaySelection? {
        if (filters.health.gate != TrainingGate.Open) return null
        val short = variant == SessionVariant.SHORT
        val count = if (short) Config.shortSlots else places
        val order = rotation()
        val candidates = buildList {
            if (focus != null && focus != DayFocus.CUSTOM && (focus != DayFocus.KNEE_AND_BACK || count > Config.shortSlots)) add(focus)
            if (kneeDue && count > Config.shortSlots) add(DayFocus.KNEE_AND_BACK)
            if (trainedDays.size <= Config.sparseVisits) add(DayFocus.FULL_UPPER)
            addAll(order)
            add(DayFocus.FULL_UPPER)
        }.distinct()
        var focusOfDay = DayFocus.CUSTOM
        val chosen = picks ?: candidates.firstNotNullOfOrNull { type ->
            val proposed = suggested(type, count)
            if (type == DayFocus.KNEE_AND_BACK &&
                proposed.filter { it.muscle in legs }.sumOf { it.exerciseIds.size } < Config.kneeExercises) return@firstNotNullOfOrNull null
            if (proposed.isEmpty() && type != focus) return@firstNotNullOfOrNull null
            focusOfDay = type
            proposed
        }.orEmpty()
        val picked = chosen.associate { it.muscle to it.exerciseIds }
        val ids = chosen.flatMap { it.exerciseIds }
        if (picked.size != chosen.size || ids.size > Config.maxDayExercises || ids.size != ids.distinct().size ||
            ids.size * Config.ordinarySets > Config.maxSessionSets) return null
        for ((muscle, group) in picked) {
            if (group.size == 2 && !distinctParts(muscle, byId[group.first()] ?: return null, byId[group.last()] ?: return null)) return null
            if (group.size > Config.maxPicksPerMuscle || !statuses[muscle.ordinal].exerciseIds.containsAll(group)) return null
        }
        val occupied = ids.toMutableSet()
        val groups = statuses.filter { it.muscle in picked || (it.level > 0 && it.blocked != null) }.map { status ->
            val muscle = status.muscle
            val group = picked[muscle].orEmpty()
            val shown = group.toMutableSet()
            for (id in status.exerciseIds) {
                if (shown.size >= Config.suggestions) break
                val ex = byId.getValue(id)
                if (statuses[requireNotNull(ex.muscle).ordinal].level == 0) continue
                if (picks == null && focusOfDay != DayFocus.KNEE_AND_BACK && ex.muscle in legs) continue
                if (occupied.add(id)) shown += id
            }
            val suggestions = shown.map {
                Suggestion(it, byId.getValue(it).muscle != muscle, comparable[it]?.loadGrams, byId.getValue(it).parts)
            }
            DayMuscle(muscle, status.level, status.daysSince, suggestions, group, muscle.why())
        }
        val reason = Reason(if (short) ReasonCode.SHORT_SESSION else ReasonCode.PLANNED)
        val knee = focusOfDay == DayFocus.KNEE_AND_BACK || ids.count { byId.getValue(it).muscle in legs } >= Config.kneeExercises
        val lifts = chosen.flatMap { group -> group.exerciseIds.map { group.muscle to byId.getValue(it) } }
        // Group by the actual lift, including a helper picked under another heading.
        val byMuscle = lifts.groupBy { requireNotNull(it.second.muscle) }
        val sorted = byMuscle.keys.sortedWith(compareBy<BodyMuscle> {
            if (knee && it in legs) legOrder.indexOf(it) - legOrder.size else it.phase()
        }.thenBy { if (it.phase() == 1 && statuses[it.ordinal].level == 1) 0 else 1 }
            .thenByDescending { byMuscle.getValue(it).any { lift -> lift.second.compound } })
            .flatMap { m -> byMuscle.getValue(m).sortedByDescending { it.second.compound } }.toMutableList()
        // The explicit knee-day sequence puts the curl between the two knee exercises.
        if (knee && sorted.count { it.second.muscle == BodyMuscle.KNEE_QUADS } == 2 &&
            sorted.any { it.second.muscle == BodyMuscle.HAMSTRINGS }) {
            val second = sorted.removeAt(sorted.indexOfLast { it.second.muscle == BodyMuscle.KNEE_QUADS })
            sorted.add(sorted.indexOfLast { it.second.muscle == BodyMuscle.HAMSTRINGS } + 1, second)
        }
        val slots = sorted.mapIndexed { index, (target, ex) -> daySlot(index, target, ex, filters, reason) }
        val followUps = catalog.mapIndexedNotNull { order, ex ->
            val kind = when (filters.inputs.pain[ex.id]?.status) {
                PainStatus.NEEDS_CHECK -> PainFollowUpKind.ASK_IF_STILL_IN_PAIN
                PainStatus.SUSPENDED -> PainFollowUpKind.DISCUSS_REPEATED_PAIN_WITH_CLINICIAN
                else -> return@mapIndexedNotNull null
            }
            PainFollowUp(order, ex.id, kind)
        }
        val ordered = groups.sortedBy {
            val first = slots.indexOfFirst { slot -> slot.targetMuscle == it.muscle }
            if (first == -1) Int.MAX_VALUE else first
        }
        val advice = when {
            daysInRow >= Config.restAfter -> DayAdvice.REST_ADVISED
            picks == null && slots.size < Config.shortSlots -> DayAdvice.WEEK_FULL
            daysInRow >= Config.shrinkAfter -> DayAdvice.SMALLER_DAY
            else -> DayAdvice.NONE
        }
        return DaySelection(ordered, slots, followUps, advice, focusOfDay)
    }
}
