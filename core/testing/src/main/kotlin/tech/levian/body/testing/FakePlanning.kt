package tech.levian.body.testing

import tech.levian.body.engine.setsByMuscle
import tech.levian.body.engine.missedWeekProgress
import java.time.LocalDate
import tech.levian.body.contract.*
import tech.levian.body.model.*

private fun HealthScreening.conditions() = answers.conditions.filterValues { it != HealthAnswer.NO }.keys
private fun HealthScreening.unassessed() = if (specialistAssessmentCurrent) emptySet() else conditions()

internal fun HealthScreening.gate(): TrainingGate {
    val flags = answers.redFlags.filterValues { it != HealthAnswer.NO }.keys
    val pregnancy = HealthTag.PREGNANCY in conditions()
    if (clearanceDate == null && (flags.isNotEmpty() || pregnancy)) return TrainingGate.Blocked(flags, pregnancy)
    if (!answers.complete) return TrainingGate.NeedsScreening
    if (!specialistAssessmentCurrent &&
        (answers.relatedSurgery != HealthAnswer.NO || answers.currentPain != HealthAnswer.NO)) {
        return TrainingGate.NeedsSpecialistLimits(unassessed(), answers.currentPain != HealthAnswer.NO,
            answers.relatedSurgery != HealthAnswer.NO)
    }
    val pending = unassessed()
    return if (pending.isEmpty()) TrainingGate.Open else TrainingGate.NeedsSpecialistLimits(pending)
}

private fun Snapshot.withAnswers(answers: HealthAnswers): Snapshot {
    if (screening.answers == answers) return copy(onboarding = onboarding.copy(health = OnboardingAnswer.Health(answers)))
    return copy(onboarding = onboarding.copy(health = OnboardingAnswer.Health(answers)),
        screening = screening.copy(answers = answers, clearanceDate = null, specialistAssessmentCurrent = false))
}

internal class FakeOnboarding(private val store: FakeStore) : OnboardingRepository {
    override val state = store.read { it.onboarding }
    override suspend fun save(step: OnboardingAnswer) = store.transaction { snapshot ->
        val old = snapshot.onboarding
        store.state.value = when (step) {
            is OnboardingAnswer.Disclaimer -> snapshot.copy(onboarding = old.copy(disclaimer = step))
            is OnboardingAnswer.Profile -> snapshot.copy(onboarding = old.copy(profile = step))
            is OnboardingAnswer.Health -> snapshot.withAnswers(step.answers)
            is OnboardingAnswer.Gym -> snapshot.copy(equipment = step.items, onboarding = old.copy(gym = step))
            is OnboardingAnswer.TrainingStyle -> snapshot.copy(onboarding = old.copy(style = step))
            is OnboardingAnswer.Schedule -> snapshot.copy(onboarding = old.copy(schedule = step))
        }
    }
}

internal class FakeHealth(private val store: FakeStore) : HealthRepository {
    override val screening = store.read { it.screening }
    override val gate = store.read { it.screening.gate() }
    override val needsAssessment = store.read { it.screening.unassessed() }
    override suspend fun update(answers: HealthAnswers) = store.transaction { store.state.value = it.withAnswers(answers) }
    override suspend fun setMovementLimits(limits: Set<BioTag>, fromSpecialist: Boolean, noteFa: String?) =
        store.transaction {
            val updated = it.screening.limits.filterNot { limit -> limit.fromSpecialist == fromSpecialist } +
                MovementLimits(limits, fromSpecialist, noteFa)
            store.state.value = it.copy(screening = it.screening.copy(limits = updated,
                specialistAssessmentCurrent = fromSpecialist || it.screening.specialistAssessmentCurrent))
        }
    override suspend fun confirmClearance(date: LocalDate) = store.transaction {
        store.state.value = it.copy(screening = it.screening.copy(clearanceDate = date))
    }
}

internal class FakeEquipment(private val store: FakeStore) : EquipmentRepository {
    override val equipment = store.read { it.equipment }
    override suspend fun update(item: Equipment) = store.transaction {
        val items = it.equipment.filterNot { old -> old.id == item.id } + item
        store.state.value = it.copy(equipment = items, onboarding = it.onboarding.copy(gym = it.onboarding.gym?.copy(items = items)))
    }
    override fun loadStep(equipmentId: String, fromGrams: Int, up: Boolean): Int? {
        val gear = store.state.value.equipment.find { it.id == equipmentId } ?: return null
        val loads = availableLoads(gear)
        return if (up) loads.firstOrNull { it > fromGrams } else loads.lastOrNull { it < fromGrams }
    }
}

