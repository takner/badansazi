package tech.levian.body.testing

import tech.levian.body.contract.withRestExpiry
import tech.levian.body.contract.SessionController
import tech.levian.body.model.*

private fun initialPosition(id: Long, slot: PlannedSlot, warmup: Boolean) =
    SetPosition(id, slot.order, warmup, 0, if (!warmup && slot.clusterPattern != null) 0 else null)

private fun ActiveSession.nextSlot(): SetPosition? {
    val slot = preview.slots.firstOrNull { it.order > requireNotNull(position).slotOrder } ?: return null
    return initialPosition(id, slot, false)
}

private fun ActiveSession.advance(): SetPosition? {
    val at = requireNotNull(position)
    val slot = requireNotNull(currentSlot)
    if (at.isWarmup) {
        return if (at.setIndex < UpperA.warmupReps.lastIndex) at.copy(setIndex = at.setIndex + 1)
        else at.copy(setIndex = 0, isWarmup = false, clusterPart = slot.clusterPattern?.let { 0 })
    }
    val part = at.clusterPart
    if (part != null && part < requireNotNull(slot.clusterPattern).lastIndex)
        return at.copy(clusterPart = part + 1)
    if (at.setIndex + 1 < slot.plannedSets) return at.copy(setIndex = at.setIndex + 1, clusterPart = slot.clusterPattern?.let { 0 })
    return nextSlot()
}

private fun Snapshot.target(session: ActiveSession, partialLoad: Int? = null): SetTarget? {
    val at = session.position ?: return null
    val slot = requireNotNull(session.currentSlot)
    val latest = history.firstOrNull { past -> past.records.any { it.isWorkingSetOf(slot) } }
    val index = if (at.isWarmup) 0 else at.setIndex
    val record = latest?.records?.find { it.isWorkingSetOf(slot) && it.position.setIndex == index }
    if (at.isWarmup) {
        val gear = equipment.find { it.id == slot.equipmentId }
        val desired = record?.loadGrams?.let { it.toLong() * UpperA.warmupPercent[at.setIndex] / 100 }
        val grams = if (desired != null && gear != null) availableLoads(gear).lastOrNull { it <= desired } else null
        return SetTarget(grams, UpperA.warmupReps[at.setIndex], null, Reason(if (grams == null) ReasonCode.LIGHT_WARMUP else ReasonCode.WARMUP))
    }
    val part = at.clusterPart
    val reps = if (part != null) requireNotNull(slot.clusterPattern)[part]
        else record?.reps?.singleOrNull() ?: slot.exercise.repMin
    val previous = session.records.lastOrNull { it.isWorkingSetOf(slot) }
    val reason = when {
        record != null -> ReasonCode.LAST_COMPARABLE_SET
        previous != null -> ReasonCode.PREVIOUS_SET_THIS_SESSION
        else -> ReasonCode.FIRST_LOG
    }
    return SetTarget(partialLoad ?: record?.loadGrams ?: previous?.loadGrams, reps, slot.clusterPattern, Reason(reason))
}

internal class FakeSession(private val store: FakeStore) : SessionController {
    override val active = store.read { it.session?.copy(timer = it.timer) }.withRestExpiry(store.clock)

    override suspend fun start(variant: SessionVariant, swaps: Map<Int, String>, confirmedSameDay: Boolean) = store.transaction { state ->
        val gate = state.screening.gate()
        if (gate != TrainingGate.Open) return@transaction StartResult.GateClosed(gate)
        state.session?.let { return@transaction StartResult.AlreadyActive(it.id) }
        val step = state.onboarding.currentStep
        if (step != OnboardingStep.COMPLETE) return@transaction StartResult.OnboardingIncomplete(step)
        val today = java.time.LocalDate.now(store.clock)
        if (!confirmedSameDay && state.history.any { it.endedAt.atZone(store.clock.zone).toLocalDate() == today })
            return@transaction StartResult.ConfirmSameDay
        val plan = requireNotNull(state.preview(variant))
        if (plan.slots.isEmpty()) return@transaction StartResult.NoAllowedExercises
        var slots = plan.slots
        for ((order, id) in swaps.toSortedMap()) {
            val alternative = state.substitutes(slots, order).find { it.id == id }
                ?: return@transaction StartResult.InvalidSwap(order)
            slots = slots.map { if (it.order == order) state.slot(order, alternative, variant) else it }
        }
        val id = store.id()
        val session = ActiveSession(id, store.clock.instant(), plan.copy(slots = slots), initialPosition(id, slots.first(), true),
            null, emptyList(), emptyList(), emptyList(), null, false)
        store.state.value = state.copy(session = session.copy(target = state.target(session)), timer = TimerState.Idle, undo = null)
        StartResult.Started(id)
    }

    /** Applied before any action can mutate the rendered slot. */
    private fun Snapshot.reject(at: SetPosition): LogResult? = when {
        at in logged -> LogResult.AlreadyLogged(at)
        session?.position != at -> LogResult.StalePosition(session?.position)
        else -> null
    }

