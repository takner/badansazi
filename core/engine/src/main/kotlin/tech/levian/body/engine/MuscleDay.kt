package tech.levian.body.engine

import java.time.Instant
import java.time.ZoneId
import tech.levian.body.model.*
import tech.levian.body.model.BodyMuscle.*
import tech.levian.body.engine.EngineConfig as Config

internal fun muscleOptions(target: BodyMuscle, allowed: List<Exercise>): List<Exercise> {
    val direct = allowed.filter { it.muscle == target }
    return direct + allowed.filter { ex -> target in ex.helpers &&
        (direct.size < Config.minDirectOptions || ex.parts.any { it.parent == target }) }
}

internal fun distinctParts(m: BodyMuscle, a: Exercise, b: Exercise): Boolean {
    if (m == BodyMuscle.UPPER_CHEST) return a.id != b.id && a.muscle == m && b.muscle == m && (a.compound || b.compound)
    val first = a.parts.filter { it.parent == m }
    val second = b.parts.filter { it.parent == m }
    return first.any { x -> second.any { y -> x != y } } && first.toSet() != second.toSet()
}

val legs = legOrder.toSet()
enum class DayAdvice { NONE, SMALLER_DAY, REST_ADVISED, WEEK_FULL }
fun Exercise.forMuscleDay(): Exercise {
    val range = Config.dayReps(this)
    return copy(repMin = range.first, repMax = range.last)
}
internal fun daySlot(order: Int, target: BodyMuscle, exercise: Exercise, filters: Filters, reason: Reason) =
    PlannedSlot(order, exercise.forMuscleDay(), requireNotNull(filters.equipment(exercise)).id, Config.ordinarySets, null,
        Config.workRestSeconds(null), null, reason, target)

data class DaySelection(val muscles: List<DayMuscle>, val slots: List<PlannedSlot>, val followUps: List<PainFollowUp>,
    val advice: DayAdvice, val focus: DayFocus)

private val quick = setOf(BodyMuscle.UPPER_ABS, BodyMuscle.LOWER_ABS, BodyMuscle.OBLIQUES,
    BodyMuscle.CALVES, BodyMuscle.FOREARMS)

internal fun Exercise.credit(counts: MutableMap<BodyMuscle, Int>, sets: Int) {
    fun add(m: BodyMuscle, half: Int) { counts[m] = (counts[m] ?: 0) + sets * half }
    add(requireNotNull(muscle), Config.directHalfSets)
    helpers.forEach { add(it, Config.helperHalfSets) }
}

