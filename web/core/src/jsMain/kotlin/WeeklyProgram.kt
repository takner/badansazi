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
) {
    val key get() = day * 10 + place
    val choices get() = (ids + fill).filterNot { it.startsWith("!") }.distinct()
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

@Serializable
internal data class ProgramCard(
    val key: Int, val fa: String, val en: String, val sets: Int, val low: Int, val high: Int,
    val seconds: Int, val slowSeconds: Int, val perSide: Boolean, val choices: List<String>,
    val selected: String?, val last: LastWork?, val recoveryDays: Int, val atLimit: Boolean,
)

@Serializable
internal data class ProgramView(val day: Int, val intro: Boolean, val cards: List<ProgramCard>,
    val additions: List<DayPick>, val timed: String?)

internal data class ProgramDay(val view: ProgramView, val selection: DaySelection, val extra: Extra?)

// Edits are a draft for this local date only. Only a started session persists its places.
internal class ProgramDraft(val date: LocalDate, val day: Int) {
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
    private val first = visits.minOfOrNull { it.startedAt.atZone(clock.zone).toLocalDate() }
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

    private fun last(place: Place): LastWork? {
        if (place.seconds == 0) return previous.values.firstOrNull { it.exerciseId in place.choices }
        val (at, block) = lastTimed.firstOrNull { it.second.moveId in place.choices } ?: return null
        return LastWork(block.moveId, at.atZone(clock.zone).toLocalDate().toString(), block.loadGrams ?: 0, 0)
    }

    private fun allowed(place: Place): List<String> = place.choices.filter { id ->
        if (id in timedIds) return@filter allowedTimed(id, inputs, store, speedEnabled, rows, cycle.active != null)
        val e = byId[id] ?: return@filter false
        e.parts.any { it in place.parts } && filters.exclude(e) == null
    }

    private fun visible(options: List<String>, selected: String?): List<String> {
        if (selected == null || options.indexOf(selected) < Config.programChoices) return options.take(Config.programChoices)
        return options.take(Config.programChoices - 1) + selected
    }

    private fun preferred(place: Place, options: List<String>): String? {
        last(place)?.exerciseId?.takeIf { it in options }?.let { return it }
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
        val current = draft?.takeIf { it.date == date }
        val day = current?.day ?: scheduled
        val edits = current?.edits.orEmpty()
        val slots = mutableListOf<PlannedSlot>()
        val groups = mutableListOf<DayMuscle>()
        var block: Extra? = null
        val counts = today.statuses.associate { it.muscle to it.weekHalfSets }.toMutableMap()
        var total = today.weekWorkSets
        fun fits(id: String, sets: Int): Boolean {
            val e = byId[id] ?: return id == BIKE || id == EASY
            if (slots.any { it.exercise.id == id } || total + sets > Config.weekSets) return false
            val projected = counts.toMutableMap()
            e.credit(projected, sets)
            return projected.values.all { it <= Config.maxWeeklyMuscleSets * Config.directHalfSets }
        }
        fun add(id: String, sets: Int, key: Int, options: List<String>, place: Place?) {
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
            val muscle = requireNotNull(lift.muscle)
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
        val cards = places.map { p ->
            val eligible = candidates.getValue(p.key)
            val sets = if (p.seconds > 0) p.sets else dose(p.sets)
            val options = if (p.day == day) eligible.filter { fits(it, sets) } else eligible
            val wanted = when {
                p.day != day || p.key !in edits -> preferred(p, options)
                edits[p.key] == null -> null
                else -> edits[p.key]?.takeIf { it in options } ?: preferred(p, options)
            }
            val visible = visible(options, wanted)
            if (p.day == day && wanted != null) add(wanted, sets, p.key, visible, p)
            val muscle = byId[wanted]?.muscle ?: p.parts.firstOrNull()?.parent
            ProgramCard(p.key, p.fa, p.en, sets, p.low, p.high, p.seconds, p.slowSeconds, p.perSide,
                visible, wanted, last(p), muscle?.let { today.statuses[it.ordinal].readyInDays } ?: 0,
                eligible.isNotEmpty() && options.isEmpty())
        }
        val additions = current?.additions.orEmpty().filter { pick ->
            val id = pick.exerciseIds.singleOrNull() ?: return@filter false
            val e = byId[id] ?: return@filter false
            val sets = dose(Config.ordinarySets)
            if (id in timedIds || e.muscle != pick.muscle || filters.exclude(e) != null ||
                slots.size >= Config.maxDayExercises || slots.sumOf { it.plannedSets } + sets > Config.maxDaySets ||
                !fits(id, sets)) return@filter false
            add(id, sets, day * 10, listOf(id), null)
            true
        }
        // A different choice must leave all other places, additions and the carry intact.
        val checked = cards.map { card ->
            if (card.key / 10 != day) return@map card
            val selected = byId[card.selected]
            val options = candidates.getValue(card.key).filter { id ->
                val exercise = byId[id] ?: return@filter true
                if (slots.any { it.programKey != card.key && it.exercise.id == id }) return@filter false
                if (selected == null && total + card.sets > Config.weekSets) return@filter false
                val projected = counts.toMutableMap()
                selected?.credit(projected, -card.sets)
                exercise.credit(projected, card.sets)
                projected.values.all { it <= Config.maxWeeklyMuscleSets * Config.directHalfSets }
            }
            card.copy(choices = visible(options, card.selected), atLimit = options.isEmpty() && candidates.getValue(card.key).isNotEmpty())
        }
        val followUps = store.data.exercises.mapIndexedNotNull { i, e ->
            when (inputs.pain[e.id]?.status) {
                PainStatus.NEEDS_CHECK -> PainFollowUp(i, e.id, PainFollowUpKind.ASK_IF_STILL_IN_PAIN)
                PainStatus.SUSPENDED -> PainFollowUp(i, e.id, PainFollowUpKind.DISCUSS_REPEATED_PAIN_WITH_CLINICIAN)
                else -> null
            }
        }
        return ProgramDay(ProgramView(day, intro, checked, additions, block?.moveId),
            DaySelection(groups, slots, followUps,
                if (today.daysInRow >= Config.restAfter) DayAdvice.REST_ADVISED else DayAdvice.NONE,
                DayFocus.CUSTOM), block)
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
