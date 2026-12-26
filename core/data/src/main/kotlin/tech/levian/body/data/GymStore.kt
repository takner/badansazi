package tech.levian.body.data

import androidx.room.withTransaction
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.flow.*
import tech.levian.body.engine.*
import tech.levian.body.contract.StorageAction
import tech.levian.body.model.*

/** Reads composing a screen and writes validating its token use the same database transaction. */
internal class GymStore(val db: GymDatabase, val data: TrainingData, val clock: Clock,
    val flexibleVisits: Boolean = false,
    // The browser invalidates this on every change outside the active workout.
    internal val closedCache: MutableMap<String, List<SessionSummary>>? = null,
    // A visit's monotonic write timestamp is not the date for recovery or weekly credit.
    private val planningTime: () -> Instant = clock::instant,
    private val fixedProgram: (GymStore) -> Boolean = { false },
    private val programDefaults: (GymStore) -> Boolean = { false },
    private val programOnly: Set<String> = emptySet(),
    private val timedOnly: Set<String> = emptySet(),
    private val timedWork: (GymStore) -> List<Pair<Instant, String>> = { emptyList() },
    placeChoices: (Int) -> List<String>? = { null },
) {
    val dao = db.gym()
    fun step(): OnboardingStep = onboarding().currentStep.let {
        if (flexibleVisits && it == OnboardingStep.SCHEDULE) OnboardingStep.COMPLETE else it
    }
    val planner = Planner(data.exercises, data.healthRules, placeChoices)
    fun levels() = buildMap {
        if (fixedProgram(this@GymStore) && programDefaults(this@GymStore)) put(BodyMuscle.GLUTES, 3)
        dao.priorities().forEach { put(it.muscle, it.level) }
    }
    suspend fun <T> transaction(block: () -> T): T {
        // SQLITE_FULL can roll back at the SQLite level. Room's subsequent endTransaction
        // may then throw "no transaction is active", hiding the reason the write failed.
        var writeFailure: android.database.sqlite.SQLiteException? = null
        return try {
            db.withTransaction {
                try { block() } catch (error: android.database.sqlite.SQLiteException) {
                    writeFailure = error
                    throw error
                }
            }
        } catch (error: Exception) {
            throw writeFailure ?: error
        }
    }
    private val failures = MutableSharedFlow<StorageAction>(extraBufferCapacity = 16,
        onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST)
    val storageFailures = failures.asSharedFlow()
    private val clockRevision = MutableStateFlow(0L)

    fun clockChanged() = clockRevision.update { it + 1 }

    suspend fun <T> action(kind: StorageAction, fallback: T, block: suspend () -> T): T = try {
        block()
    } catch (_: android.database.sqlite.SQLiteException) {
        failures.emit(kind)
        fallback
    }

    suspend fun <T> guardedTransaction(kind: StorageAction, fallback: T, block: () -> T) =
        action(kind, fallback) { transaction(block) }

    fun <T> Flow<T>.recoverReads(): Flow<T> = retryWhen { error, _ ->
        if (error !is android.database.sqlite.SQLiteException) return@retryWhen false
        failures.emit(StorageAction.READ)
        kotlinx.coroutines.delay(1000)
        true
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun <T> observe(vararg tables: String, daily: Boolean = false, scheduleDeadline: Boolean = false, read: () -> T): Flow<T> {
        val changes = db.invalidationTracker.createFlow(*tables)
        val snapshots = if (daily) changes.combine(clockRevision) { _, _ -> Unit }.flatMapLatest {
            flow {
                while (true) {
                    val now = clock.instant().atZone(clock.zone)
                    val day = now.toLocalDate()
                    val (snapshot, time) = transaction {
                        read() to if (scheduleDeadline) profile().schedule?.unpack<OnboardingAnswer.Schedule>()?.time else null
                    }
                    emit(snapshot)
                    val midnight = day.plusDays(1).atStartOfDay(clock.zone)
                    val next = if (time == null) midnight else listOf(day.minusDays(1), day)
                        .map { it.atTime(time).atZone(clock.zone).plus(EngineConfig.missedDayGrace) }
                        .firstOrNull { it > now && it < midnight } ?: midnight
                    kotlinx.coroutines.delay(java.time.Duration.between(clock.instant(), next.toInstant()).toMillis().coerceAtLeast(1))
                }
            }
        } else changes.map { transaction(read) }
        return snapshots.recoverReads().distinctUntilChanged()
    }

    fun profile() = dao.profile() ?: ProfileRow()
    fun screening(): HealthScreening {
        val row = dao.screening()
        val answers = dao.answers().associate { it.question to it.answer }
        val health = HealthAnswers(
            HealthTag.entries.mapNotNull { tag -> answers[tag.name]?.let { tag to it } }.toMap(),
            RedFlag.entries.mapNotNull { flag -> answers[flag.name]?.let { flag to it } }.toMap(),
            answers["relatedSurgery"], answers["currentPain"])
        return HealthScreening(health, dao.limits().map { MovementLimits(it.tags.unpack(), it.specialist, it.noteFa) },
            row?.clearanceDate?.let(java.time.LocalDate::parse), data.healthRules.reviewStatus == ReviewStatus.REVIEWED,
            row?.assessed == true)
    }
    fun saveSchedule(row: ProfileRow, schedule: OnboardingAnswer.Schedule) {
        val now = LocalDate.now(clock)
        row.schedule?.unpack<OnboardingAnswer.Schedule>()?.let { previous ->
            val start = previous.effectiveFrom ?: row.disclaimer?.unpack<OnboardingAnswer.Disclaimer>()
                ?.acceptedAt?.atZone(clock.zone)?.toLocalDate()
            if (start != null && start < now) db.days().put(PastSchedule(start.toString(), previous.pack()))
        }
        dao.put(row.copy(schedule = schedule.copy(effectiveFrom = now).pack()))
    }
    fun save(screening: HealthScreening) {
        val wasClosed = data.healthRules.assess(this.screening()).gate != TrainingGate.Open
        if (!flexibleVisits && wasClosed && data.healthRules.assess(screening).gate == TrainingGate.Open) {
            val row = profile()
            row.schedule?.unpack<OnboardingAnswer.Schedule>()?.let {
                saveSchedule(row, it)
            }
        }
        val now = clock.instant().toString()
        val updated = buildMap {
            screening.answers.conditions.forEach { (tag, answer) -> put(tag.name, answer) }
            screening.answers.redFlags.forEach { (flag, answer) -> put(flag.name, answer) }
            screening.answers.relatedSurgery?.let { put("relatedSurgery", it) }
            screening.answers.currentPain?.let { put("currentPain", it) }
        }
        val previous = dao.answers().associate { it.question to it.answer }
        (previous.keys - updated.keys).forEach(dao::deleteAnswer)
        updated.filter { (key, answer) -> previous[key] != answer }.forEach { (key, answer) -> dao.put(AnswerRow(key, answer, now)) }
        val oldLimits = dao.limits().associateBy { it.specialist }
        for (limit in screening.limits) {
            val old = oldLimits[limit.fromSpecialist]
            if (old == null || old.tags.unpack<Set<BioTag>>() != limit.tags || old.noteFa != limit.noteFa)
                dao.put(LimitRow(limit.fromSpecialist, limit.tags.pack(), limit.noteFa, now))
        }
        dao.put(ScreeningRow(clearanceDate = screening.clearanceDate?.toString(), assessed = screening.specialistAssessmentCurrent))
    }
    fun gear() = dao.gear().map { it.item.unpack<Equipment>() }
    fun onboarding(): OnboardingState {
        val row = profile()
        return OnboardingState(row.disclaimer?.unpack(), row.profile?.unpack(),
            dao.screening()?.let { OnboardingAnswer.Health(screening().answers) },
            row.dumbbellMode?.let { OnboardingAnswer.Gym(gear(), it) }, row.trainingStyle?.unpack(), row.schedule?.unpack())
    }
    fun painStates() = dao.painStates().associate { it.exerciseId to PainState(PainStatus.valueOf(it.status), it.lastEvent?.let(Instant::parse)) }
    fun changePain(id: String, change: (PainState) -> PainState) {
        val previous = painStates()[id] ?: PainState()
        val updated = change(previous)
        if (updated == previous) return
        dao.put(ExercisePain(id, updated.status.name, updated.lastEvent?.toString()))
    }
    fun inputs(): PlanInputs {
        val style = profile().trainingStyle?.unpack<OnboardingAnswer.TrainingStyle>()
        val off = if (flexibleVisits) {
            val levels = levels()
            BodyMuscle.entries.filter { (levels[it] ?: it.defaultLevel) == 0 }.toSet()
        } else emptySet()
        return PlanInputs(screening(), gear(), style?.bodyweight ?: true, clusters = false, painStates(), focus = settings().muscles.unpack(), web = flexibleVisits, disabledMuscles = off,
            excludedLifts = if (programOnly.isEmpty() || fixedProgram(this)) timedOnly else programOnly,
            timedWork = timedWork(this))
    }
    // Older serialized plans predate body muscles. Enrich the read model without
    // changing the saved load, equipment, order, token or unsent row.
    private val byId = data.exercises.associateBy { it.id }
    fun resolved(row: Workout): SessionPreview {
        val saved = row.plan.unpack<SessionPreview>()
        fun resolve(slot: PlannedSlot): PlannedSlot {
            if (!flexibleVisits && slot.exercise.parts.isNotEmpty()) return slot
            val current = byId[slot.exercise.id] ?: return slot
            return slot.copy(exercise = slot.exercise.copy(muscle = current.muscle, helpers = current.helpers,
                youtube = current.youtube, parts = current.parts, tags = current.tags, careful = current.careful, speed = current.speed, compound = current.compound))
        }
        return saved.copy(slots = saved.slots.map(::resolve), warmup = saved.warmup?.let { it.copy(slot = resolve(it.slot)) })
    }

    fun summary(row: Workout) = execution(row, dao.sets(row.id), dao.pain(row.id))

    private fun execution(row: Workout, sets: List<SetLog>, pain: List<PainRow>): SessionSummary {
        val plan = resolved(row)
        return SessionSummary(row.id, row.type, row.variant, row.status, Instant.parse(row.startedAt),
            Instant.parse(row.endedAt), row.plannedWorkSets, sets.map(SetLog::record),
            pain.map(PainRow::event), row.unfinishedCluster?.unpack(), plan.slots, plan.deload, plan.dropAnswers)
    }
    // Rebuild inside the requesting transaction. A displayed list is never
    // authority to accept a swap after another device changes the history.
    fun swapDay(inputs: PlanInputs): MuscleDay? = if (!flexibleVisits) null else
        MuscleDay(data.exercises, data.healthRules, inputs, history(),
            levels(), planningTime(), clock.zone)

    fun substitutes(plan: SessionPreview, order: Int, inputs: PlanInputs): List<Exercise> {
        val options = planner.substitutes(plan, order, inputs)
        val day = swapDay(inputs) ?: return options
        val cursor = dao.cursor()
        val at = cursor?.position?.unpack<SetPosition>()
        val records = cursor?.let { dao.sets(it.sessionId).map(SetLog::record) }.orEmpty()
        return options.filter { exercise ->
            val slot = planner.replacement(plan, order, exercise.id, inputs) ?: return@filter false
            day.fitSwap(plan.slots, adjusted(slot, plan.deload), records, at) != null
        }
    }

    fun history() = dao.closed().map(::summary)
    fun deload(): DeloadState {
        // Week counts need the actual working dates, even for visits closed much later.
        val history = dao.completed().map(::summary)
        val decision = dao.latestDeloadResponse()?.let { DeloadDecision(DeloadOffer(it.afterSessionId, it.cause), it.accepted) }
        return deloadState(history, decision, clock.instant(), clock.zone, flexibleVisits)
    }

    fun adjusted(slot: PlannedSlot, deload: DeloadCause?) =
        if (deload == null || slot.programKey != null) slot else slot.copy(plannedSets = deloadSets(slot.plannedSets))

    fun preview(variant: SessionVariant): SessionPreview? {
        val last = dao.lastCompleted()
        val type = if (last == null) SessionType.UPPER_A else splitCycle[(last.ordinal + 1) % splitCycle.size]
        val inputs = inputs()
        val cycle = deload()
        val planInputs = if (cycle.active == null) inputs else inputs.copy(focus = emptySet())
        val preview = planner.preview(type, variant, planInputs) ?: return null
        val plan = preview.copy(slots = preview.slots.map { adjusted(it, cycle.active) },
            deloadOffer = cycle.offer, deload = cycle.active)
        val fullSets = if (variant == SessionVariant.FULL) plan.slots.setsByMuscle()
            else fullSets(type, inputs, cycle.active)
        return plan.copy(warmup = warmup(plan, inputs), fullSetsByMuscle = fullSets)
    }

    private fun fullSets(type: SessionType, inputs: PlanInputs, deload: DeloadCause?): Map<Muscle, Int> {
        val filtered = if (deload == null) inputs else inputs.copy(focus = emptySet())
        return planner.preview(type, SessionVariant.FULL, filtered)?.slots.orEmpty()
            .map { adjusted(it, deload) }.setsByMuscle()
    }

    fun homePreview(variant: SessionVariant): SessionPreview? {
        val plan = preview(variant) ?: return null
        if (dao.cursor() != null || plan.slots.isEmpty()) return plan
        val week = week(plan) ?: return plan
        val missed = week.missed ?: return plan
        return plan.copy(missedTrainingDate = missed, missedWeek = week.progress)
    }

    data class WeekView(val status: WeekStatus, val missed: LocalDate?, val progress: MissedWeek)
    fun week(plan: SessionPreview? = null, now: java.time.ZonedDateTime = clock.instant().atZone(clock.zone),
        asOf: LocalDate = now.toLocalDate()): WeekView? {
        val owner = onboarding()
        val schedule = owner.schedule ?: return null
        if (owner.currentStep != OnboardingStep.COMPLETE) return null
        val today = asOf
        val week = today.trainingWeekStart()
        val since = schedule.effectiveFrom ?: requireNotNull(owner.disclaimer).acceptedAt.atZone(clock.zone).toLocalDate()
        fun localDate(utc: String) = Instant.parse(utc).atZone(clock.zone).toLocalDate()
        val visits = dao.visits().map { Attendance(localDate(it.endedAt), it.status == SessionStatus.COMPLETED) }
        val dates = visits.map { it.date }
        val countingDates = maxOf(week, since)..today
        val completed = dao.closedSince(maxOf(week, since).atStartOfDay(clock.zone).toInstant().toString()).filter { it.status == SessionStatus.COMPLETED && localDate(requireNotNull(it.endedAt)) in countingDates }
        val next = dao.lastCompleted()?.let { splitCycle[(it.ordinal + 1) % splitCycle.size] } ?: SessionType.UPPER_A
        val days = db.days()
        val moved = days.move(week.toString())?.takeIf { it.completedCount == completed.size }?.date?.let(LocalDate::parse)
        val past = days.pastSchedules().associate { LocalDate.parse(it.firstDay) to it.schedule.unpack<OnboardingAnswer.Schedule>() }
        val result = trainingWeek(now, since, schedule, visits, days.pauses().map { it.model().period }, moved, next, past, today)
        val done = dao.workingSetsSince(maxOf(week, since).atStartOfDay(clock.zone).toInstant().toString())
            .filter { localDate(it.loggedAt) in countingDates && !it.token.unpack<SetPosition>().isWarmup }
            .mapNotNull { muscles[it.exerciseId] }.groupingBy { it }.eachCount()
        val inputs = inputs()
        val cycle = plan?.deload ?: deload().active
        val progress = missedWeekProgress(today, since, schedule, dates, completed.map { it.type }, next,
            fullPlan = { index, type ->
                val saved = completed.getOrNull(index)?.plan?.unpack<SessionPreview>()
                saved?.fullSetsByMuscle ?: if (saved?.variant == SessionVariant.FULL) saved.slots.setsByMuscle()
                    else fullSets(type, inputs, saved?.deload ?: cycle)
            }, done = done, required = result.status.required)
        val missed = result.missed?.takeIf {
            dao.cursor() == null && (plan ?: planner.preview(next, SessionVariant.FULL, inputs))?.slots?.isNotEmpty() == true
        }
        val reasons = if (missed == null) result.status.reasons - WeekReason.MISSED else result.status.reasons
        return WeekView(result.status.copy(debt = progress.remainingSets, reasons = reasons), missed, progress)
    }

    private val muscles = data.exercises.associate { it.id to it.primaryMuscle }

    fun startProfile(inputs: PlanInputs): StartProfile? {
        if (!flexibleVisits) return null
        val person = profile().profile?.unpack<OnboardingAnswer.Profile>()
        val now = clock.instant()
        val weight = db.progress().measurements().asSequence()
            .filter { it.kind == MeasureKind.WEIGHT && it.value > 0 }
            .map { it.measurement() }.filter { it.at <= now }.maxByOrNull { it.at }?.value
        return StartProfile(weight ?: person?.bodyWeightGrams, person?.ageYears, person?.experience,
            inputs.screening, inputs.pain.values.any { it.status != PainStatus.ACTIVE })
    }

    fun warmup(plan: SessionPreview, inputs: PlanInputs): WarmupPlan? {
        val first = plan.slots.firstOrNull() ?: return null
        val working = workingTarget(plan, inputs, first, 0)
        val warmup = planner.warmupForLoad(plan, inputs, working?.loadGrams) ?: return null
        val estimated = working?.reason?.code in setOf(ReasonCode.START_ESTIMATE, ReasonCode.START_TOO_HEAVY) ||
            (flexibleVisits && working?.reason?.code == ReasonCode.FIRST_LOG && first.exercise.id !in EngineConfig.startPercent)
        if (!estimated && (!flexibleVisits || first.exercise.loadType != LoadType.MACHINE_STACK)) return warmup
        val steps = warmup.ramp.filterNot { first.exercise.loadType == LoadType.MACHINE_STACK && it.loadGrams == 0 }
        return warmup.copy(ramp = steps.ifEmpty { listOf(warmup.ramp.first().copy(loadGrams = null)) }
            .map { if (estimated) it.copy(reason = requireNotNull(working).reason) else it })
    }

    // Preserve the saved positions for logging and undo even when fewer ramp steps now fit.
    fun pendingWarmup(plan: SessionPreview, at: SetPosition?, inputs: PlanInputs): SessionPreview {
        val saved = plan.warmup ?: return plan
        if (!flexibleVisits || at?.isWarmup != true) return plan
        val gear = inputs.equipment.singleOrNull { it.id == saved.slot.equipmentId } ?: return plan
        val fresh = warmup(plan, inputs)?.ramp ?: return plan
        val ramp = saved.ramp.mapIndexed { index, step ->
            if (index < at.setIndex) return@mapIndexed step
            val current = fresh.getOrElse(index) { fresh.last() }
            val old = step.loadGrams
            val now = current.loadGrams
            val load = if (old == null || now == null) null else roundDown(gear, minOf(old, now).toLong())
                ?.takeUnless { saved.slot.exercise.loadType == LoadType.MACHINE_STACK && it == 0 }
            step.copy(loadGrams = load, reason = if (load == null && now != null) Reason(ReasonCode.LIGHT_WARMUP)
                else current.reason)
        }
        return plan.copy(warmup = saved.copy(ramp = ramp))
    }

    fun target(cursor: ActiveCursor, plan: SessionPreview,
        activeRecords: List<SetRecord> = dao.sets(cursor.sessionId).map(SetLog::record), inputs: PlanInputs = inputs()): SetTarget? {
        val at = cursor.position?.unpack<SetPosition>() ?: return null
        if (cursor.awaitingPain) return null
        val slot = plan.slots.single { it.order == at.slotOrder }
        if (!planner.canPerform(slot, inputs)) return null
        val gear = inputs.equipment.single { it.id == slot.equipmentId }
        if (flexibleVisits && at.isWarmup && slot.exercise.id in EngineConfig.repsOnly)
            return SetTarget(0, slot.exercise.repMin, null, Reason(ReasonCode.BODYWEIGHT_MINIMUM))
        if (at.isWarmup) {
            val ramp = plan.warmup?.ramp?.getOrNull(at.setIndex) ?: return null
            val load = ramp.loadGrams ?: return ramp
            val available = roundDown(gear, load.toLong())
            return if (available != null) ramp.copy(loadGrams = available)
                else ramp.copy(loadGrams = null, reason = Reason(ReasonCode.LIGHT_WARMUP))
        }
        val answer = plan.dropAnswers.lastOrNull { it.exerciseId == slot.exercise.id && it.at.slotOrder == at.slotOrder &&
            it.at.revision + 1 == at.revision }
        return workingTarget(plan, inputs, slot, at.setIndex, activeRecords, at.clusterPart, cursor.pendingLoad, answer?.choice)
    }

    fun workingTarget(plan: SessionPreview, inputs: PlanInputs, slot: PlannedSlot, index: Int,
        activeRecords: List<SetRecord> = emptyList(), part: Int? = slot.clusterPattern?.let { 0 },
        pending: Int? = null, choice: DropChoice? = null, start: StartProfile? = startProfile(inputs)): SetTarget? {
        val gear = inputs.equipment.singleOrNull { it.id == slot.equipmentId } ?: return null
        val last = activeRecords.lastOrNull { it.isWorkingSetOf(slot) }?.loadGrams
        val mode = if (slot.exercise.loadType == LoadType.BODYWEIGHT) last?.let(BodyweightMode::of) else null
        // A changed grid caps even an EASY calibration. The temporary cap
        // disappears after a real entry on this grid. Keep any lower visit limit.
        val saved = plan.loadCeilings[slot.exercise.id]
        val gridCap = last?.takeIf { flexibleVisits && roundDown(gear, it.toLong()) != it }
        val target = progressionTarget(slot, index, part, comparableHistory(slot.exercise.id), gear,
            clock.instant(), data.healthRules.assess(inputs.screening).allowClustersAndLoadIncrease,
            inputs.pain[slot.exercise.id], plan.deload, pending, choice, mode, activeRecords, clock.zone,
            start, saved, gridCap) ?: return null
        // A legacy awaiting-entry marker must not require an invisible weight field.
        if (flexibleVisits && slot.exercise.id in EngineConfig.repsOnly) return target
        // Undo restores the blank as soon as no working entry survives.
        // Continue calculating numeric reductions even while it is hidden.
        if (flexibleVisits && pending == null && last == null && plan.awaitingEntry(slot.exercise.id) && !target.awaitingEntry)
            return SetTarget(null, slot.exercise.repMin, slot.clusterPattern, Reason(ReasonCode.START_TOO_HEAVY))
                .withVisitLimit(target.visitLimitGrams, awaitingEntry = true)
        return target
    }

    // Only read prior work for this exercise on the one-tap logging/render path.
    private fun comparableHistory(exercise: String): List<SessionSummary> {
        closedCache?.get(exercise)?.let { return it }
        val sets = dao.closedExerciseSets(exercise).groupBy { it.sessionId }
        val pain = dao.exercisePain(exercise).groupBy { it.sessionId }
        return dao.closedExerciseWorkouts(exercise).map { execution(it, sets[it.id].orEmpty(), pain[it.id].orEmpty()) }
            .also { closedCache?.put(exercise, it) }
    }
}

internal fun ActiveCursor.running(now: Instant) = endsAt?.let { Instant.parse(it) > now } == true
internal fun ActiveCursor.withoutUndo() = copy(undoToken = null, previousTimerStartedAt = null, previousTimerKind = null, previousEndsAt = null,
    previousPendingReps = null, previousPendingLoad = null)
