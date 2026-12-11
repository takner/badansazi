package tech.levian.body.engine

import java.time.LocalDate
import tech.levian.body.model.*

data class PlanInputs(
    val screening: HealthScreening,
    val equipment: List<Equipment>,
    val bodyweight: Boolean = true,
    val clusters: Boolean = true,
    val pain: Map<String, PainState> = emptyMap(),
    val missedTrainingDate: LocalDate? = null,
    /** Optional apparatus chosen for an exercise when the gym has several of the same type. */
    val selectedEquipment: Map<String, String> = emptyMap(),
)

private class Filters(val inputs: PlanInputs, val health: Assessment) {
    private val available = inputs.equipment.filter { it.available }.sortedBy { it.id }.groupBy { it.type }

    fun equipment(exercise: Exercise): Equipment? {
        val items = available[exercise.equipmentType].orEmpty()
        val selected = inputs.selectedEquipment[exercise.id] ?: return items.firstOrNull()
        return items.find { it.id == selected }
    }

    fun exclude(id: String, tags: Set<BioTag>, required: Set<String>): Reason? {
        if (BioTag.FLOOR_CONTACT in tags) return Reason(ReasonCode.FLOOR_CONTACT)
        val limit = BioTag.entries.firstOrNull { it in tags && it in health.forbidden }
        if (limit != null) return Reason(ReasonCode.MOVEMENT_LIMIT, listOf(ReasonArg.Limit(limit)))
        val missing = required.sorted().firstOrNull { it !in available }
        if (missing != null) return Reason(ReasonCode.MISSING_EQUIPMENT, listOf(ReasonArg.EquipmentType(missing)))
        return when (inputs.pain[id]?.status) {
            PainStatus.NEEDS_CHECK, PainStatus.SUSPENDED -> Reason(ReasonCode.PAIN_SUSPENSION)
            else -> null
        }
    }

    fun exclude(exercise: Exercise): Reason? {
        exclude(exercise.id, exercise.tags, exercise.requiredEquipmentTypes)?.let { return it }
        if (!inputs.bodyweight && exercise.loadType == LoadType.BODYWEIGHT) return Reason(ReasonCode.BODYWEIGHT_DISABLED)
        if (equipment(exercise) == null) {
            return Reason(ReasonCode.MISSING_EQUIPMENT, listOf(ReasonArg.EquipmentType(exercise.equipmentType)))
        }
        return null
    }
}

class Planner(private val catalog: List<Exercise>, private val rules: HealthRules) {
    private val byId = catalog.associateBy { it.id }

    init {
        require(byId.size == catalog.size)
        require(templates.values.flatten().all(byId::containsKey))
        require(catalog.all { it.substitutes.all(byId::containsKey) && it.equipmentType in it.requiredEquipmentTypes })
    }

    private fun openFilters(inputs: PlanInputs): Filters? {
        val health = rules.assess(inputs.screening)
        return if (health.gate == TrainingGate.Open) Filters(inputs, health) else null
    }

    private fun alternatives(exercise: Exercise, occupied: Set<String>, filters: Filters): List<Exercise> =
        (exercise.substitutes.map(byId::getValue) + catalog.filter { it.primaryMuscle == exercise.primaryMuscle })
            .distinctBy { it.id }.filter { it.id != exercise.id && it.id !in occupied && filters.exclude(it) == null }

    fun preview(type: SessionType, variant: SessionVariant, inputs: PlanInputs,
        history: List<SessionSummary> = emptyList()): SessionPreview? {
        val filters = openFilters(inputs) ?: return null
        val template = templates.getValue(type)
        val short = variant == SessionVariant.SHORT
        val rows = if (short) template.take(EngineConfig.shortSlots) else template
        // Reserve all requested originals so an earlier fallback cannot steal a later valid row.
        val occupied = rows.toMutableSet()
        val removed = mutableListOf<RemovedSlot>()
        val followUps = mutableListOf<PainFollowUp>()
        val slots = rows.mapIndexedNotNull { order, id ->
            val original = byId.getValue(id)
            val exclusion = filters.exclude(original)
            if (exclusion?.code == ReasonCode.PAIN_SUSPENSION) {
                val kind = if (inputs.pain.getValue(id).status == PainStatus.SUSPENDED)
                    PainFollowUpKind.DISCUSS_REPEATED_PAIN_WITH_CLINICIAN else PainFollowUpKind.ASK_IF_STILL_IN_PAIN
                followUps += PainFollowUp(order, id, kind)
            }
            val actual = if (exclusion == null) original else alternatives(original, occupied, filters).firstOrNull()
            if (actual == null) {
                removed += RemovedSlot(order, id, requireNotNull(exclusion))
                null
            } else {
                occupied += actual.id
                slot(type, variant, order, actual, filters)
            }
        }
        return SessionPreview(type, variant, slots, removed, filters.health.notices,
            if (short) EngineConfig.shortMinutes else EngineConfig.fullMinutes, inputs.missedTrainingDate,
            slots.firstOrNull()?.let { warmup(it, filters, history) }, followUps)
    }

