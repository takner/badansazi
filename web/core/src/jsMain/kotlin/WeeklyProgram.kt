package tech.levian.body.data

import java.time.*
import kotlinx.serialization.Serializable
import tech.levian.body.engine.*
import tech.levian.body.model.*
import tech.levian.body.engine.EngineConfig as Config
import org.json.JSONArray

@Serializable
internal data class Place(
    val day: Int, val place: Int, val parts: List<MusclePart>, val fa: String, val en: String,
    val sets: Int, val low: Int, val high: Int, val seconds: Int, val slowSeconds: Int, val perSide: Boolean,
    val ids: List<String>, val fill: List<String>,
    val other: List<String> = emptyList(),
) {
    val key get() = day * 10 + place

    // Parts can share a program choice without changing their actual volume accounts.
    // An exercise appearing on two unrelated lists (e.g. row and lat) is not enough.
    val family get() = when (val part = parts.firstOrNull()) {
        MusclePart.BICEPS_SHORT -> MusclePart.BICEPS
        MusclePart.VASTUS_MEDIALIS -> MusclePart.QUADS
        MusclePart.SOLEUS -> MusclePart.GASTROCNEMIUS
        else -> part
    }

    // Keep the source order within each tier. A named alternative on a different
    // part comes after the exact catalog fill and before the remaining alternatives.
    val choices get() = ((ids + fill).filterNot { it.startsWith("!") || it in other } +
        ids.filter { it in other } + other).distinct()
}

internal val places by lazy { resources.getValue("places").unpack<List<Place>>() }
internal val programLifts by lazy {
    val rows = JSONArray(resources.getValue("lifts"))
    List(rows.length()) { TrainingData.exercise(rows.getJSONObject(it), false) }
}
internal fun timedWork(store: GymStore): List<Pair<Instant, String>> =
    store.dao.extras().filter { it.slot.endsWith("-carry") }.flatMap { row ->
        val extra = row.detail.unpack<Extra>()
        if (extra.moveId !in carries || extra.state == ExtraState.SKIPPED) emptyList()
        else List(extra.sets) { Instant.parse(row.at) to extra.moveId }
    }

internal fun TrainingData.withProgram(): TrainingData {
    val sources = JSONArray(resources.getValue("sources"))
    val files = programLifts.flatMap { listOf("${it.id}.webp", "${it.id}.poster.webp") }.toSet()
    return copy(exercises = exercises + programLifts, media = media + BundledMedia.index(sources, files))
}

@Serializable
internal data class LastWork(val exerciseId: String, val date: String, val grams: Int, val reps: Int)

// A record belongs to the latest closed execution, even if a heavier one exists further back.
internal fun lastWork(closed: List<SessionSummary>, zone: ZoneId): Map<String, LastWork> = buildMap {
    for (visit in closed.sortedByDescending { it.endedAt }) {
        val sets = visit.records.filter { it.status == SetStatus.DONE && !it.position.isWarmup && it.loadGrams != null }
        for ((id, records) in sets.sortedByDescending { it.loggedAt }.groupBy { it.exerciseId }) {
            if (id in this) continue
            val best = records.maxWith(compareBy<SetRecord> { it.loadGrams }.thenBy { it.reps.sum() })
            put(id, LastWork(id, best.loggedAt.atZone(zone).toLocalDate().toString(),
                requireNotNull(best.loadGrams), best.reps.sum()))
        }
    }
}

internal enum class EmptyReason { DUPLICATE_EXERCISE, SET_LIMIT, DAY_FULL }

@Serializable
internal data class ProgramCard(
    val key: Int, val fa: String, val en: String, val sets: Int, val low: Int, val high: Int,
    val seconds: Int, val slowSeconds: Int, val perSide: Boolean, val choices: List<String>,
    val other: List<String>, val selected: String?, val last: LastWork?, val recoveryDays: Int,
    val emptyReason: EmptyReason? = null,
    val disabledMuscle: BodyMuscle? = null,
)

@Serializable
internal data class ProgramView(val day: Int, val weekdays: List<String>, val intro: Boolean, val cards: List<ProgramCard>,
    val additions: List<DayPick>, val timed: String?)

internal enum class AdditionFailure {
    EXERCISE_UNAVAILABLE, DUPLICATE_EXERCISE, DAY_EXERCISE_LIMIT, DAY_SET_LIMIT, WEEK_SET_LIMIT, MUSCLE_SET_LIMIT
}

