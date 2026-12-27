@file:OptIn(ExperimentalJsExport::class)

package tech.levian.body.data

import android.content.Context
import java.time.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.*
import tech.levian.body.model.*
import tech.levian.body.engine.*
import tech.levian.body.ui.format.*

@JsExport
fun loadEntry(loadType: String, count: Int, mode: String, grams: Int, fromDisplay: Boolean, equipment: dynamic): dynamic {
    val type = LoadType.valueOf(loadType)
    val pref = DumbbellEntryMode.valueOf(mode)
    fun show(value: Int) = displayGramsForMode(value, type, count, pref)
    val stored = if (fromDisplay) storageGramsFromDisplay(grams, type, count, pref) else grams
    val gear = if (equipment != null) decode<Equipment>(equipment) else null
    val assistance = gear?.type == ASSISTED_STATION
    val high = if (assistance) stored !in requireNotNull(gear).minGrams..0
        else gear != null && gear.maxGrams > 0 && stored > gear.maxGrams
    val nearest = if (gear == null || gear.stepGrams <= 0 || high) null else
        listOfNotNull(roundDown(gear, stored.toLong()), if (assistance) null else nextUp(gear, stored))
            .minByOrNull { kotlin.math.abs(it.toLong() - stored) }?.takeUnless { it == stored }
    return json("display" to show(stored), "stored" to stored, "high" to high, "nearest" to nearest?.let(::show))
}

private inline fun <reified T> T.wire(): dynamic = JSON.parse<dynamic>(pack())
private inline fun <reified T> decode(value: dynamic): T = JSON.stringify(value).unpack()
private fun String.tag() = json("type" to this)
// Pain is an event, never an effort rating or an RIR estimate. Match it to
// the original set for display without destroying the completed work.
private fun PainEvent.matches(set: SetRecord): Boolean =
    if (correctedSetId != null) correctedSetId == set.id else position == set.position

private fun showPain(view: dynamic, records: List<SetRecord>, events: List<PainEvent>, pending: List<PainRow>) {
    if (events.isEmpty()) return
    events.forEachIndexed { index, event ->
        event.correctedSetId?.let { id ->
            view.painEvents[index].correctedSetId = id.toDouble()
            if (pending.any { it.id == -id }) view.painEvents[index].pending = true
        }
    }
    records.forEachIndexed { index, set ->
        if (set.status == SetStatus.DONE && events.any { it.matches(set) }) {
            view.records[index].correctedRating = "PAIN"
            view.records[index].rating = null
            view.records[index].estimatedRir = null
        }
    }
}

private fun SessionSummary.summary(rows: List<ExtraRow>, pending: List<PainRow>): dynamic {
    val result = wire()
    showPain(result, records, painEvents, pending)
    result.extras = rows.map { it.detail.unpack<Extra>() }.wire()
    result.doneWorkSets = doneWorkSets
    result.workReps = workReps
    result.skippedPainSets = skippedPainSets
    return result
}

internal val training by lazy { TrainingData.load(Context().assets).withProgram() }

private class Browser(val db: GymDatabase, val clock: Clock, planningTime: () -> Instant) {
    private val programIds = programLifts.map { it.id }.toSet()
    val store = GymStore(db, training, clock, flexibleVisits = true, closedCache = mutableMapOf(),
        planningTime = planningTime, programOnly = programIds,
        programDefaults = { it.visitPreferences().programDefaults },
        fixedProgram = { s ->
            val current = s.dao.cursor()?.let { s.dao.workout(it.sessionId).plan.unpack<SessionPreview>() }
            if (current != null) current.slots.firstOrNull()?.programKey != null else !s.visitPreferences().automatic
        }, timedOnly = carries, timedWork = ::timedWork,
        placeChoices = { key -> places.firstOrNull { it.key == key }?.choices })
    val gym = GymRepositories(store)
    private val machines = machineGear(Context(), training)

    private fun missing(saved: List<Equipment>) = machines.filter { item -> saved.none { it.type == item.type } }

    private fun validateStep(item: Equipment, original: Equipment) {
        if (original.stepGrams == item.stepGrams) return
        require(original.stepGrams > 0 && item.stepGrams > 0 &&
            item.stepGrams.toLong() <= item.maxGrams.toLong() - item.minGrams && item.validMachineRange())
    }

    private fun validateEquipment(items: List<Equipment>, firstSetup: Boolean) {
        val saved = store.gear()
        val defaults = defaultGear(Context(), training) + machines
        for (item in items) {
            val original = saved.find { it.id == item.id } ?: defaults.find { it.type == item.type }
            if (original != null) validateStep(item, original)
            if (machines.none { it.type == item.type }) continue
            require(firstSetup || saved.any { it.id == item.id && it.type == item.type })
            require(item.validMachineRange())
        }
    }