internal fun Snapshot.exclusion(exercise: Exercise): Reason? {
    if (BioTag.FLOOR_CONTACT in exercise.tags) return Reason(ReasonCode.FLOOR_CONTACT)
    for (limit in screening.limits) {
        val tag = limit.tags.firstOrNull { it in exercise.tags }
        if (tag != null) return Reason(ReasonCode.MOVEMENT_LIMIT, listOf(ReasonArg.Limit(tag)))
    }
    for (type in exercise.requiredEquipmentTypes) {
        if (equipment.none { it.type == type && it.available }) {
            return Reason(ReasonCode.MISSING_EQUIPMENT, listOf(ReasonArg.EquipmentType(type)))
        }
    }
    if (onboarding.style?.bodyweight == false && exercise.loadType == LoadType.BODYWEIGHT)
        return Reason(ReasonCode.BODYWEIGHT_DISABLED)
    if (session?.painEvents.orEmpty().any { it.exerciseId == exercise.id } ||
        history.firstOrNull { past -> past.records.any { it.exerciseId == exercise.id } }?.painEvents.orEmpty().any { it.exerciseId == exercise.id })
        return Reason(ReasonCode.PAIN_SUSPENSION)
    return null
}

internal fun Snapshot.alternatives(exercise: Exercise, occupied: Set<String>): List<Exercise> {
    if (screening.gate() != TrainingGate.Open) return emptyList()
    return (exercise.substitutes.mapNotNull(UpperA::exercise) + UpperA.catalog.filter { it.primaryMuscle == exercise.primaryMuscle })
        .distinctBy { it.id }.filter { it.id != exercise.id && it.id !in occupied && exclusion(it) == null }
}

internal fun Snapshot.slot(order: Int, exercise: Exercise, variant: SessionVariant): PlannedSlot {
    val gear = equipment.first { it.available && it.type == exercise.equipmentType }
    return UpperA.slot(order, exercise, gear.id, variant, onboarding.style?.clusters != false)
}

internal fun Snapshot.preview(variant: SessionVariant): SessionPreview? {
    if (screening.gate() != TrainingGate.Open) return null
    val short = variant == SessionVariant.SHORT
    val requested = if (short) UpperA.originals.take(3) else UpperA.originals
    val occupied = requested.map { it.id }.toMutableSet()
    val removed = mutableListOf<RemovedSlot>()
    val slots = requested.mapIndexedNotNull { order, original ->
        val reason = exclusion(original)
        val actual = if (reason == null) original else alternatives(original, occupied).firstOrNull()
        if (actual == null) {
            removed += RemovedSlot(order, original.id, requireNotNull(reason))
            null
        } else {
            occupied += actual.id
            slot(order, actual, variant)
        }
    }
    val notices = buildList {
        add(HealthNotice.UNREVIEWED_RULES)
        if (screening.conditions().any { it == HealthTag.DIABETES || it == HealthTag.GLUCOSE_LOWERING_MED })
            add(HealthNotice.DISCUSS_FASTING_WITH_CLINICIAN)
    }
    return SessionPreview(SessionType.UPPER_A, variant, slots, removed, notices, if (short) 25..25 else 55..70)
}

internal fun Snapshot.substitutes(slots: List<PlannedSlot>, order: Int): List<Exercise> {
    val exercise = slots.find { it.order == order }?.exercise ?: return emptyList()
    return alternatives(exercise, slots.map { it.exercise.id }.toSet())
}

internal class FakePlan(private val store: FakeStore) : PlanRepository {
    private var previewVariant: SessionVariant? = null
    private fun Snapshot.defaultVariant() =
        if ((onboarding.profile?.durationMinutes ?: 60) < 55) SessionVariant.SHORT else SessionVariant.FULL

    override val next = store.read { snapshot ->
        val plan = snapshot.preview(snapshot.defaultVariant()) ?: return@read null
        val date = snapshot.missedDate ?: return@read plan
        val today = LocalDate.now(store.clock)
        val since = requireNotNull(snapshot.onboarding.disclaimer).acceptedAt.atZone(store.clock.zone).toLocalDate()
        val week = missedWeekProgress(today, since, requireNotNull(snapshot.onboarding.schedule),
            snapshot.history.map { it.endedAt.atZone(store.clock.zone).toLocalDate() }, emptyList(),
            plan.type, { _, _ -> snapshot.preview(SessionVariant.FULL)!!.slots.setsByMuscle() }, emptyMap())
        plan.copy(missedTrainingDate = date, missedWeek = week)
    }
    override suspend fun preview(variant: SessionVariant) = store.transaction {
        previewVariant = variant
        it.preview(variant)
    }
    override suspend fun substitutes(type: SessionType, slotOrder: Int): List<Exercise> =
        substitutes(type, slotOrder, emptyMap())
    override suspend fun substitutes(type: SessionType, slotOrder: Int, swaps: Map<Int, String>): List<Exercise> {
        if (type != SessionType.UPPER_A) return emptyList()
        return store.transaction { state ->
            val activeSlots = state.session?.preview?.slots
            val baseSlots = activeSlots ?: state.preview(previewVariant ?: state.defaultVariant())?.slots.orEmpty()
            val effectiveSlots = if (activeSlots == null && swaps.isNotEmpty()) {
                baseSlots.map { slot ->
                    val swapped = swaps[slot.order]?.let(UpperA::exercise)
                    if (swapped != null) slot.copy(exercise = swapped) else slot
                }
            } else baseSlots
            state.substitutes(effectiveSlots, slotOrder)
        }
    }
}
