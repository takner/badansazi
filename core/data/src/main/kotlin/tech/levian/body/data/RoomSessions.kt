package tech.levian.body.data

import android.database.sqlite.SQLiteException
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import tech.levian.body.contract.withRestExpiry
import tech.levian.body.contract.StorageAction
import tech.levian.body.contract.SessionController
import tech.levian.body.engine.*
import tech.levian.body.model.*

internal class RoomSessions(private val store: GymStore) : SessionController {
    private val dao = store.dao
    private val clock = store.clock

    private fun render(): ActiveSession? {
        val cursor = dao.cursor() ?: return null
        val workout = dao.workout(cursor.sessionId)
        val saved = store.resolved(workout)
        val inputs = store.inputs()
        val at = cursor.position?.unpack<SetPosition>()
        val filtered = saved.copy(warmup = saved.warmup?.let { store.planner.filterWarmup(it, inputs) })
        val plan = store.pendingWarmup(filtered, at, inputs)
        val started = Instant.parse(workout.startedAt)
        val records = dao.sets(workout.id).map(SetLog::record)
        val events = dao.pain(workout.id).map(PainRow::event)
        val lastActivity = maxOf(started, records.maxOfOrNull { it.loggedAt } ?: started,
            events.maxOfOrNull { it.createdAt } ?: started)
        return ActiveSession(workout.id, started, plan, at,
            store.target(cursor, plan, records, inputs), records, events,
            cursor.pendingReps?.unpack() ?: emptyList(), cursor.undoToken?.unpack(), cursor.awaitingPain,
            clock.instant() >= lastActivity.plus(EngineConfig.resumeConfirmationAfter), timer = cursor.timer())
    }

    private val snapshot = store.observe("Workout", "ActiveCursor", "SetLog", "PainRow", "ProfileRow",
        "EquipmentRow", "ScreeningRow", "ExercisePain", read = ::render)
    override val active: Flow<ActiveSession?> = snapshot.withRestExpiry(clock)

    override suspend fun start(variant: SessionVariant, swaps: Map<Int, String>, confirmedSameDay: Boolean) =
        startChecked(confirmedSameDay, swaps) { store.preview(variant) }

    suspend fun startChecked(confirmedSameDay: Boolean, swaps: Map<Int, String> = emptyMap(),
        onStart: (Long, SessionPreview, PlanInputs) -> Unit = { _, _, _ -> },
        build: (PlanInputs) -> SessionPreview?): StartResult = try {
        store.transaction {
            val inputs = store.inputs()
            val gate = store.data.healthRules.assess(inputs.screening).gate
            if (gate != TrainingGate.Open) return@transaction StartResult.GateClosed(gate)
            dao.cursor()?.let { return@transaction StartResult.AlreadyActive(it.sessionId) }
            val step = store.step()
            if (step != OnboardingStep.COMPLETE) return@transaction StartResult.OnboardingIncomplete(step)
            val day = java.time.LocalDate.now(clock)
            if (!confirmedSameDay && dao.trainedBetween(day.atStartOfDay(clock.zone).toInstant().toString(),
                    day.plusDays(1).atStartOfDay(clock.zone).toInstant().toString())) return@transaction StartResult.ConfirmSameDay
            var plan = build(inputs) ?: return@transaction StartResult.NoAllowedExercises
            if (plan.slots.isEmpty()) return@transaction StartResult.NoAllowedExercises
            for ((order, id) in swaps.toSortedMap()) {
                val replacement = store.planner.replacement(plan, order, id, inputs)
                    ?: return@transaction StartResult.InvalidSwap(order)
                plan = plan.replace(store.adjusted(replacement, plan.deload))
            }
            if (swaps.isNotEmpty()) plan = plan.copy(warmup = store.warmup(plan, inputs))
            plan = plan.copy(deloadOffer = null)
            val id = dao.insert(Workout(startedAt = clock.instant().toString(), type = plan.type, variant = plan.variant, plan = plan.pack(),
                plannedWorkSets = plan.slots.sumOf { it.plannedSets }))
            dao.insert(ActiveCursor(sessionId = id, position = initial(id, plan.slots.first(), plan.warmup != null).pack()))
            onStart(id, plan, inputs)
            StartResult.Started(id)
        }
    } catch (_: SQLiteException) { StartResult.SaveFailed }