internal data class ProgramDay(val view: ProgramView, val selection: DaySelection, val extra: Extra?,
    val additionFailure: AdditionFailure?, val blocked: Map<Pair<Int, String>, AdditionFailure>)

// Edits are a draft for this local date only. Only a started session persists its places.
@Serializable
internal class ProgramDraft(val date: String, val day: Int) {
    var filled: Map<Int, String>? = null
    val edits = mutableMapOf<Int, String?>()
    var additions = emptyList<DayPick>()
}

internal val carries by lazy { places.single { it.seconds > 0 && it.perSide }.choices.toSet() }
internal const val BIKE = "bike_intervals"
internal const val EASY = "bike_easy"
internal val timedIds by lazy { carries + setOf(BIKE, EASY) }

internal class WeeklyProgram(
    private val store: GymStore, private val inputs: PlanInputs, private val today: MuscleDay,
    private val closed: List<SessionSummary>, private val previous: Map<String, LastWork>,
    private val rows: List<ExtraRow>, private val speedEnabled: Boolean,
) {
    private val clock = store.clock
    private val date = LocalDate.now(clock)
    private val prefs = store.visitPreferences()
    private val byId = store.data.exercises.associateBy { it.id }
    private val filters = Filters(inputs, store.data.healthRules.assess(inputs.screening))
    private val visits = closed.filter { it.doneWorkSets > 0 && it.plannedSlots.firstOrNull()?.programKey != null }
    private val visitOrder = compareBy<SessionSummary> { it.startedAt }.thenBy { it.id }
    private val firstVisit = visits.minWithOrNull(visitOrder)
    private val first = firstVisit?.startedAt?.atZone(clock.zone)?.toLocalDate()
    private val intro = first == null || date.toEpochDay() - first.toEpochDay() < Config.programIntroDays
    private val cycle = store.deload()
    private val used = visits.sortedBy { it.endedAt }.map { requireNotNull(it.plannedSlots.first().programKey) / 10 }
    val scheduled: Int = prefs.freeDay?.let {
        // On the free day show day one as an optional visit.
        (date.dayOfWeek.ordinal - it.ordinal).mod(7).coerceAtLeast(1)
    } ?: run {
        val done = mutableSetOf<Int>()
        for (day in used) {
            done += day
            if (done.size == 6) done.clear()
        }
        (1..6).first { it !in done }
    }

    private val finished = closed.map { it.id }.toSet()
    private val lastTimed = rows.filter { it.sessionId in finished }
        .mapNotNull { row ->
            val extra = row.detail.unpack<Extra>()
            if (extra.state != ExtraState.DONE || extra.moveId !in timedIds) null
            else Instant.parse(row.at) to extra
        }.sortedByDescending { it.first }

    // Read the actual exercise from the log, since the plan may contain a later
    // swap. A second place on the same day has its own choice (hip/knee, press/fly).
    private val byKey = places.associateBy { it.key }
    // Automatic visits and additional muscles have no fixed place. Only work
    // since the first program visit participates in selection.
    private val programWork = closed.filter { firstVisit != null && visitOrder.compare(it, firstVisit) >= 0 }
        .sortedByDescending { it.endedAt }.map { visit ->
            val sources = visit.plannedSlots.associate { it.order to byKey[it.programKey] }
            visit.records.filter { it.status == SetStatus.DONE && !it.position.isWarmup }
                .sortedWith(compareByDescending<SetRecord> { it.loggedAt }.thenByDescending { it.id })
                .map { set -> sources[set.position.slotOrder] to set.exerciseId }
        }

    private val programChoices = places.associate { place ->
        val choices = place.choices.toSet()
        val last = programWork.firstNotNullOfOrNull { work ->
            work.firstOrNull { (source, id) ->
                (source == null || source.key == place.key || source.day != place.day && source.family == place.family) &&
                    id in choices
            }?.second
        }
        place.key to last
    }

    private fun last(place: Place): LastWork? {
        if (place.seconds == 0) return previous[programChoices[place.key]]
            ?: previous.values.firstOrNull { it.exerciseId in place.choices }
        val (at, block) = lastTimed.firstOrNull { it.second.moveId in place.choices } ?: return null
        return LastWork(block.moveId, at.atZone(clock.zone).toLocalDate().toString(), block.loadGrams ?: 0, 0)
    }

    private fun allowed(place: Place, policy: Filters = filters): List<String> = place.choices.filter { id ->
        val inputs = policy.inputs
        if (id in timedIds) return@filter allowedTimed(id, inputs, store, speedEnabled, rows, cycle.active != null)
        val e = byId[id] ?: return@filter false
        if (place.parts.all { it.parent in inputs.disabledMuscles }) return@filter false
        (id in place.other || e.parts.any { it in place.parts }) && policy.exclude(e) == null
    }

    private fun visible(options: List<String>, selected: String?, last: LastWork?): List<String> {
        val pinned = setOfNotNull(selected, last?.exerciseId).intersect(options.toSet())
        val remaining = options.filterNot { it in pinned }.take(Config.programChoices - pinned.size)
        return options.filter { it in pinned || it in remaining }
    }

    private fun preferred(place: Place, options: List<String>): String? {
        val choice = if (place.seconds > 0) last(place)?.exerciseId else programChoices[place.key]
        choice?.takeIf { it in options }?.let { return it }
        for (part in place.parts) {
            prefs.preferredLifts[part]?.takeIf { it in options }?.let { return it }
            for (tool in Config.preferredEquipmentByPart[part].orEmpty()) {
                options.firstOrNull { id -> byId[id]?.let { it.equipmentType == tool.type &&
                    (tool.compound == null || tool.compound == it.compound) } == true }?.let { return it }
            }
        }
        return options.firstOrNull()
    }

    fun plan(draft: ProgramDraft?): ProgramDay? {
        if (filters.health.gate != TrainingGate.Open) return null
        val current = draft?.takeIf { it.date == date.toString() }
        val day = current?.day ?: scheduled
        val edits = current?.edits.orEmpty()
        val slots = mutableListOf<PlannedSlot>()
        val groups = mutableListOf<DayMuscle>()
        var block: Extra? = null
        val counts = today.statuses.associate { it.muscle to it.weekHalfSets }.toMutableMap()
        var total = today.weekWorkSets
        fun dayLimit(sets: Int): AdditionFailure? = when {
            slots.size >= Config.maxDayExercises -> AdditionFailure.DAY_EXERCISE_LIMIT
            slots.sumOf { it.plannedSets } + sets > Config.maxDaySets -> AdditionFailure.DAY_SET_LIMIT
            else -> null
        }
        fun limit(id: String, sets: Int, replacing: ProgramCard? = null, omitExtras: Boolean = false): AdditionFailure? {
            val e = byId[id] ?: return if (id == BIKE || id == EASY) null else AdditionFailure.EXERCISE_UNAVAILABLE
            if (slots.any { it.exercise.id == id && it.programKey != replacing?.key }) return AdditionFailure.DUPLICATE_EXERCISE
            val selected = byId[replacing?.selected]
            val omitted = if (omitExtras) slots.filter { it.programKey == day * 10 } else emptyList()
            if (selected == null && total + sets - omitted.sumOf { it.plannedSets } > Config.weekSets)
                return AdditionFailure.WEEK_SET_LIMIT
            val projected = counts.toMutableMap()
            omitted.forEach { it.exercise.credit(projected, -it.plannedSets) }
            selected?.credit(projected, -sets)
            e.credit(projected, sets)
            return if (projected.values.any { it > Config.maxWeeklyMuscleSets * Config.directHalfSets })
                AdditionFailure.MUSCLE_SET_LIMIT else null
        }
        fun add(id: String, sets: Int, key: Int, options: List<String>, place: Place?, target: BodyMuscle? = null) {
            val e = byId[id]
            if (e != null) {
                e.credit(counts, sets)
                total += sets
            }
            if (place != null && place.seconds > 0) {
                block = Extra(id, ExtraKind.SPEED, id, if (id == EASY) 1 else sets,
                    seconds = if (id == EASY) Config.easyBikeSeconds else place.seconds,
                    perSide = place.perSide, restSeconds = if (id == BIKE) place.slowSeconds else null)
                return
            }
            val lift = requireNotNull(e)
            val muscle = target ?: requireNotNull(lift.muscle)
            val status = today.statuses[muscle.ordinal]
            val prescription = if (place == null) lift.forMuscleDay() else lift.copy(repMin = place.low, repMax = place.high)
            slots += PlannedSlot(slots.size, prescription, requireNotNull(filters.equipment(lift)).id, sets,
                null, Config.workRestSeconds(null), null, Reason(ReasonCode.PLANNED), muscle, key)
            groups += DayMuscle(muscle, status.level, status.daysSince, options.map { option ->
                Suggestion(option, false, previous[option]?.grams, byId.getValue(option).parts)
            }, listOf(id), DayWhy.SMALL_AFTER_BIG)
        }
        fun dose(n: Int): Int {
            val count = if (intro) minOf(n, Config.programIntroSets) else n
            return if (cycle.active != null) deloadSets(count) else count
        }
        val candidates = places.associate { it.key to allowed(it) }
        val allocated = mutableMapOf<Int, MutableSet<String>>()
        val filled = current?.filled
        // A fallback in an earlier place cannot take a later place's actual choice.
        val reservations = places.associate { p ->
            val requested = when {
                p.key in filled.orEmpty() -> filled?.get(p.key)
                p.day == day && p.key in edits -> edits[p.key]
                else -> programChoices[p.key]
            }
            p.key to requested?.takeIf { it in candidates.getValue(p.key) }
        }
        // Reserve the already filled places and the owner's additions before trying a
        // newly eligible place. A fresh request still has to fit the existing plan.
        val pending = places.filter { it.day == day && filled != null && filled[it.key] !in candidates.getValue(it.key) }
        fun card(p: Place, pendingFill: Boolean = false): ProgramCard {
            val eligible = candidates.getValue(p.key)
            val sets = if (p.seconds > 0) p.sets else dose(p.sets)
            val taken = allocated.getOrPut(p.day) { mutableSetOf() }
            val options = eligible.filter { id ->
                id !in taken && (pendingFill || p.day != day || limit(id, sets) == null) &&
                    (reservations[p.key] == id || reservations.none { (key, value) ->
                        key / 10 == p.day && key > p.key && value == id
                    })
            }
            val choice = when {
                p.day == day && filled?.get(p.key) in options -> filled?.get(p.key)
                p.day != day || p.key !in edits -> preferred(p, options)
                edits[p.key] == null -> null
                else -> edits[p.key]?.takeIf { it in options } ?: preferred(p, options)
            }
            val wanted = choice?.takeUnless { pendingFill &&
                (limit(it, sets) != null || p.seconds == 0 && dayLimit(sets) != null) }
            if (wanted != null) taken += wanted
            val last = last(p)
            val visible = visible(options, wanted, last)
            if (p.day == day && wanted != null) add(wanted, sets, p.key, visible, p)
            val muscle = byId[wanted]?.muscle ?: p.parts.firstOrNull()?.parent
            return ProgramCard(p.key, p.fa, p.en, sets, p.low, p.high, p.seconds, p.slowSeconds, p.perSide,
                visible, p.other, wanted, last, muscle?.let { today.statuses[it.ordinal].readyInDays } ?: 0)
        }
        val cards = places.filterNot { it in pending }.map { card(it) }.toMutableList()
        var failure: AdditionFailure? = null
        val additions = current?.additions.orEmpty().filter { pick ->
            val id = pick.exerciseIds.singleOrNull()
            val status = today.statuses[pick.muscle.ordinal]
            val sets = dose(Config.ordinarySets)
            // Use the same direct and helper options as the muscle sheet. Credit
            // belongs to the exercise, while the selected muscle owns the card.
            val issue = when {
                id == null || status.level == 0 || id !in status.exerciseIds || id in timedIds ->
                    AdditionFailure.EXERCISE_UNAVAILABLE
                else -> dayLimit(sets) ?: limit(id, sets)
            }
            if (issue != null) {
                if (failure == null) failure = issue
                return@filter false
            }
            add(requireNotNull(id), sets, day * 10, listOf(id), null, pick.muscle)
            true
        }
        pending.forEach { cards += card(it, pendingFill = true) }
        // Restore program order, keeping additions (place zero) in the owner's order.
        val order = slots.indices.sortedBy { slots[it].programKey?.takeUnless { key -> key == day * 10 } ?: Int.MAX_VALUE }
        // A different choice must leave all other places, additions and the carry intact.
        val blocked = mutableMapOf<Pair<Int, String>, AdditionFailure>()
        val checked = cards.sortedBy { it.key }.map { card ->
            val taken = allocated[card.key / 10].orEmpty()
            fun issue(id: String): AdditionFailure? {
                if (card.key / 10 != day) return if (id == card.selected || id !in taken) null
                    else AdditionFailure.DUPLICATE_EXERCISE
                return limit(id, card.sets, card)
                    ?: if (card.selected == null && card.seconds == 0) dayLimit(card.sets) else null
            }
            // A blocked choice can still be shown if removing additions would let it fit.
            // The exact failure above is enforced again before accepting a tap.
            fun visibleChoice(id: String, reason: AdditionFailure?) = reason == null ||
                (card.selected == null && additions.isNotEmpty() && reason != AdditionFailure.DUPLICATE_EXERCISE &&
                    limit(id, card.sets, omitExtras = true) == null)
            val eligible = candidates.getValue(card.key)
            val options = eligible.filter { id ->
                val reason = issue(id)
                if (reason != null) blocked[card.key to id] = reason
                visibleChoice(id, reason)
            }
            // Only offer a switch when changing that one level would restore a real choice.
            val disabled = if (eligible.isNotEmpty()) null else {
                val place = byKey.getValue(card.key)
                place.parts.map { it.parent }.firstOrNull { muscle ->
                    muscle in inputs.disabledMuscles && allowed(place, Filters(
                        inputs.copy(disabledMuscles = inputs.disabledMuscles - muscle), filters.health
                    )).any { visibleChoice(it, issue(it)) }
                }
            }
            val failures = eligible.mapNotNull { blocked[card.key to it] }
            val reason = when {
                card.selected != null || eligible.isEmpty() || failures.size < eligible.size -> null
                failures.all { it == AdditionFailure.DUPLICATE_EXERCISE } -> EmptyReason.DUPLICATE_EXERCISE
                failures.any { it == AdditionFailure.DAY_EXERCISE_LIMIT || it == AdditionFailure.DAY_SET_LIMIT } ->
                    EmptyReason.DAY_FULL
                else -> EmptyReason.SET_LIMIT
            }
            card.copy(choices = visible(options, card.selected, card.last), disabledMuscle = disabled, emptyReason = reason)
        }
        val followUps = store.data.exercises.mapIndexedNotNull { i, e ->
            when (inputs.pain[e.id]?.status) {
                PainStatus.NEEDS_CHECK -> PainFollowUp(i, e.id, PainFollowUpKind.ASK_IF_STILL_IN_PAIN)
                PainStatus.SUSPENDED -> PainFollowUp(i, e.id, PainFollowUpKind.DISCUSS_REPEATED_PAIN_WITH_CLINICIAN)
                else -> null
            }
        }
        val weekdays = prefs.freeDay?.let { free ->
            (1..6).map { DayOfWeek.values()[(free.ordinal + it) % 7].name }
        }.orEmpty()
        return ProgramDay(ProgramView(day, weekdays, intro, checked, additions, block?.moveId),
            DaySelection(order.map { groups[it] }, order.mapIndexed { index, i -> slots[i].copy(order = index) }, followUps,
                if (today.daysInRow >= Config.restAfter) DayAdvice.REST_ADVISED else DayAdvice.NONE,
                DayFocus.CUSTOM), block, failure, blocked)
    }
}

