package tech.levian.body.data

import androidx.room.withTransaction
import java.time.Clock
import java.time.Instant
import kotlinx.coroutines.flow.*
import tech.levian.body.engine.*
import tech.levian.body.contract.StorageAction
import tech.levian.body.model.*

/** Reads composing a screen and writes validating its token use the same database transaction. */
internal class GymStore(val db: GymDatabase, val data: TrainingData, val clock: Clock) {
    val dao = db.gym()
    val planner = Planner(data.exercises, data.healthRules)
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

    fun <T> observe(vararg tables: String, daily: Boolean = false, read: () -> T): Flow<T> {
        val changes = db.invalidationTracker.createFlow(*tables)
        val snapshots = if (daily) changes.combine(flow {
            while (true) {
                emit(Unit)
                val now = clock.instant()
                val midnight = now.atZone(clock.zone).toLocalDate().plusDays(1).atStartOfDay(clock.zone).toInstant()
                kotlinx.coroutines.delay(java.time.Duration.between(now, midnight).toMillis().coerceAtLeast(1))
            }
        }) { _, _ -> transaction(read) } else changes.map { transaction(read) }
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
    fun save(screening: HealthScreening) {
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
        return PlanInputs(screening(), gear(), style?.bodyweight ?: true, style?.clusters ?: true, painStates(), focus = settings().muscles.unpack())
    }
    fun summary(row: Workout) = execution(row, dao.sets(row.id), dao.pain(row.id))

    private fun execution(row: Workout, sets: List<SetLog>, pain: List<PainRow>): SessionSummary {
        val plan = row.plan.unpack<SessionPreview>()
        return SessionSummary(row.id, row.type, row.variant, row.status, Instant.parse(row.startedAt),
            Instant.parse(row.endedAt), row.plannedWorkSets, sets.map(SetLog::record),
            pain.map(PainRow::event), row.unfinishedCluster?.unpack(), plan.slots, plan.deload, plan.dropAnswers)
    }
    fun history() = dao.closed().map(::summary)
    fun deload(): DeloadState {
        // Only F1/F2 need individual sets. Older completed sessions supply week counts and cycle boundaries.
        val history = dao.completed().mapIndexed { index, row ->
            if (index < EngineConfig.fatigueWindow) summary(row) else execution(row, emptyList(), emptyList())
        }
        val decision = dao.latestDeloadResponse()?.let { DeloadDecision(DeloadOffer(it.afterSessionId, it.cause), it.accepted) }
        return deloadState(history, decision, clock.instant(), clock.zone)
    }

    fun adjusted(slot: PlannedSlot, deload: DeloadCause?) =
        if (deload == null) slot else slot.copy(plannedSets = deloadSets(slot.plannedSets))

    fun preview(variant: SessionVariant): SessionPreview? {
        val last = dao.lastCompleted()
        val type = if (last == null) SessionType.UPPER_A else SessionType.entries[(last.ordinal + 1) % SessionType.entries.size]
        val inputs = inputs()
        val cycle = deload()
        val planInputs = if (cycle.active == null) inputs else inputs.copy(focus = emptySet())
        val preview = planner.preview(type, variant, planInputs) ?: return null
        val plan = preview.copy(slots = preview.slots.map { adjusted(it, cycle.active) },
            deloadOffer = cycle.offer, deload = cycle.active)
        return plan.copy(warmup = warmup(plan, inputs))
    }
    fun warmup(plan: SessionPreview, inputs: PlanInputs): WarmupPlan? {
        val first = plan.slots.firstOrNull() ?: return null
        val gear = inputs.equipment.single { it.id == first.equipmentId }
        val working = progressionTarget(first, 0, first.clusterPattern?.let { 0 }, comparableHistory(first.exercise.id),
            gear, clock.instant(), data.healthRules.assess(inputs.screening).allowClustersAndLoadIncrease,
            inputs.pain[first.exercise.id], plan.deload)
        return planner.warmupForLoad(plan, inputs, working?.loadGrams)
    }
    fun target(cursor: ActiveCursor, plan: SessionPreview,
        activeRecords: List<SetRecord> = dao.sets(cursor.sessionId).map(SetLog::record)): SetTarget? {
        val at = cursor.position?.unpack<SetPosition>() ?: return null
        if (cursor.awaitingPain) return null
        val slot = plan.slots.single { it.order == at.slotOrder }
        val inputs = inputs()
        if (!planner.canPerform(slot, inputs)) return null
        val gear = inputs.equipment.single { it.id == slot.equipmentId }
        if (at.isWarmup) {
            val ramp = plan.warmup?.ramp?.getOrNull(at.setIndex) ?: return null
            val load = ramp.loadGrams ?: return ramp
            val available = roundDown(gear, load.toLong())
            return if (available != null) ramp.copy(loadGrams = available)
                else ramp.copy(loadGrams = null, reason = Reason(ReasonCode.LIGHT_WARMUP))
        }
        val answer = plan.dropAnswers.lastOrNull { it.exerciseId == slot.exercise.id && it.at.slotOrder == at.slotOrder &&
            it.at.revision + 1 == at.revision }
        val mode = if (slot.exercise.loadType == LoadType.BODYWEIGHT)
            activeRecords.lastOrNull { it.isWorkingSetOf(slot) }?.loadGrams?.let(BodyweightMode::of) else null
        return progressionTarget(slot, at.setIndex, at.clusterPart, comparableHistory(slot.exercise.id), gear,
            Instant.parse(dao.workout(cursor.sessionId).startedAt), data.healthRules.assess(inputs.screening).allowClustersAndLoadIncrease,
            inputs.pain[slot.exercise.id], plan.deload, cursor.pendingLoad, answer?.choice, mode, activeRecords)
    }

    // Only read prior work for this exercise on the one-tap logging/render path.
    private fun comparableHistory(exercise: String): List<SessionSummary> {
        val sets = dao.closedExerciseSets(exercise).groupBy { it.sessionId }
        val pain = dao.exercisePain(exercise).groupBy { it.sessionId }
        return dao.closedExerciseWorkouts(exercise).map { execution(it, sets[it.id].orEmpty(), pain[it.id].orEmpty()) }
    }
}

internal fun ActiveCursor.running(now: Instant) = endsAt?.let { Instant.parse(it) > now } == true
internal fun ActiveCursor.withoutUndo() = copy(undoToken = null, previousTimerStartedAt = null, previousTimerKind = null, previousEndsAt = null,
    previousPendingReps = null, previousPendingLoad = null)