    private suspend fun confirmMachines(items: List<Equipment>, existing: List<Equipment>, mode: DumbbellEntryMode?) {
        store.transaction {
            require(store.onboarding().gym != null)
            val saved = store.gear()
            val expected = missing(saved)
            require(expected.isNotEmpty() && items.size == expected.size)
            require(existing.distinctBy { it.id }.size == existing.size)
            for (item in existing) {
                validateStep(item, saved.single { it.id == item.id && it.type == item.type })
                require(item.validMachineRange())
                store.dao.put(EquipmentRow(item.id, item.pack()))
            }
            for (item in expected) {
                val choice = items.single { it.type == item.type }
                require(saved.none { it.id == choice.id } && choice.validMachineRange())
                validateStep(choice, item)
                require(choice == item.copy(available = choice.available, stepGrams = choice.stepGrams))
                store.dao.put(EquipmentRow(choice.id, choice.pack()))
            }
            if (mode != null) store.dao.put(store.profile().copy(dumbbellMode = mode))
        }
        gym.refreshGear()
    }

    private var draft: ProgramDraft? = null
    fun clearDraft() { draft = null }
    fun saveDraft() = draft?.takeIf { it.additions.isNotEmpty() }?.pack()
    fun restoreDraft(value: String) {
        draft = runCatching { value.unpack<ProgramDraft>() }.getOrNull()?.takeIf {
            it.date == LocalDate.now(clock).toString() && it.day in 1..6
        }
    }
    private fun program(inputs: PlanInputs, closed: List<SessionSummary>, today: MuscleDay,
        rows: List<ExtraRow>, previous: Map<String, LastWork> = lastWork(closed, clock.zone)) =
        WeeklyProgram(store, inputs, today, closed, previous, rows, ExtraKind.SPEED !in disabled(rows))

    private var variant: SessionVariant? = null
    private var focus: DayFocus? = null
    private var picks: List<DayPick>? = null

    private fun decision(inputs: PlanInputs, closed: List<SessionSummary>) =
        MuscleDay(training.exercises, training.healthRules, inputs, closed,
            store.levels(), clock.instant(), clock.zone,
            store.visitPreferences().preferredLifts)

    private fun preview(variant: SessionVariant, inputs: PlanInputs, selected: DaySelection): SessionPreview {
        val cycle = store.deload()
        val slots = selected.slots.map { store.adjusted(it, cycle.active) }
        val plan = SessionPreview(SessionType.MUSCLE_DAY, variant, slots, emptyList(),
            training.healthRules.assess(inputs.screening).notices,
            0..0,
            painFollowUps = selected.followUps, deload = cycle.active, deloadOffer = cycle.offer)
        return plan.copy(warmup = store.warmup(plan, inputs))
    }

    private fun buildCatalog(all: Boolean): dynamic {
        val result = json()
        for (exercise in training.exercises) {
            if (!all && exercise in programLifts) continue
            result[exercise.id] = json("repsOnly" to (exercise.id in EngineConfig.repsOnly),
                "exercise" to exercise.forMuscleDay().wire(), "media" to gym.catalog.media(exercise.id).wire())
        }
        return result
    }
    private val classicCatalog by lazy<dynamic> { buildCatalog(false) }
    private val catalog by lazy<dynamic> { buildCatalog(true) }

    // Project the same closed sets and pain rows as the DAO, once per full
    // snapshot. Switching exercises during a session then needs no history scan.
    private fun history(closed: List<SessionSummary>, rows: Map<Long, List<ExtraRow>>): Array<dynamic> {
        val byExercise = mutableMapOf<String, MutableList<SessionSummary>>()
        for (past in closed.asReversed()) {
            val logs = past.records.groupBy { it.exerciseId }
            val pain = past.painEvents.groupBy { it.exerciseId }
            for (id in logs.keys + pain.keys) {
                byExercise.getOrPut(id) { mutableListOf() }.add(past.copy(
                    records = logs[id].orEmpty(), painEvents = pain[id].orEmpty()))
            }
        }
        requireNotNull(store.closedCache).apply { clear(); putAll(byExercise) }
        return closed.map { it.summary(rows[it.id].orEmpty(), db.pendingPain) }.toTypedArray()
    }

    private fun disabled(rows: List<ExtraRow>) = rows.filter { it.sessionId == 0L && it.detail == "false" }
        .map { ExtraKind.valueOf(it.slot) }.toSet()

    private fun extras(inputs: PlanInputs, closed: List<SessionSummary>, rows: List<ExtraRow>, exclude: Long? = null) =
        Extras(training.moves, training.healthRules, inputs, closed, rows.filter { it.sessionId != 0L && it.sessionId != exclude }
            .map { ExtraResult(it.detail.unpack(), it.easy, Instant.parse(it.at)) }
            .filterNot { it.extra.moveId in carries || it.extra.moveId == EASY }, disabled(rows), clock.instant(), clock.zone)