internal fun allowedTimed(id: String, inputs: PlanInputs, store: GymStore, speed: Boolean,
    rows: List<ExtraRow>, deload: Boolean): Boolean {
    val health = store.data.healthRules.assess(inputs.screening)
    if (health.gate != TrainingGate.Open || inputs.screening.answers.currentPain != HealthAnswer.NO) return false
    val filters = Filters(if (id in carries) inputs.copy(excludedLifts = inputs.excludedLifts - id) else inputs, health)
    if (id in carries) return filters.exclude(store.data.exercises.single { it.id == id }) == null
    if (filters.exclude(id, setOf(BioTag.DEEP_KNEE), setOf("bike")) != null) return false
    if (id == EASY) return true
    if (id != BIKE || !speed || deload || !health.allowClustersAndLoadIncrease || BioTag.HIGH_BRACING in health.forbidden)
        return false
    val today = LocalDate.now(store.clock).toEpochDay()
    val recent = rows.filter { it.sessionId != 0L }.mapNotNull { row ->
        val extra = row.detail.unpack<Extra>()
        if (extra.kind == ExtraKind.SPEED && extra.moveId !in carries && extra.moveId != EASY && extra.state == ExtraState.DONE)
            today - Instant.parse(row.at).atZone(store.clock.zone).toLocalDate().toEpochDay() else null
    }.filter { it < Config.volumeDays }
    return recent.none { it < Config.speedGap } && recent.distinct().size < Config.speedFrequency
}