/** A snapshot for a single local date. Both preview and start construct one from current inputs. */
class MuscleDay(
    private val catalog: List<Exercise>, rules: HealthRules, inputs: PlanInputs,
    private val history: List<SessionSummary>, levels: Map<BodyMuscle, Int>, private val now: Instant, private val zone: ZoneId,
    private val preferredLifts: Map<MusclePart, String> = emptyMap(),
) {
    private val off = inputs.disabledMuscles + BodyMuscle.entries.filter { (levels[it] ?: it.defaultLevel) == 0 }
    private val filters = Filters(inputs.copy(web = true, disabledMuscles = off), rules.assess(inputs.screening))
    private val byId = catalog.associateBy { it.id }
    private val date = now.atZone(zone).toLocalDate()
    private val today = date.toEpochDay()
    private fun age(at: Instant) = (today - at.atZone(zone).toLocalDate().toEpochDay()).toInt()
    private val volume = mutableMapOf<BodyMuscle, Int>()
    private val comparable = mutableMapOf<String, SetRecord>()
    private var span = 0
    private var total = 0
    val weekWorkSets get() = total
    private var expiringInTwoDays = 0
    private var expiringTomorrow = 0
    private val kneeNext: Boolean
    val trainedDays: List<String>
    val daysInRow: Int
    val lastSessionAt: Instant?
    val daysSinceSession: Int? get() = lastSessionAt?.let { age(it).coerceAtLeast(0) }
    val statuses: List<MuscleStatus>
    private val kneeDue: Boolean
    private val nextObliques: Boolean
    private val lastTypes: Map<DayFocus, Int>
    private val turn: MusclePart

    init {
        val direct = mutableMapOf<BodyMuscle, MutableMap<Int, Int>>()
        val helped = mutableMapOf<BodyMuscle, MutableMap<Int, Int>>()
        val partCounts = mutableMapOf<MusclePart, Int>()
        val partAge = mutableMapOf<MusclePart, Int>()
        val visits = mutableMapOf<Int, MutableSet<String>>()
        val used = mutableMapOf<String, Instant>()
        var latest: Instant? = null
        val recordOrder = compareBy(SetRecord::loggedAt, SetRecord::id)
        for ((at, id) in inputs.timedWork) {
            val exercise = byId[id] ?: continue
            val days = age(at).coerceAtLeast(0)
            if (days < Config.volumeDays) {
                total++
                exercise.credit(volume, 1)
            }
            val muscle = requireNotNull(exercise.muscle)
            val counts = direct.getOrPut(muscle) { mutableMapOf() }
            counts[days] = (counts[days] ?: 0) + 1
        }
        for (session in history) {
            if (session.status == SessionStatus.ACTIVE) continue
            for (set in session.records) {
                if (set.status != SetStatus.DONE || set.position.isWarmup) continue
                val days = age(set.loggedAt).coerceAtLeast(0)
                latest = maxOf(latest ?: set.loggedAt, set.loggedAt)
                val visit = visits.getOrPut(days) { mutableSetOf() }
                if (days < Config.volumeDays) total++
                if (days >= Config.volumeDays - 2 && days < Config.volumeDays) expiringInTwoDays++
                if (days == Config.volumeDays - 1) expiringTomorrow++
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
        val worked = visits.mapValues { (_, ids) -> ids.map { requireNotNull(byId.getValue(it).muscle) } }
        val types = worked.mapValues { trainedFocus(it.value) }
        lastTypes = circle.mapNotNull { f -> types.filterValues { it == f }.keys.minOrNull()?.let { f to it } }.toMap()
        nextObliques = types.filterValues { it == DayFocus.PUSH }.keys.sorted()
            .map { worked.getValue(it) }.firstOrNull { UPPER_ABS in it || OBLIQUES in it }?.contains(UPPER_ABS) == true
        val lastKnee = types.filterValues { it == DayFocus.KNEE_AND_BACK }.keys.minOrNull()
        val upper = visits.keys.count { it > 0 && (lastKnee == null || it < lastKnee) }
        kneeDue = upper >= Config.upperVisits ||
            (upper >= Config.minUpperVisits && (lastKnee ?: span - 1) >= Config.volumeDays)
        kneeNext = upper + 1 >= Config.upperVisits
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
            // Rank the same eligible list for added muscles and automatic places.
            // The place still determines whether to take a press or an isolation.
            fun equipmentRank(ex: Exercise): Int {
                val part = ex.parts.firstOrNull { it.parent == muscle && it in Config.preferredEquipmentByPart }
                    ?: return Int.MAX_VALUE
                if (preferredLifts[part] == ex.id) return -1
                val rank = Config.preferredEquipmentByPart.getValue(part).indexOfFirst { tool ->
                    tool.type == ex.equipmentType && (tool.compound == null || tool.compound == ex.compound)
                }
                return if (rank < 0) Int.MAX_VALUE else rank
            }
            val ranked = options.sortedWith(compareBy<Exercise> { it.muscle != muscle }
                .thenBy { ex -> parts.indexOfFirst { it.part in ex.parts }.let { if (it < 0) Int.MAX_VALUE else it } }
                .thenBy(::equipmentRank)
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
        turn = smallTurn.filter { p -> statuses[p.parent.ordinal].let { s ->
            s.ready && s.level > 0 && s.exerciseIds.any { p in byId.getValue(it).parts }
        } }.maxByOrNull(::partAge) ?: MusclePart.TRAPS
    }

    private fun rotation(): List<DayFocus> {
        val last = lastTypes.minByOrNull { it.value }?.key
        // After whole-upper visits the first split need not begin with two more triceps slots.
        val start = if (last == null && statuses[TRICEPS.ordinal].let { it.level > 0 && it.weekHalfSets >= it.targetHalfSets })
            circle.indexOf(DayFocus.SHOULDERS_ARMS) else (circle.indexOf(last) + 1) % circle.size
        val order = circle.drop(start) + circle.take(start)
        fun ready(m: BodyMuscle) = statuses[m.ordinal].let { it.ready && it.level > 0 && it.blocked == null }
        val overdue = order.filter { f ->
            val fixed = placesByFocus.getValue(f)
            (lastTypes[f] ?: span) >= Config.rotationDays && fixed.count(::ready) * 2 >= fixed.size
        }.maxByOrNull { lastTypes[it] ?: span }
        val first = overdue ?: order.firstOrNull { f ->
            placesByFocus.getValue(f).distinct().take(Config.firstPlaces).all(::ready)
        } ?: order.maxBy { placesByFocus.getValue(it).count(::ready) }
        return listOf(first) + (order - first)
    }

    private fun partAge(part: MusclePart) = statuses[part.parent.ordinal].parts.first { it.part == part }.daysSince ?: Int.MAX_VALUE

    private fun turns(focus: DayFocus): List<BodyMuscle> {
        val fixed = placesByFocus.getValue(focus).toMutableList()
        if (focus == DayFocus.PUSH && nextObliques) fixed[fixed.lastIndex] = OBLIQUES
        if (focus == DayFocus.PULL) fixed[fixed.indexOf(TRAPS)] = turn.parent
        return fixed
    }

    private fun placesFor(fixed: List<BodyMuscle>, count: Int): List<BodyMuscle> {
        if (count >= fixed.size) return fixed
        val keep = fixed.indices.sortedWith(compareBy<Int> { it != 0 }
            .thenBy { fixed.indexOf(fixed[it]) != it }
            // Protect the top priorities in a normal visit. Rotate
            // the remaining places among the other eligible muscles.
            .thenBy { (LATS in fixed && UPPER_CHEST in fixed || trainedDays.size < Config.upperVisits) && statuses[fixed[it].ordinal].level != 1 }
            .thenBy { statuses[fixed[it].ordinal].let { s ->
                s.weekHalfSets >= s.targetHalfSets && s.parts.none { p -> p.blocked == null && partAge(p.part) >= Config.coverageDays }
            } }
            // On three-place visits protect level one until a part has waited a full fortnight.
            .thenByDescending { i ->
                val status = statuses[fixed[i].ordinal]
                val oldest = status.parts.filter { it.blocked == null }.maxOfOrNull { partAge(it.part) } ?: 0
                when {
                    count > Config.shortSlots -> 0
                    status.level == 1 -> maxOf(oldest, Config.partDays)
                    else -> oldest
                }
            }
            .thenByDescending { statuses[fixed[it].ordinal].daysSince ?: Int.MAX_VALUE })
        return keep.take(count).sorted().map { fixed[it] }
    }

    // In dense weeks leave room for a five-place knee visit and a short visit after it.
    // Only count old sets that actually leave the rolling window by then.
    private fun budget(count: Int, knee: Boolean): Int {
        val remaining = (Config.weekSets - total) / Config.ordinarySets
        val limit = when {
            knee -> maxOf(Config.smallerSlots, remaining + expiringTomorrow / Config.ordinarySets - Config.shortSlots)
            kneeNext -> maxOf(Config.shortSlots, remaining + expiringInTwoDays / Config.ordinarySets -
                Config.smallerSlots - Config.shortSlots)
            else -> count
        }
        return minOf(count, limit)
    }

    private fun suggested(focus: DayFocus, count: Int, prioritize: Boolean, automatic: Boolean): List<DayPick> {
        val projected = volume.toMutableMap()
        val chosen = mutableListOf<Exercise>()
        val picks = mutableMapOf<BodyMuscle, List<String>>()
        val knee = focus == DayFocus.KNEE_AND_BACK
        val available = budget(count, knee)
        val template = turns(focus)
        // On an automatic visit a due priority muscle can borrow a place
        // from another split. An explicit focus keeps its own exercise pool.
        val pool = if (prioritize && automatic) (template + BodyMuscle.entries.filter { it !in legs }).distinct()
            else template.distinct()
        val priorities = pool.filter { statuses[it.ordinal].level in 1..2 }
        val fixed = if (prioritize) pool else placesFor(template, available)
        val cap = Config.maxWeeklyMuscleSets * Config.directHalfSets
        val cost = Config.ordinarySets * Config.directHalfSets
        val help = Config.ordinarySets * Config.helperHalfSets
        fun room() = chosen.size < available && total + (chosen.size + 1) * Config.ordinarySets <= Config.weekSets
        fun planned(m: BodyMuscle) = m in fixed && statuses[m.ordinal].let { it.level > 0 && it.ready && it.blocked == null }
        fun option(m: BodyMuscle): Exercise? {
            val s = statuses[m.ordinal]
            if (!s.ready || s.level == 0) return null
            val group = picks[m].orEmpty()
            if (group.size >= Config.maxPicksPerMuscle) return null
            val load = projected[m] ?: 0
            if (load + cost > cap) return null
            val options = s.exerciseIds.map(byId::getValue).filter { ex ->
                ex.muscle == m && ex !in chosen &&
                    group.all { distinctParts(m, byId.getValue(it), ex) } &&
                    ex.helpers.all { (projected[it] ?: 0) + help <= cap }
            }
            // Prefer a variant only after recovery, eligibility, distinctness and
            // weekly volume checks. Keep the scheduled part and movement order.
            fun preferred(base: Exercise?): Exercise? {
                if (base == null) return null
                val part = s.parts.firstOrNull { it.part in base.parts }?.part ?: return base
                val id = preferredLifts[part] ?: return base
                return options.firstOrNull { it.id == id && part in it.parts &&
                    (m !in bigLifts || it.compound == base.compound) } ?: base
            }
            fun part(p: MusclePart) = options.firstOrNull { p in it.parts && it.id == preferredLifts[p] }
                ?: options.firstOrNull { p in it.parts }
            fun standard(): Exercise? {
                if (m == UPPER_CHEST && group.isNotEmpty()) {
                    if (chosen.any { it.id == "pec_deck_fly" }) return null
                    return options.firstOrNull { !it.compound } ?: options.firstOrNull()
                }
                if (m == CHEST) {
                    // The mid-chest turn can use the supported fly only in place two.
                    if (chosen.size == 1 && UPPER_CHEST in picks &&
                        partAge(MusclePart.CHEST_MID) >= partAge(MusclePart.CHEST_LOWER))
                        options.firstOrNull { it.id == "pec_deck_fly" }?.let { return it }
                    if (chosen.any { it.muscle == UPPER_CHEST && it.compound } &&
                        partAge(MusclePart.CHEST_LOWER) >= partAge(MusclePart.CHEST_MID))
                        part(MusclePart.CHEST_LOWER)?.let { return it }
                    return options.firstOrNull { it.compound } ?: if (UPPER_CHEST in picks) part(MusclePart.CHEST_LOWER) else null
                }
                if (m == FOREARMS) return part(turn)
                if (m == INNER_ARM && planned(BICEPS) && BICEPS !in picks &&
                    (projected[BICEPS] ?: 0) + cost <= cap &&
                    (projected[BICEPS] ?: 0) + cost + help > cap) return null
                if (m == FRONT_DELT && UPPER_CHEST in picks && planned(TRICEPS) &&
                    (projected[TRICEPS] ?: 0) + cost * fixed.count { it == TRICEPS } + help > cap)
                    options.firstOrNull { !it.compound }?.let { return it }
                if (m == TRICEPS || m == INNER_ARM || m == CALVES)
                    return options.maxByOrNull { ex -> ex.parts.filter { it.parent == m }.maxOf(::partAge) }
                if (m == KNEE_QUADS && group.isEmpty()) part(MusclePart.RECTUS_FEMORIS)?.let { return it }
                if (m == REAR_DELT && group.isEmpty())
                    (options.firstOrNull { it.id == "face_pull" } ?: options.firstOrNull { it.id in postureLifts })?.let { return it }
                if (m in bigLifts && group.isEmpty()) {
                    options.firstOrNull { it.compound }?.let { return it }
                    if (m == UPPER_CHEST || m == UPPER_BACK) return null
                }
                return options.firstOrNull()
            }
            return preferred(standard())
        }
        fun add(m: BodyMuscle) {
            val ex = option(m) ?: return
            picks[m] = picks[m].orEmpty() + ex.id
            chosen += ex
            ex.credit(projected, Config.ordinarySets)
        }
        // Even on short days, use a freed opening for a ready press or pull before isolations.
        if (!knee && room()) template.firstOrNull { option(it)?.compound == true }?.let(::add)
        if (prioritize) {
            if (knee) for (m in listOf(QUADS, KNEE_QUADS, HAMSTRINGS)) if (room()) add(m)
            fun missing(m: BodyMuscle) = statuses[m.ordinal].targetHalfSets - (projected[m] ?: 0)
            fun oldest(m: BodyMuscle) = statuses[m.ordinal].parts.filter { it.blocked == null }
                .maxOfOrNull { partAge(it.part) } ?: 0
            while (room()) {
                // Half credit can fill a weekly target without ever working a
                // specific part. Break ties between overdue parts by their age.
                val next = priorities.filter {
                    val due = if (it in picks) it == KNEE_QUADS && missing(it) >= cost / 2
                        else missing(it) > 0 || oldest(it) >= Config.coverageDays
                    due && option(it) != null
                }.minWithOrNull(compareBy<BodyMuscle> { statuses[it.ordinal].level }
                    .thenByDescending { oldest(it).takeIf { age -> age >= Config.coverageDays } ?: 0 }
                    .thenByDescending { missing(it) }
                    .thenByDescending { oldest(it) }) ?: break
                add(next)
            }
            // Rotate spare places, including muscles outside the day's split
            // when recovery leaves no exercise in the template.
            while (room()) {
                val next = pool.filter { it !in picks && option(it) != null }
                    .maxWithOrNull(compareBy<BodyMuscle> { oldest(it) }
                        .thenBy { it in template }.thenBy { missing(it) }) ?: break
                add(next)
            }
        } else {
            val pending = fixed.toMutableList()
            // Settle this spare before choosing the chest turn. A mid-chest fly cannot slide to third.
            if (focus == DayFocus.SHOULDERS_ARMS && available == Config.dayMuscles &&
                pending.any { (it == REAR_DELT || it == INNER_ARM) && option(it) == null } && option(UPPER_CHEST) != null)
                pending.add(1, UPPER_CHEST)
            chosen.firstOrNull()?.muscle?.let { pending.remove(it) }
            for (muscle in pending) if (room()) add(muscle)
        }
        fun deficit(m: BodyMuscle): Double {
            val s = statuses[m.ordinal]
            if (s.level <= 2 && s.parts.any { it.blocked == null && partAge(it.part) >= Config.coverageDays } && m !in picks)
                return Config.needWeights.first().toDouble()
            return (s.targetHalfSets - (projected[m] ?: 0)).toDouble() / s.targetHalfSets * Config.needWeights[s.level - 1]
        }
        while (room()) {
            val spare = pool.filter { m ->
                option(m) != null && (m !in picks || (statuses[m.ordinal].level <= 2 && deficit(m) > 0 &&
                    (projected[m] ?: 0) + cost <= Config.fillSets * Config.directHalfSets))
            }
                .maxWithOrNull(compareBy<BodyMuscle> { deficit(it) }
                    .thenBy { statuses[it.ordinal].daysSince ?: Int.MAX_VALUE }) ?: break
            add(spare)
        }
        return picks.map { DayPick(it.key, it.value) }
    }

    /** A helper option still trains its own primary muscle directly. */
    fun readyForSwap(exercise: Exercise): Boolean {
        val muscle = byId[exercise.id]?.muscle ?: return false
        return statuses[muscle.ordinal].let { it.ready && it.level > 0 && exercise.id in it.exerciseIds }
    }

    /** Reprice the whole day using the candidate's direct muscle and helpers.
     * A mid-lift swap must also leave room for work logged under earlier revisions. */
    fun fitSwap(slots: List<PlannedSlot>, candidate: PlannedSlot, records: List<SetRecord> = emptyList(),
        position: SetPosition? = null): PlannedSlot? {
        if (!readyForSwap(candidate.exercise)) return null
        val work = records.filter { !it.position.isWarmup && it.status == SetStatus.DONE }
        val cap = Config.maxWeeklyMuscleSets * Config.directHalfSets
        val completed = if (position?.slotOrder == candidate.order && !position.isWarmup) position.setIndex else 0
        fun fits(sets: Int, logged: List<SetRecord>): Boolean {
            val counts = volume.toMutableMap()
            var size = total + logged.size
            for (set in logged) (byId[set.exerciseId] ?: return false).credit(counts, 1)
            for (slot in slots) {
                val replacing = slot.order == candidate.order
                val lift = if (replacing) candidate.exercise else slot.exercise
                val planned = if (replacing) sets else slot.plannedSets
                val used = logged.filter { it.position.slotOrder == slot.order && it.position.setIndex in 0 until planned }
                    .map { it.position.setIndex }.distinct().size
                size += planned - used
                (byId[lift.id] ?: return false).credit(counts, planned - used)
            }
            return size <= Config.weekSets && counts.values.all { it <= cap }
        }
        for (n in candidate.plannedSets downTo maxOf(Config.recoverySets, completed + 1)) {
            if (fits(n, emptyList()) && (work.isEmpty() || fits(n, work))) return candidate.copy(plannedSets = n)
        }
        return null
    }

    /** Cards cannot silently shorten another slot. Keep explicit manual selections
     * visible, but only offer alternatives that fit at the displayed set count. */
    fun cards(groups: List<DayMuscle>, slots: List<PlannedSlot>) = groups.map { group ->
        val targets = slots.filter { it.targetMuscle == group.muscle }
        group.copy(suggestions = group.suggestions.filter { item ->
            item.exerciseId in group.picked || targets.isNotEmpty() && targets.all { slot ->
                fitSwap(slots, slot.copy(exercise = byId.getValue(item.exerciseId)))?.plannedSets == slot.plannedSets
            }
        })
    }

    /** Forget disabled choices, including helpers selected under a different muscle. */
    fun enabled(picks: List<DayPick>) = picks.filter { it.muscle !in off }.map { pick ->
        pick.copy(exerciseIds = pick.exerciseIds.filter { byId[it]?.muscle !in off })
    }.filter { it.exerciseIds.isNotEmpty() }

    // Only enrich the rendered selection, not every candidate considered by the day planner.
    fun startingLoads(groups: List<DayMuscle>, profile: StartProfile?, deload: DeloadCause?): List<DayMuscle> {
        if (profile == null) return groups
        return groups.map { group ->
            group.copy(suggestions = group.suggestions.map { item ->
                if (item.exerciseId in Config.repsOnly) item.copy(lastLoadGrams = null)
                else if (deload != null || item.lastLoadGrams != null) item else {
                    val lift = byId.getValue(item.exerciseId)
                    val slot = daySlot(0, group.muscle, lift, filters, Reason(ReasonCode.PLANNED))
                    val first = progressionTarget(slot, 0, null, history, requireNotNull(filters.equipment(lift)), now,
                        filters.health.allowClustersAndLoadIncrease, filters.inputs.pain[lift.id], zone = zone, start = profile)
                    item.copy(startLoadGrams = first?.takeIf { it.reason.code == ReasonCode.START_ESTIMATE }?.loadGrams)
                }
            })
        }
    }

    /** Other stale picks reject the entire request. An explicit empty list stays empty. */
    fun select(variant: SessionVariant, picks: List<DayPick>?, focus: DayFocus? = null,
        capacity: Int? = null): DaySelection? {
        if (filters.health.gate != TrainingGate.Open) return null
        val short = variant == SessionVariant.SHORT
        val count = if (short || daysInRow >= Config.restAfter) Config.shortSlots else capacity ?: Config.visitLifts
        val order = rotation()
        val requested = focus?.takeUnless { it == DayFocus.CUSTOM }
        val candidates = if (requested != null) listOf(requested) else buildList {
            if (kneeDue && !short) add(DayFocus.KNEE_AND_BACK)
            if (trainedDays.size <= Config.sparseVisits) add(DayFocus.FULL_UPPER)
            addAll(order)
            add(DayFocus.FULL_UPPER)
        }.distinct()
        var focusOfDay = if (picks == null && requested != null) requested else DayFocus.CUSTOM
        val chosen = picks?.let(::enabled) ?: candidates.firstNotNullOfOrNull { type ->
            val proposed = suggested(type, if (type == DayFocus.KNEE_AND_BACK) maxOf(count, Config.smallerSlots) else count,
                prioritize = capacity == null && !short && daysInRow < Config.restAfter, automatic = requested == null)
            if (type == DayFocus.KNEE_AND_BACK &&
                proposed.filter { it.muscle in legs }.sumOf { it.exerciseIds.size } < Config.kneeExercises) return@firstNotNullOfOrNull null
            if (proposed.isEmpty() && type != focus) return@firstNotNullOfOrNull null
            focusOfDay = type
            proposed
        }.orEmpty()
        val picked = chosen.associate { it.muscle to it.exerciseIds }
        val ids = chosen.flatMap { it.exerciseIds }
        if (picked.size != chosen.size || ids.size > Config.maxDayExercises || ids.size != ids.distinct().size ||
            ids.size * Config.ordinarySets > Config.maxDaySets) return null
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
                if (!readyForSwap(ex)) continue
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
            when {
                knee && it in legs -> legOrder.indexOf(it) - legOrder.size
                picks != null && it.phase() in 1..2 && byMuscle.getValue(it).any { lift -> lift.second.compound } -> 1
                picks != null && it.phase() in 1..2 -> 2
                else -> it.phase()
            }
        }.thenBy { if (it == UPPER_CHEST) 0 else 1 }
            .thenByDescending { byMuscle.getValue(it).any { lift -> lift.second.compound } })
            .flatMap { m -> byMuscle.getValue(m).sortedByDescending { it.second.compound } }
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
            else -> DayAdvice.NONE
        }
        return DaySelection(ordered, slots, followUps, advice, focusOfDay)
    }
}