    private enum class Action { NORMAL, WARMUP, PART, LAST_PART }
    override suspend fun logSet(at: SetPosition, loadGrams: Int, reps: Int, rating: SetRating) =
        log(Action.NORMAL, at, loadGrams, reps, rating)
    override suspend fun logWarmup(at: SetPosition, loadGrams: Int, reps: Int) =
        log(Action.WARMUP, at, loadGrams, reps, null)
    override suspend fun logClusterPart(at: SetPosition, loadGrams: Int, reps: Int) =
        log(Action.PART, at, loadGrams, reps, null)
    override suspend fun finishCluster(at: SetPosition, loadGrams: Int, reps: Int, rating: SetRating) =
        log(Action.LAST_PART, at, loadGrams, reps, rating)

    private fun log(action: Action, at: SetPosition, grams: Int, reps: Int, rating: SetRating?): LogResult = store.transaction { state ->
        state.reject(at)?.let { return@transaction it }
        val session = requireNotNull(state.session)
        val slot = requireNotNull(session.currentSlot)
        val expected = when {
            at.isWarmup -> Action.WARMUP
            at.clusterPart == null -> Action.NORMAL
            at.clusterPart == slot.clusterPattern?.lastIndex -> Action.LAST_PART
            else -> Action.PART
        }
        val now = store.clock.instant()
        val failure = when {
            session.awaitingPainDecision -> LogFailure.PAIN_DECISION_REQUIRED
            action != expected -> LogFailure.WRONG_ACTION
            state.timer.runningAt(now) -> LogFailure.REST_RUNNING
            reps < 0 || (reps == 0 && at.clusterPart == null) -> LogFailure.INVALID_REPS
            grams < 0 && slot.exercise.loadType != LoadType.BODYWEIGHT -> LogFailure.INVALID_LOAD
            session.pendingClusterReps.isNotEmpty() && grams != session.target?.loadGrams -> LogFailure.INVALID_LOAD
            state.failNextLog -> LogFailure.SAVE_FAILED
            else -> null
        }
        if (failure != null) {
            if (failure == LogFailure.SAVE_FAILED) store.state.value = state.copy(failNextLog = false)
            return@transaction LogResult.Failed(failure)
        }
        val parts = session.pendingClusterReps + reps
        val records = if (action == Action.PART) session.records else session.records +
            SetRecord(store.id(), at, slot.exercise.id, slot.equipmentId, slot.exercise.loadType, grams,
                parts, rating, rating?.let(UpperA.rir::getValue), SetStatus.DONE, now)
        val kind = when (action) {
            Action.PART -> TimerKind.CLUSTER_INTRA
            Action.LAST_PART -> TimerKind.CLUSTER_INTER
            else -> TimerKind.REST
        }
        val seconds = when (action) {
            Action.PART -> requireNotNull(slot.intraClusterSeconds)
            Action.WARMUP -> UpperA.warmupRest
            else -> slot.restSeconds
        }
        val next = session.copy(records = records, position = session.advance(), undoPosition = at,
            pendingClusterReps = if (action == Action.PART) parts else emptyList())
        store.state.value = state.copy(
            session = next.copy(target = state.target(next, grams.takeIf { action == Action.PART })),
            logged = state.logged + at, timer = TimerState.Running(kind, now.plusSeconds(seconds.toLong()), now),
            undo = UndoFrame(session, state.timer),
        )
        LogResult.Saved(at)
    }

    override suspend fun undo(at: SetPosition): LogResult = store.transaction { state ->
        val frame = state.undo
        if (frame == null || state.session?.undoPosition != at || !state.timer.runningAt(store.clock.instant()))
            return@transaction LogResult.Failed(LogFailure.UNDO_EXPIRED)
        store.state.value = state.copy(session = frame.session.copy(undoPosition = null), timer = frame.timer,
            logged = state.logged - at, undo = null)
        LogResult.Saved(at)
    }

    override suspend fun editSet(setId: Long, loadGrams: Int, reps: List<Int>, rating: SetRating) =
        changeRecord(setId) { old ->
            if (old.status != SetStatus.DONE || old.position.isWarmup) return@changeRecord LogFailure.WRONG_ACTION to null
            if (reps.size != old.reps.size || reps.any { it < 0 } || (reps.size == 1 && reps.first() == 0))
                return@changeRecord LogFailure.INVALID_REPS to null
            if (loadGrams < 0 && old.loadType != LoadType.BODYWEIGHT) return@changeRecord LogFailure.INVALID_LOAD to null
            null to old.copy(loadGrams = loadGrams, reps = reps.toList(), rating = rating, estimatedRir = UpperA.rir[rating])
        }

    override suspend fun deleteSet(setId: Long) = changeRecord(setId) { null to null }