    private fun initial(id: Long, slot: PlannedSlot, warmup: Boolean) =
        SetPosition(id, slot.order, warmup, 0, if (warmup) null else slot.clusterPattern?.let { 0 })

    private fun SessionPreview.replace(slot: PlannedSlot) =
        copy(slots = slots.map { if (it.order == slot.order) slot else it })

    private fun SessionPreview.nextSlot(at: SetPosition) =
        slots.firstOrNull { it.order > at.slotOrder }?.let { initial(at.sessionId, it, false) }

    private fun advance(at: SetPosition, slot: PlannedSlot, plan: SessionPreview): SetPosition? {
        val part = at.clusterPart
        return when {
            at.isWarmup && at.setIndex < requireNotNull(plan.warmup).ramp.lastIndex -> at.copy(setIndex = at.setIndex + 1)
            at.isWarmup -> at.copy(isWarmup = false, setIndex = 0, clusterPart = slot.clusterPattern?.let { 0 })
            part != null && part < requireNotNull(slot.clusterPattern).lastIndex -> at.copy(clusterPart = part + 1)
            at.setIndex + 1 < slot.plannedSets -> at.copy(setIndex = at.setIndex + 1, clusterPart = slot.clusterPattern?.let { 0 })
            else -> plan.nextSlot(at)
        }
    }

    private fun reject(cursor: ActiveCursor?, at: SetPosition): LogResult? = when {
        dao.logged(at.sessionId, at.pack()) -> LogResult.AlreadyLogged(at)
        cursor?.position != at.pack() -> LogResult.StalePosition(cursor?.position?.unpack())
        else -> null
    }

    private suspend fun write(block: () -> LogResult): LogResult = try {
        store.transaction(block)
    } catch (_: SQLiteException) { LogResult.Failed(LogFailure.SAVE_FAILED) }

    private suspend fun atPosition(at: SetPosition, action: (ActiveCursor, SessionPreview, PlannedSlot) -> LogResult) =
        write {
            val cursor = dao.cursor()
            reject(cursor, at)?.let { return@write it }
            val plan = dao.workout(at.sessionId).plan.unpack<SessionPreview>()
            action(requireNotNull(cursor), plan, plan.slots.single { it.order == at.slotOrder })
        }

    override suspend fun answerDrop(at: SetPosition, question: DropQuestion, choice: DropChoice) = atPosition(at) { cursor, plan, slot ->
        if (at.isWarmup || at.setIndex != 0 || (at.clusterPart ?: 0) != 0 || store.target(cursor, plan)?.dropQuestion != question)
            return@atPosition LogResult.Failed(LogFailure.WRONG_ACTION)
        val sets = if (choice == DropChoice.KEEP) question.keep.sets else question.lighter.sets
        val answer = DropAnswer(at, slot.exercise.id, question, choice)
        val changed = plan.replace(slot.copy(plannedSets = sets)).copy(dropAnswers = plan.dropAnswers + answer)
        dao.update(dao.workout(at.sessionId).copy(plan = changed.pack(), plannedWorkSets = changed.slots.sumOf { it.plannedSets }))
        dao.update(cursor.withoutUndo().copy(position = at.copy(revision = at.revision + 1).pack()))
        LogResult.Saved(at)
    }