    private fun blocks(plan: SessionPreview, inputs: PlanInputs, closed: List<SessionSummary>, rows: List<ExtraRow>,
        timed: Extra?): List<Extra> {
        val regular = extras(inputs, closed, rows).plan(plan)
        if (plan.slots.firstOrNull()?.programKey == null) return regular
        return regular.filter { it.kind != ExtraKind.SPEED } + listOfNotNull(timed)
    }

    private fun startExtras(id: Long, plan: SessionPreview, inputs: PlanInputs, timed: Extra?) {
        val blocks = blocks(plan, inputs, store.history(), store.dao.extras(), timed)
        for ((index, block) in blocks.withIndex()) {
            val extra = block.copy(id = if (block.moveId in carries) "$id-carry" else "$id-$index")
            store.dao.put(ExtraRow(id, extra.id, extra.pack(), false, clock.instant().toString()))
        }
    }

    private fun Extras.prescribed(active: ActiveSession, rows: List<ExtraRow>): List<Extra> {
        if (active.preview.type != SessionType.MUSCLE_DAY) return emptyList()
        return rows.filter { it.sessionId == active.id }.map { currentDose(it.detail.unpack()) }
            .filter { it.kind != ExtraKind.POSTURE }.sortedBy { it.kind.ordinal }
    }

    private val byId = training.exercises.associateBy { it.id }

    private fun rest(active: ActiveSession, rows: List<ExtraRow>, completing: Boolean = false): Extra? {
        if (active.preview.type != SessionType.MUSCLE_DAY || active.timer !is TimerState.Running) return null
        val current = rows.filter { it.sessionId == active.id }.map { it.detail.unpack<Extra>() }
        return extras(store.inputs(), emptyList(), rows, active.id).rest(active, current, byId, completing)
    }

    private fun home(rows: List<ExtraRow>): HomeRound? {
        if (store.step() != OnboardingStep.COMPLETE) return null
        val inputs = store.inputs()
        val events = inputs.pain.keys.flatMap { store.dao.exercisePain(it) }.map { it.event() }
        return extras(inputs, emptyList(), rows).home(events, byId)
    }

    private suspend fun closeExtras(id: Long) {
        store.transaction {
            for (row in store.dao.extras().filter { it.sessionId == id }) {
                val block = row.detail.unpack<Extra>()
                if (block.state == ExtraState.OPEN) store.dao.put(row.copy(detail = block.copy(state = ExtraState.SKIPPED).pack()))
            }
        }
    }

    private fun homeHistory(rows: List<ExtraRow>) = rows.filter { it.sessionId == HOME_SESSION }
        .groupBy { it.slot.removePrefix("home-").take(10) }.map { (date, entries) ->
            json("date" to date, "moves" to entries.sortedBy { it.slot }.map { it.detail.unpack<Extra>() }.wire())
        }.asReversed().toTypedArray()

    private fun Extras.show(block: Extra, active: ActiveSession, rows: List<ExtraRow>): Boolean {
        if (block.moveId !in timedIds) return visible(block, active, byId)
        if (block.state != ExtraState.OPEN) return true
        if (active.painEvents.isNotEmpty() || !allowedTimed(block.moveId, store.inputs(), store,
                ExtraKind.SPEED !in disabled(rows), rows, active.preview.deload != null)) return false
        return if (block.moveId in carries) active.position == null
        else active.position != null && active.records.none { it.status == SetStatus.DONE }
    }

    private suspend fun finishExtra(id: String, skip: Boolean, easy: Boolean, load: Int?) {
        val active = gym.active.first()
        store.transaction {
            val rows = store.dao.extras()
            val options = if (id.startsWith("home-")) home(rows)?.moves.orEmpty() else {
                requireNotNull(active)
                val policy = extras(store.inputs(), store.history(), rows, active.id)
                policy.prescribed(active, rows).filter { policy.show(it, active, rows) } +
                    listOfNotNull(rest(active, rows, completing = true))
            }
            val block = options.single { it.id == id && it.state == ExtraState.OPEN }
            if (!skip && block.moveId in carries) {
                val gear = store.gear().first { it.type == "dumbbell" && it.available }
                require(load != null && load > 0 && load <= gear.maxGrams)
            }
            val result = block.copy(state = if (skip) ExtraState.SKIPPED else ExtraState.DONE,
                loadGrams = if (!skip && block.moveId in carries) load else block.loadGrams)
            val sessionId = if (block.kind == ExtraKind.HOME) HOME_SESSION else requireNotNull(active).id
            store.dao.put(ExtraRow(sessionId, id, result.pack(), easy, clock.instant().toString()))
        }
    }

    private fun lastEntry(active: ActiveSession, rows: List<ExtraRow>): Instant = listOfNotNull(
        active.startedAt, active.preview.lastEntryAt?.let(Instant::parse),
        active.records.maxOfOrNull { it.loggedAt }, active.painEvents.maxOfOrNull { it.createdAt },
        rows.filter { it.sessionId == active.id }.maxOfOrNull { Instant.parse(it.at) },
        (active.timer as? TimerState.Running)?.startedAt
    ).max()