    /** Restored live slots can still drive actions, including substitutions indexed by template order. */
    fun recognizesSlot(type: SessionType, slot: PlannedSlot): Boolean =
        slot.order in templates.getValue(type).indices && byId[slot.exercise.id] == slot.exercise

    fun canPerform(slot: PlannedSlot, inputs: PlanInputs): Boolean {
        val filters = openFilters(inputs) ?: return false
        return filters.exclude(slot.exercise) == null &&
            inputs.equipment.any { it.id == slot.equipmentId && it.available && it.type == slot.exercise.equipmentType } &&
            (slot.clusterPattern == null || (inputs.clusters && filters.health.allowClustersAndLoadIncrease))
    }

    fun substitutes(plan: SessionPreview, order: Int, inputs: PlanInputs): List<Exercise> {
        val filters = openFilters(inputs) ?: return emptyList()
        return alternatives(plan, order, filters)
    }

    private fun alternatives(plan: SessionPreview, order: Int, filters: Filters): List<Exercise> {
        val current = plan.slots.find { it.order == order } ?: return emptyList()
        val exercise = byId[current.exercise.id] ?: return emptyList()
        return alternatives(exercise, plan.slots.map { it.exercise.id }.toSet(), filters)
    }

    /** Re-check the selection immediately before accepting a preview or in-session swap. */
    fun replacement(plan: SessionPreview, order: Int, id: String, inputs: PlanInputs): PlannedSlot? {
        val filters = openFilters(inputs) ?: return null
        val actual = alternatives(plan, order, filters).find { it.id == id } ?: return null
        return slot(plan.type, plan.variant, order, actual, filters)
    }

    private fun slot(type: SessionType, variant: SessionVariant, order: Int, actual: Exercise, filters: Filters): PlannedSlot {
        val original = templates.getValue(type)[order]
        val cluster = order == 0 && actual.clusterEligible && filters.inputs.clusters && filters.health.allowClustersAndLoadIncrease
        val short = variant == SessionVariant.SHORT
        val sets = when {
            cluster && short -> EngineConfig.shortClusterSets
            cluster -> EngineConfig.clusterSets
            short && order > 0 -> EngineConfig.shortAccessorySets
            else -> EngineConfig.ordinarySets
        }
        val reason = when {
            actual.id != original -> Reason(ReasonCode.SUBSTITUTED, listOf(ReasonArg.ExerciseId(original)))
            short -> Reason(ReasonCode.SHORT_SESSION)
            else -> Reason(ReasonCode.PLANNED)
        }
        return PlannedSlot(order, actual, requireNotNull(filters.equipment(actual)).id, sets,
            EngineConfig.clusterPattern.takeIf { cluster }, if (cluster) EngineConfig.interClusterSeconds else normalRest(actual.id),
            EngineConfig.intraClusterSeconds.takeIf { cluster }, reason)
    }

    fun warmup(plan: SessionPreview, inputs: PlanInputs, history: List<SessionSummary>): WarmupPlan? {
        val filters = openFilters(inputs) ?: return null
        return plan.slots.firstOrNull()?.let { warmup(it, filters, history) }
    }

    fun warmupForLoad(plan: SessionPreview, inputs: PlanInputs, grams: Int?): WarmupPlan? {
        val filters = openFilters(inputs) ?: return null
        val slot = plan.slots.firstOrNull() ?: return null
        if (!canPerform(slot, inputs)) return null
        return ramp(slot, filters, grams)
    }

    private fun warmup(slot: PlannedSlot, filters: Filters, history: List<SessionSummary>): WarmupPlan? {
        val exercise = byId[slot.exercise.id] ?: return null
        if (exercise != slot.exercise || filters.exclude(exercise) != null) return null
        if (slot.clusterPattern != null && (!filters.inputs.clusters || !filters.health.allowClustersAndLoadIncrease)) return null
        val gear = filters.equipment(exercise)?.takeIf { it.id == slot.equipmentId } ?: return null
        val working = workTarget(slot, 0, slot.clusterPattern?.let { 0 }, history, gear, filters.inputs.pain[exercise.id])
        return ramp(slot, filters, working?.loadGrams)
    }

    private fun ramp(slot: PlannedSlot, filters: Filters, grams: Int?): WarmupPlan? {
        val gear = filters.inputs.equipment.singleOrNull { it.id == slot.equipmentId } ?: return null
        val activities = warmupMovements.filter { filters.exclude(it.id, it.tags, it.equipment) == null }.map { it.activity }
        return WarmupPlan(slot, activities, EngineConfig.cardioMinutes, rampTargets(slot.exercise, grams, gear))
    }
}

private data class WarmupMovement(
    val activity: WarmupActivity, val id: String, val tags: Set<BioTag>, val equipment: Set<String>,
)

private val warmupMovements = listOf(
    WarmupMovement(WarmupActivity.TREADMILL_WALK, "treadmill_walk", emptySet(), setOf("treadmill")),
    WarmupMovement(WarmupActivity.STATIONARY_BIKE, "stationary_bike", setOf(BioTag.DEEP_KNEE), setOf("bike")),
    WarmupMovement(WarmupActivity.STANDING_MARCH, "standing_march", emptySet(), emptySet()),
)