    private enum class Action { NORMAL, WARMUP, PART, LAST }
    override suspend fun logSet(at: SetPosition, loadGrams: Int, reps: Int, rating: SetRating) =
        log(at, loadGrams, reps, rating, Action.NORMAL)
    override suspend fun logWarmup(at: SetPosition, loadGrams: Int, reps: Int) =
        log(at, loadGrams, reps, null, Action.WARMUP)
    override suspend fun logClusterPart(at: SetPosition, loadGrams: Int, reps: Int) =
        log(at, loadGrams, reps, null, Action.PART)
    override suspend fun finishCluster(at: SetPosition, loadGrams: Int, reps: Int, rating: SetRating) =
        log(at, loadGrams, reps, rating, Action.LAST)

    private suspend fun log(at: SetPosition, grams: Int, reps: Int, rating: SetRating?, action: Action) =
        atPosition(at) { cursor, plan, slot ->
            val expected = when {
                at.isWarmup -> Action.WARMUP
                at.clusterPart == null -> Action.NORMAL
                at.clusterPart == slot.clusterPattern?.lastIndex -> Action.LAST
                else -> Action.PART
            }
            val now = clock.instant()
            val error = when {
                cursor.awaitingPain -> LogFailure.PAIN_DECISION_REQUIRED
                expected != action -> LogFailure.WRONG_ACTION
                cursor.running(now) -> LogFailure.REST_RUNNING
                reps < 0 || (reps == 0 && at.clusterPart == null) -> LogFailure.INVALID_REPS
                grams != 0 && store.flexibleVisits && slot.exercise.id in EngineConfig.repsOnly -> LogFailure.INVALID_LOAD
                grams > 0 && slot.exercise.equipmentType == ASSISTED_STATION -> LogFailure.INVALID_LOAD
                grams < 0 && slot.exercise.loadType != LoadType.BODYWEIGHT -> LogFailure.INVALID_LOAD
                cursor.pendingLoad != null && grams != cursor.pendingLoad -> LogFailure.INVALID_LOAD
                !store.planner.canPerform(slot, store.inputs()) -> LogFailure.EXERCISE_UNAVAILABLE
                else -> null
            }
            if (error != null) return@atPosition LogResult.Failed(error)
            val parts = cursor.pendingReps?.unpack<List<Int>>().orEmpty() + reps
            val token = at.pack()
            // Keep the prescription independent of the owner's pending cluster entry.
            val suggested = if (action != Action.PART || store.flexibleVisits) {
                val inputs = store.inputs()
                store.target(cursor.copy(pendingLoad = null), store.pendingWarmup(plan, at, inputs), inputs = inputs)
            } else null
            if (action != Action.PART) {
                dao.insert(SetLog(sessionId = at.sessionId, token = token, exerciseId = slot.exercise.id,
                    equipmentId = slot.equipmentId, loadType = slot.exercise.loadType, loadGrams = grams,
                    reps = parts.pack(), rating = rating, estimatedRir = rating?.let(EngineConfig.estimatedRir::getValue),
                    status = SetStatus.DONE, loggedAt = now.toString(), suggestedLoadGrams = suggested?.loadGrams,
                    suggestedReps = suggested?.reps, reasonCode = suggested?.reason?.code))
            }
            val (kind, seconds) = when (action) {
                Action.PART -> TimerKind.CLUSTER_INTRA to requireNotNull(slot.intraClusterSeconds)
                Action.LAST -> TimerKind.CLUSTER_INTER to slot.restSeconds
                Action.WARMUP -> TimerKind.REST to EngineConfig.warmupRestSeconds
                Action.NORMAL -> TimerKind.REST to if (store.flexibleVisits) EngineConfig.workRestSeconds(rating) else slot.restSeconds
            }
            dao.put(LogReceipt(at.sessionId, token))
            dao.update(cursor.copy(position = advance(at, slot, plan)?.pack(),
                pendingReps = parts.pack().takeIf { action == Action.PART }, pendingLoad = grams.takeIf { action == Action.PART },
                timerKind = kind, endsAt = now.plusSeconds(seconds.toLong()).toString(),
                timerStartedAt = now.toString(), previousTimerStartedAt = cursor.timerStartedAt,
                undoToken = token, previousTimerKind = cursor.timerKind, previousEndsAt = cursor.endsAt,
                previousPendingLoad = cursor.pendingLoad, previousPendingReps = cursor.pendingReps))
            if (store.flexibleVisits && !at.isWarmup)
                store.retainCeiling(at.sessionId, slot.exercise.id, grams, suggested)
            LogResult.Saved(at)
        }