    suspend fun state(activeOnly: Boolean): dynamic {
        val rows = store.dao.extras()
        val closed = if (activeOnly) emptyList() else store.history()
        val history = if (activeOnly) emptyArray<dynamic>() else history(closed, rows.groupBy { it.sessionId })
        val active = gym.active.first()
        val session = active?.wire()
        if (active != null) {
            showPain(session, active.records, active.painEvents, db.pendingPain)
            val expires = lastEntry(active, rows).plus(EngineConfig.resumeConfirmationAfter)
            session.expiresAt = expires.toString()
            session.expired = active.preview.visitExpired || clock.instant() >= expires
            if (session.expired != true) {
                val lowered = store.loweredCeilings(active)
                if (lowered.isNotEmpty()) session.loweredCeilings = lowered.wire()
            }
            val past = if (activeOnly && rows.any { it.sessionId == active.id && it.detail.unpack<Extra>().kind == ExtraKind.SPEED })
                store.history() else closed
            val policy = extras(store.inputs(), past, rows, active.id)
            val blocks = policy.prescribed(active, rows)
            if (active.preview.type == SessionType.MUSCLE_DAY)
                session.preview.durationMinutes = active.preview.estimatedMinutes(blocks, active.records).toString()
            session.extras = blocks.filter { policy.show(it, active, rows) }.wire()
            val reserved = if (session.expired == true) null else rest(active, rows, completing = true)
            val offer = reserved?.let { rest(active, rows) }
            session.restMove = reserved.wire()
            if (reserved != null) session.restMove.confirmOnly = offer == null
            session.restOfferUntil = offer?.let { restOfferUntil(it, active.timer as TimerState.Running).toString() }
            session.currentSlot = active.currentSlot.wire()
            val swapped = active.swapParts(store)
            session.canPrefer = swapped.isNotEmpty() && store.visitPreferences().let { prefs ->
                swapped.any { prefs.preferredLifts[it] != active.currentSlot?.exercise?.id }
            }
            val next = active.position?.let { at -> active.preview.slots.firstOrNull { it.order > at.slotOrder } }
            val allowed = next?.takeIf { store.planner.canPerform(it, store.inputs()) }
            session.nextBlocked = next != null && allowed == null
            session.next = allowed?.let {
                json("slotOrder" to it.order, "exercise" to it.exercise.wire(), "muscle" to (it.targetMuscle ?: it.exercise.muscle)?.name)
            }
            session.doneWorkSets = active.doneWorkSets
            session.plannedWorkSets = active.plannedWorkSets
            session.hasUnfinishedWork = active.hasUnfinishedWork
            val timer = active.timer
            if (timer is TimerState.Running) session.timer.totalSeconds = timer.totalSeconds
            if (session.expired == true) {
                session.target = null
                session.next = null
                session.extras = emptyArray<dynamic>()
                session.timer = "Idle".tag()
            }
        }
        if (activeOnly) return json("active" to session, "timer" to (session?.timer ?: "Idle".tag()))
        val user = store.onboarding()
        val health = store.screening()
        val assessment = training.healthRules.assess(health)
        val preferences = store.visitPreferences()
        // The active controller follows the saved plan. Offers follow the selected mode.
        val inputs = store.inputs().let { if (preferences.automatic) it.copy(excludedLifts = programIds) else it }
        val today = decision(inputs, closed)
        val previous = lastWork(closed, clock.zone)
        val weekly = !preferences.automatic && store.step() == OnboardingStep.COMPLETE
        val fixed = if (weekly) program(inputs, closed, today, rows, previous).plan(draft) else null
        // Keep the draft in step with the visible additions when eligibility changes.
        if (fixed != null) draft?.let {
            it.additions = fixed.view.additions
            it.filled = if (it.additions.isEmpty()) null else fixed.view.cards
                .filter { card -> card.key / 10 == it.day && card.selected != null }
                .associate { card -> card.key to requireNotNull(card.selected) }
        }
        val mode = if (weekly) SessionVariant.FULL else variant ?: user.profile?.let { defaultVariant(it.durationMinutes) } ?: SessionVariant.FULL
        picks = picks?.let(today::enabled)
        val selected = if (weekly) fixed?.selection else if (store.step() != OnboardingStep.COMPLETE) null else
            today.select(mode, picks, focus) ?: today.select(mode, null, focus)
        val plan = selected?.let {
            val base = preview(mode, inputs, it)
            val blocks = blocks(base, inputs, closed, rows, fixed?.extra)
            val preview = if (fixed == null) base.fitVisit(blocks, today.statuses)
                else base.copy(durationMinutes = base.estimatedMinutes(blocks))
            val options = DayFocus.entries.filter { type -> type != DayFocus.CUSTOM }.map { type ->
                val available = today.select(mode, null, type)?.slots?.isNotEmpty() == true
                val reason = if (available) null else Reason(ReasonCode.NO_ALLOWED_SUBSTITUTE)
                json("focus" to type.name, "available" to available, "reason" to reason.wire())
            }.toTypedArray()
            json("isFreeDay" to (preferences.freeDay == LocalDate.now(clock).dayOfWeek),
                "focusOptions" to options, "trainedDays" to today.trainedDays.wire(), "daysInRow" to today.daysInRow,
                "advice" to it.advice.name, "focus" to it.focus.name,
                "extras" to blocks.wire(), "variant" to mode.name, "daysSinceSession" to today.daysSinceSession,
                "lastSessionAt" to today.lastSessionAt?.toString(),
                "muscles" to today.startingLoads(if (fixed != null) it.muscles else today.cards(it.muscles, preview.slots), store.startProfile(inputs), preview.deload).wire(),
                "preview" to preview.wire())
        }
        // Names and media are also needed for unperformed slots and pain stops.
        // Eligibility is independently derived from the filtered muscle options.
        val needsProgramCatalog = weekly || active?.preview?.slots?.any { it.programKey != null ||
            it.exercise.id in programIds } == true || rows.any { it.slot.endsWith("-carry") } ||
            inputs.pain.keys.any { it in programIds } || preferences.preferredLifts.values.any { it in programIds } ||
            closed.any { visit -> visit.plannedSlots.any { it.exercise.id in programIds } ||
                visit.records.any { it.exerciseId in programIds } || visit.painEvents.any { it.exerciseId in programIds } }
        fun step(answer: OnboardingAnswer?) = answer.wire()
        return json(
            "freeDay" to preferences.freeDay?.name, "automatic" to preferences.automatic,
            "program" to fixed?.view.wire(), "best" to previous.wire(),
            "preferredLifts" to preferences.preferredLifts.wire(),
            "onboarding" to json("currentStep" to store.step().name, "disclaimer" to step(user.disclaimer),
                "profile" to step(user.profile), "health" to step(user.health), "gym" to step(user.gym),
                "style" to step(user.style)),
            "screening" to health.wire(), "gate" to assessment.gate.wire(),
            "needsAssessment" to assessment.needsAssessment.wire(), "healthNotices" to assessment.notices.map { it.name }.toTypedArray(),
            "equipment" to (if (user.gym == null && inputs.equipment.isEmpty())
                defaultGear(Context(), training) + machines else inputs.equipment).wire(),
            "newEquipment" to (if (user.gym != null) missing(inputs.equipment) else emptyList()).wire(),
            "moves" to training.moves.wire(), "home" to home(rows).wire(), "homeHistory" to homeHistory(rows),
            "extrasEnabled" to ExtraKind.entries.associate { it.name to (it !in disabled(rows)) }.wire(),
            "catalog" to (if (needsProgramCatalog) catalog else classicCatalog),
            "muscles" to today.statuses.wire(), "day" to plan,
            "active" to session, "timer" to (session?.timer ?: "Idle".tag()),
            "history" to history, "summary" to history.firstOrNull())
    }