    private fun changeRecord(id: Long, change: (SetRecord) -> Pair<LogFailure?, SetRecord?>): LogResult = store.transaction { state ->
        val session = state.session ?: return@transaction LogResult.Failed(LogFailure.UNKNOWN_SET)
        val old = session.records.find { it.id == id } ?: return@transaction LogResult.Failed(LogFailure.UNKNOWN_SET)
        val (error, new) = change(old)
        if (error != null) return@transaction LogResult.Failed(error)
        val records = session.records.mapNotNull { if (it.id == id) new else it }
        val updated = session.copy(records = records, undoPosition = null)
        val pendingLoad = session.target?.loadGrams.takeIf { session.pendingClusterReps.isNotEmpty() }
        val target = if (session.awaitingPainDecision) null else state.target(updated, pendingLoad)
        store.state.value = state.copy(session = updated.copy(target = target), undo = null)
        LogResult.Saved(old.position)
    }

    private fun skipped(session: ActiveSession, status: SetStatus): List<SetRecord> {
        val at = requireNotNull(session.position)
        val slot = requireNotNull(session.currentSlot)
        val from = if (at.isWarmup) 0 else at.setIndex
        return (from until slot.plannedSets).map { index ->
            SetRecord(store.id(), at.copy(isWarmup = false, setIndex = index, clusterPart = null),
                slot.exercise.id, slot.equipmentId, slot.exercise.loadType, null, emptyList(), null, null, status, store.clock.instant())
        }
    }

    override suspend fun reportPain(at: SetPosition, area: BodyArea, noteFa: String?): List<Exercise> = store.transaction { state ->
        if (state.reject(at) != null) return@transaction emptyList()
        val session = requireNotNull(state.session)
        if (session.awaitingPainDecision) return@transaction state.substitutes(session.preview.slots, at.slotOrder)
        val pain = PainEvent(at, requireNotNull(session.currentSlot).exercise.id, area, noteFa, store.clock.instant())
        val updated = session.copy(records = session.records + skipped(session, SetStatus.SKIPPED_PAIN),
            painEvents = session.painEvents + pain, awaitingPainDecision = true, pendingClusterReps = emptyList(),
            position = at.copy(revision = at.revision + 1), undoPosition = null, target = null)
        val new = state.copy(session = updated, timer = TimerState.Idle, undo = null)
        store.state.value = new
        new.substitutes(updated.preview.slots, at.slotOrder)
    }

    override suspend fun swap(at: SetPosition, exerciseId: String): LogResult = store.transaction { state ->
        state.reject(at)?.let { return@transaction it }
        val session = requireNotNull(state.session)
        val alternative = state.substitutes(session.preview.slots, at.slotOrder).find { it.id == exerciseId }
            ?: return@transaction LogResult.Failed(LogFailure.SUBSTITUTE_UNAVAILABLE)
        val replacement = state.slot(at.slotOrder, alternative, session.preview.variant)
        val slots = session.preview.slots.map { if (it.order == at.slotOrder) replacement else it }
        val point = at.copy(clusterPart = if (at.isWarmup) null else replacement.clusterPattern?.let { 0 }, revision = at.revision + 1)
        val next = session.copy(preview = session.preview.copy(slots = slots), awaitingPainDecision = false,
            position = if (!at.isWarmup && at.setIndex >= replacement.plannedSets) session.nextSlot() else point,
            undoPosition = null, pendingClusterReps = emptyList())
        store.state.value = state.copy(session = next.copy(target = state.target(next)), timer = TimerState.Idle, undo = null)
        LogResult.Saved(at)
    }

    override suspend fun skipSlot(at: SetPosition): LogResult = store.transaction { state ->
        state.reject(at)?.let { return@transaction it }
        val session = requireNotNull(state.session)
        val extra = if (session.awaitingPainDecision) emptyList() else skipped(session, SetStatus.SKIPPED)
        val next = session.copy(position = session.nextSlot(), records = session.records + extra,
            awaitingPainDecision = false, undoPosition = null, pendingClusterReps = emptyList())
        store.state.value = state.copy(session = next.copy(target = state.target(next)), timer = TimerState.Idle, undo = null)
        LogResult.Saved(at)
    }

    override suspend fun finish(): SessionSummary? = store.transaction { state ->
        val session = state.session ?: return@transaction state.history.firstOrNull()
        val planned = session.preview.slots.sumOf { it.plannedSets }
        val done = session.records.count { !it.position.isWarmup && it.status == SetStatus.DONE }
        val partial = session.pendingClusterReps.takeIf { it.isNotEmpty() }?.let { reps ->
            PartialCluster(requireNotNull(session.position), requireNotNull(session.currentSlot).exercise.id,
                requireNotNull(session.target?.loadGrams), reps)
        }
        val summary = SessionSummary(session.id, session.preview.type, session.preview.variant,
            if (done * 2 >= planned) SessionStatus.COMPLETED else SessionStatus.INCOMPLETE,
            session.startedAt, store.clock.instant(), planned, session.records, session.painEvents, partial)
        store.state.value = state.copy(history = listOf(summary) + state.history, session = null, timer = TimerState.Idle, undo = null)
        summary
    }
}