    override suspend fun undo(at: SetPosition) = write {
        val cursor = dao.cursor()
        val token = at.pack()
        if (cursor == null || cursor.undoToken != token || !cursor.running(clock.instant()))
            return@write LogResult.Failed(LogFailure.UNDO_EXPIRED)
        if (store.flexibleVisits && !at.isWarmup) {
            // A visit opened by an older client may still have only the set as evidence.
            val old = dao.sets(at.sessionId).firstOrNull { it.token == token }
            if (old != null) store.retainCeiling(at.sessionId, old.exerciseId, old.loadGrams)
        }
        dao.undoSet(at.sessionId, token)
        dao.forget(at.sessionId, token)
        dao.update(cursor.withoutUndo().copy(position = token, timerKind = cursor.previousTimerKind,
            timerStartedAt = cursor.previousTimerStartedAt,
            endsAt = cursor.previousEndsAt, pendingReps = cursor.previousPendingReps, pendingLoad = cursor.previousPendingLoad))
        LogResult.Saved(at)
    }

    private suspend fun changeSet(id: Long, change: (SetLog) -> LogResult?): LogResult = write {
        val cursor = dao.cursor()
        val record = dao.record(id)
        if (record == null) return@write LogResult.Failed(LogFailure.UNKNOWN_SET)
        val active = cursor?.sessionId == record.sessionId
        if (!active && (!store.flexibleVisits || dao.workout(record.sessionId).endedAt == null))
            return@write LogResult.Failed(LogFailure.UNKNOWN_SET)
        // Only a mutation needs to invalidate undo or rebuild the session summary.
        change(record)?.let { return@write it }
        if (active) {
            if (store.flexibleVisits && !record.token.unpack<SetPosition>().isWarmup)
                store.retainCeiling(record.sessionId, record.exerciseId, record.loadGrams, replaced = record.record())
            val updated = requireNotNull(cursor).withoutUndo()
            // The undo token is cleared by the first edit. Match both the originating
            // time and the latest row, even if two sets shared a clock tick.
            val rating = if (store.flexibleVisits && updated.timerKind == TimerKind.REST &&
                updated.timerStartedAt == record.loggedAt && updated.running(clock.instant()) &&
                dao.sets(record.sessionId).lastOrNull()?.id == id) dao.record(id)?.rating else null
            dao.update(if (rating == null || rating == record.rating) updated else updated.copy(
                endsAt = Instant.parse(record.loggedAt).plusSeconds(EngineConfig.workRestSeconds(rating).toLong()).toString()))
        } else reclose(record.sessionId)
        LogResult.Saved(record.token.unpack())
    }
    override suspend fun editSet(setId: Long, loadGrams: Int, reps: List<Int>, rating: SetRating) = changeSet(setId) { old ->
        val position = old.token.unpack<SetPosition>()
        val repsOnly = store.flexibleVisits && old.exerciseId in EngineConfig.repsOnly
        // Older clients submit zero for a hidden field. Never replace a historical load with it.
        val load = if (repsOnly) old.loadGrams else loadGrams
        val previous = old.reps.unpack<List<Int>>()
        when {
            old.status != SetStatus.DONE || position.isWarmup -> LogResult.Failed(LogFailure.WRONG_ACTION)
            repsOnly && loadGrams != 0 && loadGrams != old.loadGrams -> LogResult.Failed(LogFailure.INVALID_LOAD)
            !repsOnly && loadGrams > 0 && store.data.exercises.any { it.id == old.exerciseId && it.equipmentType == ASSISTED_STATION } ->
                LogResult.Failed(LogFailure.INVALID_LOAD)
            !repsOnly && loadGrams < 0 && old.loadType != LoadType.BODYWEIGHT -> LogResult.Failed(LogFailure.INVALID_LOAD)
            reps.size != previous.size || reps.any { it < 0 } || reps.singleOrNull() == 0 -> LogResult.Failed(LogFailure.INVALID_REPS)
            store.flexibleVisits && load == old.loadGrams && reps == previous && rating == old.rating -> LogResult.Saved(position)
            else -> {
                dao.update(old.copy(loadGrams = load, reps = reps.pack(), rating = rating, estimatedRir = EngineConfig.estimatedRir[rating]))
                null
            }
        }
    }
    override suspend fun deleteSet(setId: Long) = changeSet(setId) { dao.deleteSet(it.id); null }