    private suspend fun correctPain(id: Long, area: BodyArea, note: String?, precaution: Boolean, foreign: Boolean): LogResult {
        val log = store.dao.record(id) ?: return LogResult.Failed(LogFailure.UNKNOWN_SET)
        val set = log.record()
        if (set.status != SetStatus.DONE || set.position.isWarmup) return LogResult.Failed(LogFailure.WRONG_ACTION)
        val active = gym.active.first()
        if (!foreign && active?.id == log.sessionId) {
            val expires = lastEntry(active, store.dao.extras()).plus(EngineConfig.resumeConfirmationAfter)
            if (!active.preview.visitExpired && clock.instant() < expires) return LogResult.Failed(LogFailure.WRONG_ACTION)
        }
        val existing = db.confirmed.pain(log.sessionId).firstOrNull { it.event().matches(set) }
        if (existing != null) {
            if (existing.id != -id || existing.exerciseId != log.exerciseId) return LogResult.Failed(LogFailure.WRONG_ACTION)
            // Read-only retry. The adapter checks both fields against the pulled row.
            return LogResult.Saved(set.position)
        }
        // The local stop owns recurrence. Attaching the history later must
        // never repeat the report or undo an intervening answer.
        if (precaution) {
            store.changePain(log.exerciseId) { it.report(set.loggedAt) }
        } else {
            store.dao.insert(PainRow(id = -id, sessionId = log.sessionId, token = log.token, exerciseId = log.exerciseId,
                area = area, noteFa = note, createdAt = log.loggedAt))
            closeExtras(log.sessionId)
        }
        return LogResult.Saved(set.position)
    }

    suspend fun lastActivity() = gym.active.first()?.let { lastEntry(it, store.dao.extras()) }