    // Capture the outgoing exercise before a swap changes the saved plan.
    private fun ActiveCursor.partial(plan: SessionPreview): String? = pendingReps?.let {
        val point = requireNotNull(position).unpack<SetPosition>()
        val slot = plan.slots.single { it.order == point.slotOrder }
        PartialCluster(point, slot.exercise.id, requireNotNull(pendingLoad), it.unpack()).pack()
    }

    private fun savePartial(cursor: ActiveCursor, plan: SessionPreview) {
        val partial = cursor.partial(plan) ?: return
        dao.update(dao.workout(cursor.sessionId).copy(unfinishedCluster = partial))
    }

    private fun skipRemaining(at: SetPosition, slot: PlannedSlot, status: SetStatus, now: Instant) {
        val start = if (at.isWarmup) 0 else at.setIndex
        for (index in start until slot.plannedSets) {
            val point = at.copy(isWarmup = false, setIndex = index, clusterPart = null)
            dao.insert(SetLog(sessionId = at.sessionId, token = point.pack(), exerciseId = slot.exercise.id,
                equipmentId = slot.equipmentId, loadType = slot.exercise.loadType, loadGrams = null, reps = "[]",
                rating = null, estimatedRir = null, status = status, loggedAt = now.toString()))
        }
    }
    override suspend fun reportPain(at: SetPosition, area: BodyArea, noteFa: String?) = store.guardedTransaction(StorageAction.PAIN, emptyList()) {
        val cursor = dao.cursor()
        if (reject(cursor, at) != null) return@guardedTransaction emptyList()
        requireNotNull(cursor)
        val plan = dao.workout(at.sessionId).plan.unpack<SessionPreview>()
        if (!cursor.awaitingPain) {
            val now = clock.instant()
            val slot = plan.slots.single { it.order == at.slotOrder }
            dao.insert(PainRow(sessionId = at.sessionId, token = at.pack(), exerciseId = slot.exercise.id,
                area = area, noteFa = noteFa, createdAt = now.toString()))
            store.changePain(slot.exercise.id) { it.report(now) }
            savePartial(cursor, plan)
            skipRemaining(at, slot, SetStatus.SKIPPED_PAIN, now)
            dao.update(ActiveCursor(sessionId = at.sessionId, position = at.copy(revision = at.revision + 1).pack(), awaitingPain = true))
        }
        store.substitutes(plan, at.slotOrder, store.inputs())
    }

    override suspend fun swap(at: SetPosition, exerciseId: String) = atPosition(at) { cursor, plan, _ ->
        val inputs = store.inputs()
        val allowed = store.planner.replacement(plan, at.slotOrder, exerciseId, inputs)
            ?: return@atPosition LogResult.Failed(LogFailure.SUBSTITUTE_UNAVAILABLE)
        val adjusted = store.adjusted(allowed, plan.deload)
        val day = store.swapDay(inputs)
        val replacement = if (day == null) adjusted else day.fitSwap(plan.slots, adjusted,
            dao.sets(at.sessionId).map(SetLog::record), at)
            ?: return@atPosition LogResult.Failed(LogFailure.SUBSTITUTE_UNAVAILABLE)
        var changed = plan.replace(replacement)
        if (at.isWarmup) changed = changed.copy(warmup = store.warmup(changed, inputs))
        val point = when {
            at.isWarmup -> initial(at.sessionId, replacement, changed.warmup != null).copy(revision = at.revision + 1)
            at.setIndex >= replacement.plannedSets -> plan.nextSlot(at)
            else -> at.copy(revision = at.revision + 1, clusterPart = replacement.clusterPattern?.let { 0 })
        }
        val workout = dao.workout(at.sessionId)
        dao.update(workout.copy(plan = changed.pack(), plannedWorkSets = changed.slots.sumOf { it.plannedSets },
            unfinishedCluster = cursor.partial(plan) ?: workout.unfinishedCluster))
        // A running rest belongs to the logged set. Changing the upcoming
        // lift must leave both its deadline and the preceding undo intact.
        val next = if (store.flexibleVisits && cursor.running(clock.instant())) {
            val undo = cursor.undoToken?.unpack<SetPosition>()
            val retained = if (undo?.slotOrder == at.slotOrder) cursor.withoutUndo() else cursor
            retained.copy(position = point?.pack(), pendingLoad = null, pendingReps = null, awaitingPain = false)
        } else ActiveCursor(sessionId = at.sessionId, position = point?.pack())
        dao.update(next)
        LogResult.Saved(at)
    }
    override suspend fun skipSlot(at: SetPosition) = atPosition(at) { cursor, plan, slot ->
        savePartial(cursor, plan)
        if (!cursor.awaitingPain) skipRemaining(at, slot, SetStatus.SKIPPED, clock.instant())
        dao.update(ActiveCursor(sessionId = at.sessionId, position = plan.nextSlot(at)?.pack()))
        LogResult.Saved(at)
    }

    override suspend fun finish(): SessionSummary? = finishAt(clock.instant())

    suspend fun finishAt(end: Instant): SessionSummary? = store.guardedTransaction(StorageAction.FINISH, null) {
        val cursor = dao.cursor() ?: return@guardedTransaction dao.closed().firstOrNull()?.let(store::summary)
        val workout = dao.workout(cursor.sessionId)
        val plan = workout.plan.unpack<SessionPreview>()
        val closed = close(workout.copy(unfinishedCluster = cursor.partial(plan) ?: workout.unfinishedCluster), end, true)
        dao.clearCursor()
        store.summary(closed)
    }

    // Replay late history without finishing a return twice or touching a different live cursor.
    fun reclose(id: Long): Workout {
        val workout = dao.workout(id)
        return close(workout, Instant.parse(requireNotNull(workout.endedAt)), false)
    }

    private fun close(workout: Workout, end: Instant, finishing: Boolean): Workout {
        val records = dao.sets(workout.id).map(SetLog::record)
        val done = records.filter { !it.position.isWarmup && it.status == SetStatus.DONE }
        if (finishing) done.map { it.exerciseId }.distinct().forEach { id -> store.changePain(id, PainState::finishReturn) }
        val plan = workout.plan.unpack<SessionPreview>()
        val until = if (!store.flexibleVisits) end else listOfNotNull(
            end, Instant.parse(workout.startedAt), plan.lastEntryAt?.let(Instant::parse),
            records.maxOfOrNull { it.loggedAt }, dao.pain(workout.id).maxOfOrNull { Instant.parse(it.createdAt) },
            dao.extras().filter { it.sessionId == workout.id }.maxOfOrNull { Instant.parse(it.at) }
        ).max()
        // Load ceilings end with the visit.
        val closed = workout.copy(endedAt = until.toString(),
            plan = if (plan.loadCeilings.isEmpty()) workout.plan else plan.copy(loadCeilings = emptyMap()).pack(),
            status = if (done.size * 2 >= workout.plannedWorkSets) SessionStatus.COMPLETED else SessionStatus.INCOMPLETE)
        if (closed != workout) dao.update(closed)
        return closed
    }
}