    suspend fun dispatch(c: dynamic): dynamic {
        fun position() = decode<SetPosition>(c.at)
        fun grams() = decode<Int>(c.loadGrams)
        fun reps() = decode<Int>(c.reps)
        fun setId() = decode<Long>(c.setId)
        fun rating() = decode<SetRating>(c.rating)
        fun alternatives(exercises: List<Exercise>) = json("type" to "Substitutes", "exercises" to exercises.map { it.forMuscleDay() }.wire())
        if (c.type == "loadStep") gym.refreshGear()
        val deleted = if (c.type == "deleteSet") store.dao.record(setId()) else null
        val skipRest = c.type == "skip" && store.dao.cursor()?.timerKind != null
        val result: Any = when (c.type as String) {
            "save" -> {
                val step = JSON.parse<dynamic>(JSON.stringify(c.step))
                step.type = "tech.levian.body.model.OnboardingAnswer." + step.type
                val answer = decode<OnboardingAnswer>(step)
                require(answer !is OnboardingAnswer.Schedule)
                if (answer is OnboardingAnswer.Gym) validateEquipment(answer.items, store.onboarding().gym == null)
                val prefs = if (answer is OnboardingAnswer.TrainingStyle) {
                    if (store.profile().trainingStyle == null) VisitPreferences(programDefaults = true)
                    else store.visitPreferences()
                } else null
                gym.save(answer)
                if (prefs != null && prefs != VisitPreferences()) store.transaction { store.savePreferences(prefs) }
                Unit
            }
            "updateHealth" -> gym.update(decode<HealthAnswers>(c.answers))
            "setMovementLimits" -> gym.setMovementLimits(decode(c.tags), decode(c.fromSpecialist), c.noteFa)
            "confirmClearance" -> gym.confirmClearance(LocalDate.parse(c.date))
            "updateEquipment" -> {
                val item = decode<Equipment>(c.item)
                validateEquipment(listOf(item), false)
                gym.update(item)
            }
            "confirmNewEquipment" -> confirmMachines(decode(c.items),
                if (c.existing == null) emptyList() else decode(c.existing),
                if (c.dumbbellMode == null) null else DumbbellEntryMode.valueOf(c.dumbbellMode))
            "loadStep" -> return json("type" to "LoadStep", "grams" to gym.loadStep(c.equipmentId, decode(c.fromGrams), c.up))
            "finishExtra" -> finishExtra(c.id, false, decode(c.easy), if (c.loadGrams == null) null else grams())
            "skipExtra" -> finishExtra(c.id, true, false, null)
            "setExtras" -> store.transaction {
                val kind = ExtraKind.valueOf(c.kind)
                store.dao.put(ExtraRow(0, kind.name, decode<Boolean>(c.on).toString(), false, clock.instant().toString()))
            }
            "setAutomatic" -> {
                store.transaction { store.savePreferences(store.visitPreferences().copy(automatic = decode(c.on))) }
                draft = null
                picks = null
                variant = null
                focus = null
            }
            "setFreeDay" -> store.transaction {
                draft = null
                val day = if (c.day == null) null else DayOfWeek.valueOf(c.day as String)
                store.savePreferences(store.visitPreferences().copy(freeDay = day))
            }
            "preferSwap" -> {
                val active = requireNotNull(gym.active.first())
                val slot = requireNotNull(active.currentSlot)
                val parts = active.swapParts(store)
                require(parts.isNotEmpty() && active.position == position() && slot.exercise.id == c.exerciseId)
                require(store.planner.canPerform(slot, store.inputs()))
                store.transaction {
                    val prefs = store.visitPreferences()
                    store.savePreferences(prefs.copy(preferredLifts = prefs.preferredLifts + parts.associateWith { slot.exercise.id }))
                }
            }
            "clearPreference" -> store.transaction {
                val prefs = store.visitPreferences()
                store.savePreferences(prefs.copy(preferredLifts = prefs.preferredLifts - decode<MusclePart>(c.part)))
            }
            "setMuscleLevel" -> {
                val muscle = decode<BodyMuscle>(c.muscle)
                val level = decode<Int>(c.level)
                require(level in 0..EngineConfig.weeklyTargets.size)
                store.transaction {
                    if (level == muscle.defaultLevel && muscle != BodyMuscle.GLUTES) store.dao.resetPriority(muscle)
                    else store.dao.put(MusclePriority(muscle, level))
                }
            }
            "resetMuscleLevels" -> store.transaction { store.dao.resetPriorities() }
            "programDay" -> {
                require(!store.visitPreferences().automatic && store.step() == OnboardingStep.COMPLETE)
                val date = LocalDate.now(clock).toString()
                val day = decode<Int>(c.day)
                require(day in 1..6)
                val next = ProgramDraft(date, day)
                draft?.takeIf { it.date == date && it.day == day }?.let {
                    next.edits.putAll(it.edits)
                    next.additions = it.additions
                    next.filled = it.filled
                }
                if (c.key != null) {
                    val key = decode<Int>(c.key)
                    require(places.any { it.day == day && it.key == key })
                    val id = c.exerciseId as String?
                    next.edits[key] = id
                    next.filled = next.filled?.let { if (id == null) it - key else it + (key to id) }
                }
                if (c.additions != null) next.additions = decode(c.additions)
                val inputs = store.inputs()
                val closed = store.history()
                val weekly = program(inputs, closed, decision(inputs, closed), store.dao.extras())
                if (c.key != null && c.exerciseId != null) {
                    val original = draft?.takeIf { it.day == day && it.date == date } ?: ProgramDraft(date, day)
                    val before = requireNotNull(weekly.plan(original))
                    val id = c.exerciseId as String
                    before.blocked[decode<Int>(c.key) to id]?.let { return json("type" to "Failed", "cause" to it.name) }
                    require(id in before.view.cards.single { it.key == c.key }.choices)
                }
                val result = requireNotNull(weekly.plan(next))
                if (c.key != null) require(result.view.cards.single { it.key == c.key }.selected == c.exerciseId)
                result.additionFailure?.let { return json("type" to "Failed", "cause" to it.name) }
                draft = next
                Unit
            }
            "planDay" -> {
                val mode = decode<SessionVariant>(c.variant)
                val requested = decode<List<DayPick>?>(c.picks)
                require(store.step() == OnboardingStep.COMPLETE)
                val next = if (c.focus == null) null else DayFocus.valueOf(c.focus as String)
                requireNotNull(decision(store.inputs(), store.history()).select(mode, requested, next))
                focus = next
                variant = mode
                picks = requested
                Unit
            }
            "answerDeload" -> if (gym.answerDeload(decode(c.offer), c.accept)) Unit
                else return json("type" to "Failed", "cause" to "STALE_OFFER")
            "answerStillInPain" -> gym.answerStillInPain(c.exerciseId, c.yes)
            "reactivateManually" -> gym.reactivateManually(c.exerciseId)
            "substitutes" -> return alternatives(gym.substitutes(decode(c.sessionType), c.slotOrder, decode(c.swaps)))
            "start" -> {
                var timed: Extra? = null
                RoomSessions(store).startChecked(decode(c.confirmedSameDay),
                    onStart = { id, plan, inputs -> startExtras(id, plan, inputs, timed) }) { inputs ->
                    val mode = decode<SessionVariant>(c.variant)
                    val requested = decode<List<DayPick>?>(c.picks)
                    val closed = store.history()
                    val today = decision(inputs, closed)
                    if (!store.visitPreferences().automatic) {
                        val rows = store.dao.extras()
                        val current = program(inputs, closed, today, rows).plan(draft) ?: return@startChecked null
                        val chosen = current.selection.muscles.map { DayPick(it.muscle, it.picked) }
                        if (requested != null && requested != chosen || c.programDay != null &&
                            (c.programDay != current.view.day || c.timed != current.view.timed)) return@startChecked null
                        timed = current.extra
                        val base = preview(SessionVariant.FULL, inputs, current.selection)
                        return@startChecked base.copy(durationMinutes = base.estimatedMinutes(blocks(base, inputs, closed, rows, timed)))
                    }
                    require(c.programDay == null)
                    // Older tabs echo the checked cards even for an untouched plan.
                    // Recognize only an exact match to a fresh automatic selection.
                    val auto = if (picks == null && requested != null) today.select(mode, null, focus) else null
                    val unchanged = auto?.takeIf { selection ->
                        selection.muscles.filter { it.picked.isNotEmpty() }.map { DayPick(it.muscle, it.picked) } == requested
                    }
                    (unchanged ?: today.select(mode, requested, focus))?.let {
                        val base = preview(mode, inputs, it)
                        val blocks = extras(inputs, closed, store.dao.extras()).plan(base)
                        base.fitVisit(blocks, today.statuses)
                    }
                }
            }
            "logWarmup" -> gym.logWarmup(position(), grams(), reps())
            "logClusterPart" -> gym.logClusterPart(position(), grams(), reps())
            "logSet" -> gym.logSet(position(), grams(), reps(), rating()).also { result ->
                // Reserve the offer in the same browser transaction. Ignoring the strip
                // still spends this rest, and reopening cannot reset the visit budget.
                if (result is LogResult.Saved) gym.active.first()?.let { active ->
                    rest(active, store.dao.extras())?.let { block ->
                        store.dao.put(ExtraRow(active.id, block.id, block.pack(), false, clock.instant().toString()))
                    }
                }
            }
            "finishCluster" -> gym.finishCluster(position(), grams(), reps(), rating())
            "undo" -> gym.undo(position())
            "editSet" -> if (c.rating == "PAIN")
                correctPain(setId(), if (c.area == null) BodyArea.OTHER else decode(c.area),
                    if (c.noteFa == null) null else decode(c.noteFa), c.precaution == true, c.foreign == true)
            else gym.editSet(setId(), grams(), decode(c.reps), rating())
            "deleteSet" -> gym.deleteSet(setId())
            "swap" -> gym.swap(position(), c.exerciseId)
            "reportPain" -> {
                val choices = gym.reportPain(position(), decode(c.area), c.noteFa)
                gym.active.first()?.takeIf { it.painEvents.isNotEmpty() }?.let { closeExtras(it.id) }
                return alternatives(choices)
            }
            "answerDrop" -> gym.answerDrop(position(), decode(c.question), decode(c.choice))
            "skipSlot" -> gym.skipSlot(position())
            "adjust" -> gym.timer.adjust(decode(c.seconds))
            "skip" -> gym.timer.skip()
            "finish" -> {
                val active = gym.active.first()
                val last = active?.let { lastEntry(it, store.dao.extras()) }
                val now = clock.instant()
                val end = last?.takeIf { active.preview.visitExpired || now >= it.plus(EngineConfig.resumeConfirmationAfter) } ?: now
                val finished = RoomSessions(store).finishAt(end)
                if (finished != null) closeExtras(finished.id)
                draft = null
                picks = null
                focus = null
                variant = null
                return json("type" to "Finished", "summary" to finished?.summary(store.dao.extras().filter { it.sessionId == finished.id }, db.pendingPain))
            }
            "refresh", "takeOver" -> Unit
            else -> error("Unknown command")
        }
        // Record actions without a SetLog in the same transaction as the
        // cursor. Removing a set preserves its time, never the time of the edit.
        val entryAt = when {
            skipRest -> clock.instant()
            result !is LogResult.Saved -> null
            c.type == "deleteSet" -> deleted?.takeIf { it.sessionId == store.dao.cursor()?.sessionId }?.record()?.loggedAt
            c.type in listOf("swap", "skipSlot", "logClusterPart") -> clock.instant()
            else -> null
        }
        if (entryAt != null) store.dao.cursor()?.let { cursor ->
            val visit = store.dao.workout(cursor.sessionId)
            val plan = visit.plan.unpack<SessionPreview>()
            if (plan.lastEntryAt?.let(Instant::parse)?.let { it >= entryAt } != true)
                store.dao.update(visit.copy(plan = plan.copy(lastEntryAt = entryAt.toString()).pack()))
        }
        return when (result) {
            is StartResult -> {
                if (result is StartResult.Started) draft = null
                result.wire()
            }
            is LogResult -> result.wire()
            else -> "Ok".tag()
        }
    }
}

@JsExport
fun browserStore(sql: dynamic, raw: dynamic, device: Int, zone: String?, now: dynamic): dynamic {
    sqlModule = sql
    val db = GymDatabase(raw)
    val clock = object : Clock() {
        var floor: Instant? = null
        override fun instant() = Instant.parse(now()).let { maxOf(it, floor ?: it) }
        override fun getZone() = zone?.let(ZoneId::of) ?: ZoneId.systemDefault()
        override fun withZone(zone: ZoneId) = fixed(instant(), zone)
    }
    val browser = Browser(db, clock) { Instant.parse(now()) }
    db.deviceNumber = device
    db.millis = { clock.instant().toEpochMilli() }
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    return json(
        "tables" to schema.map { json("name" to it.name, "keys" to it.keys.toTypedArray(), "auto" to it.auto) }.toTypedArray(),
        "clearDraft" to { browser.clearDraft() },
        "saveDraft" to { browser.saveDraft() },
        "restoreDraft" to { value: String -> browser.restoreDraft(value) },
        "setStops" to { stops: dynamic -> db.setStops(decode(stops)) },
        "state" to { activeOnly: Boolean -> scope.promise { browser.state(activeOnly) } },
        "reportPain" to { prior: dynamic, at: String ->
            val state = if (prior == null) PainState() else
                PainState(PainStatus.valueOf(prior.status), (prior.lastEvent as String?)?.let(Instant::parse))
            val next = state.report(Instant.parse(at))
            json("status" to next.status.name, "lastEvent" to next.lastEvent?.toString())
        },
        "invalidate" to { browser.store.closedCache?.clear() },
        "reclose" to { id: Double -> RoomSessions(browser.store).reclose(id.toLong()).endedAt },
        "dispatch" to { command: dynamic -> scope.promise {
            db.failed = false
            try {
                // Clamp visit writes only. Planning and the next visit still use the wall clock.
                if (command.type in listOf("start", "logSet", "logWarmup", "logClusterPart", "finishCluster",
                        "reportPain", "skipSlot", "swap", "skip", "adjust", "finishExtra", "skipExtra", "finish") &&
                    (command.id as? String)?.startsWith("home-") != true)
                    clock.floor = browser.lastActivity()
                val result = browser.dispatch(command)
                check(!db.failed)
                result
            } finally { clock.floor = null }
        } },
        "lastId" to { db.lastId.toDouble() },
        "resetId" to { id: Double -> db.lastId = id.toLong() })
}

internal fun json(vararg fields: Pair<String,Any?>): dynamic {
    val result = js("({})")
    for ((key,value) in fields) result[key] = value
    return result
}
