package tech.levian.body.engine

import tech.levian.body.model.*

data class PlanInputs(
    val screening: HealthScreening,
    val equipment: List<Equipment>,
    val bodyweight: Boolean = true,
    val clusters: Boolean = false,
    val pain: Map<String, PainState> = emptyMap(),
    /** Optional apparatus chosen for an exercise when the gym has several of the same type. */
    val selectedEquipment: Map<String, String> = emptyMap(),
    val focus: Set<Muscle> = emptySet(),
    val web: Boolean = false,
    val disabledMuscles: Set<BodyMuscle> = emptySet(),
    val excludedLifts: Set<String> = emptySet(),
    val timedWork: List<Pair<java.time.Instant, String>> = emptyList(),
)

internal class Filters(val inputs: PlanInputs, val health: Assessment) {
    private val available = inputs.equipment.filter { it.available }.sortedBy { it.id }.groupBy { it.type }

    fun equipment(exercise: Exercise): Equipment? {
        val items = available[exercise.equipmentType].orEmpty()
        val selected = inputs.selectedEquipment[exercise.id] ?: return items.firstOrNull()
        return items.find { it.id == selected }
    }

    fun exclude(id: String, tags: Set<BioTag>, required: Set<String>, careful: Careful? = null): Reason? {
        if (BioTag.FLOOR_CONTACT in tags) return Reason(ReasonCode.FLOOR_CONTACT)
        if (inputs.web && careful != null) return Reason(ReasonCode.NO_ALLOWED_SUBSTITUTE, listOf(ReasonArg.Caution(careful)))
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
        if (health.gate != TrainingGate.Open) return Reason(ReasonCode.NO_ALLOWED_SUBSTITUTE)
        exclude(exercise.id, exercise.tags, exercise.requiredEquipmentTypes, exercise.careful)?.let { return it }
        if (inputs.web && (exercise.muscle in inputs.disabledMuscles || exercise.id in inputs.excludedLifts)) return Reason(ReasonCode.NO_ALLOWED_SUBSTITUTE)
        if (!inputs.bodyweight && exercise.loadType == LoadType.BODYWEIGHT) return Reason(ReasonCode.BODYWEIGHT_DISABLED)
        if (equipment(exercise) == null) {
            return Reason(ReasonCode.MISSING_EQUIPMENT, listOf(ReasonArg.EquipmentType(exercise.equipmentType)))
        }
        return null
    }
}

class Planner(private val catalog: List<Exercise>, private val rules: HealthRules,
    private val placeChoices: (Int) -> List<String>? = { null },
) {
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
        (exercise.substitutes.map(byId::getValue) + catalog.filter { !it.dayOnly && it.primaryMuscle == exercise.primaryMuscle })
            .distinctBy { it.id }.filter { !it.dayOnly && it.id != exercise.id && it.id !in occupied && filters.exclude(it) == null }

    fun preview(type: SessionType, variant: SessionVariant, inputs: PlanInputs,
        history: List<SessionSummary> = emptyList()): SessionPreview? {
        if (type !in templates) return null
        val filters = openFilters(inputs) ?: return null
        val plan = basePlan(type, variant, inputs, filters, history)
        if (inputs.focus.isEmpty() || variant == SessionVariant.SHORT || !filters.health.allowClustersAndLoadIncrease) return plan
        val cycle = splitCycle.map {
            if (it == type) plan else basePlan(it, SessionVariant.FULL, inputs, filters, emptyList())
        }
        return focusedCycle(cycle, inputs.focus, inputs.pain).single { it.type == type }
    }

    /** Goal records survive changes in equipment and limits. Use the primary lift and its catalog alternatives. */
    fun supportsKeyLift(exercise: Exercise): Boolean = !exercise.dayOnly && templates.values.any { rows ->
        val primary = byId.getValue(rows.first())
        exercise.id in primary.substitutes || exercise.primaryMuscle == primary.primaryMuscle
    }

    /** Resolve only explicitly saved assistance goals, independently of split choices. */
    fun assistanceGoals(inputs: PlanInputs, ids: Set<String>): List<LiftSeries> {
        val filters = openFilters(inputs) ?: return emptyList()
        return ids.mapNotNull { id ->
            val lift = byId[id]?.takeIf { it.equipmentType == ASSISTED_STATION && filters.exclude(it) == null }
                ?: return@mapNotNull null
            LiftSeries(id, requireNotNull(filters.equipment(lift)).id, lift.loadType)
        }
    }

    /** Slot 0 of each full session supplies comparable primary-lift strength series. */
    fun keyLifts(inputs: PlanInputs): List<LiftSeries> {
        val filters = openFilters(inputs) ?: return emptyList()
        return splitCycle.mapNotNull { type ->
            val slot = basePlan(type, SessionVariant.FULL, inputs, filters, emptyList()).slots
                .firstOrNull { it.order == 0 } ?: return@mapNotNull null
            LiftSeries(slot.exercise.id, slot.equipmentId, slot.exercise.loadType)
        }.distinct()
    }

    private fun basePlan(type: SessionType, variant: SessionVariant, inputs: PlanInputs, filters: Filters,
        history: List<SessionSummary>): SessionPreview {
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
            val actual = if (exclusion == null) original else {
                val options = alternatives(original, occupied, filters)
                (if (order == 0 && inputs.clusters && filters.health.allowClustersAndLoadIncrease)
                    options.firstOrNull { it.clusterEligible } else null) ?: options.firstOrNull()
            }
            if (actual == null) {
                removed += RemovedSlot(order, id, requireNotNull(exclusion))
                null
            } else {
                occupied += actual.id
                slot(type, variant, order, actual, filters)
            }
        }
        return SessionPreview(type, variant, slots, removed, filters.health.notices,
            if (short) EngineConfig.shortMinutes else EngineConfig.fullMinutes,
            warmup = slots.firstOrNull()?.let { warmup(it, filters, history) }, painFollowUps = followUps)
    }

    private fun matchesCatalog(exercise: Exercise): Boolean {
        val current = byId[exercise.id] ?: return false
        return current.primaryMuscle == exercise.primaryMuscle &&
            current.bodyPosition == exercise.bodyPosition &&
            current.loadType == exercise.loadType &&
            current.equipmentType == exercise.equipmentType &&
            current.implementCount == exercise.implementCount &&
            current.requiredEquipmentTypes == exercise.requiredEquipmentTypes
    }

    /** Restored live slots can still drive actions, including substitutions indexed by template order. */
    fun recognizesSlot(type: SessionType, slot: PlannedSlot): Boolean =
        matchesCatalog(slot.exercise) && if (type in templates) {
            slot.targetMuscle == null && slot.order in templates.getValue(type).indices && !byId.getValue(slot.exercise.id).dayOnly
        } else slot.order in 0 until EngineConfig.maxDayExercises && slot.targetMuscle != null

    fun canPerform(slot: PlannedSlot, inputs: PlanInputs): Boolean {
        val filters = openFilters(inputs) ?: return false
        // The saved prescription survives upgrades. Eligibility always comes from today's catalog.
        val current = byId[slot.exercise.id] ?: return false
        if (inputs.web && slot.targetMuscle in inputs.disabledMuscles) return false
        return matchesCatalog(slot.exercise) && filters.exclude(current) == null &&
            inputs.equipment.any { it.id == slot.equipmentId && it.available && it.type == slot.exercise.equipmentType } &&
            (slot.clusterPattern == null || filters.health.allowClustersAndLoadIncrease)
    }

    fun substitutes(plan: SessionPreview, order: Int, inputs: PlanInputs): List<Exercise> {
        val filters = openFilters(inputs) ?: return emptyList()
        return alternatives(plan, order, filters).filter { replacementSlot(plan, order, it, filters) != null }
    }

    private fun alternatives(plan: SessionPreview, order: Int, filters: Filters): List<Exercise> {
        val current = plan.slots.find { it.order == order } ?: return emptyList()
        val exercise = byId[current.exercise.id] ?: return emptyList()
        current.targetMuscle?.let { target ->
            if (target in filters.inputs.disabledMuscles) return emptyList()
            val occupied = plan.slots.map { it.exercise.id }.toSet()
            current.programKey?.let { key ->
                placeChoices(key)?.let { choices ->
                    return choices.mapNotNull(byId::get).filter { it.id !in occupied && filters.exclude(it) == null }
                }
            }
            val siblings = plan.slots.filter { it.order != order && it.targetMuscle == target }
            return muscleOptions(target, catalog.filter { filters.exclude(it) == null }).filter { option ->
                option.id !in occupied && siblings.all { distinctParts(target, it.exercise, option) }
            }
        }
        return alternatives(exercise, plan.slots.map { it.exercise.id }.toSet(), filters)
    }

    /** Re-check the selection immediately before accepting a preview or in-session swap. */
    fun replacement(plan: SessionPreview, order: Int, id: String, inputs: PlanInputs): PlannedSlot? {
        val filters = openFilters(inputs) ?: return null
        val actual = alternatives(plan, order, filters).find { it.id == id } ?: return null
        return replacementSlot(plan, order, actual, filters)
    }

    private fun replacementSlot(plan: SessionPreview, order: Int, actual: Exercise, filters: Filters): PlannedSlot? {
        val previous = plan.slots.single { it.order == order }
        previous.targetMuscle?.let { target ->
            if (previous.programKey != null) return previous.copy(
                exercise = actual.copy(repMin = previous.exercise.repMin, repMax = previous.exercise.repMax),
                targetMuscle = actual.muscle, equipmentId = requireNotNull(filters.equipment(actual)).id,
                reason = Reason(ReasonCode.SUBSTITUTED, listOf(ReasonArg.ExerciseId(previous.exercise.id))))
            return daySlot(order, target, actual, filters, Reason(ReasonCode.SUBSTITUTED,
                listOf(ReasonArg.ExerciseId(previous.exercise.id)))).copy(plannedSets = previous.plannedSets)
        }
        val lift = if (filters.inputs.web) actual.forMuscleDay() else actual
        val replacement = slot(plan.type, plan.variant, order, lift, filters)
        val inputs = filters.inputs
        if (plan.deload != null || inputs.focus.isEmpty() || plan.variant == SessionVariant.SHORT || !filters.health.allowClustersAndLoadIncrease)
            return replacement
        val original = plan.slots.single { it.order == order }
        val sameMuscle = actual.primaryMuscle == original.exercise.primaryMuscle
        val canCarry = sameMuscle && original.clusterPattern == null && replacement.clusterPattern == null &&
            actual.primaryMuscle in inputs.focus && (inputs.pain[actual.id]?.status ?: PainStatus.ACTIVE) == PainStatus.ACTIVE
        val desired = if (canCarry) original.plannedSets else replacement.plannedSets
        val others = plan.slots.filter { it.order != order }
        // A live swap must respect the donor's reduced slot and all work already prescribed elsewhere.
        val weeklyRoom = if (sameMuscle) original.plannedSets else {
            val elsewhere = splitCycle.filter { it != plan.type }.flatMap {
                preview(it, SessionVariant.FULL, inputs)?.slots.orEmpty()
            }
            EngineConfig.maxWeeklyMuscleSets - (elsewhere + others)
                .filter { it.exercise.primaryMuscle == actual.primaryMuscle }.sumOf { it.plannedSets }
        }
        val allowed = minOf(desired, weeklyRoom, EngineConfig.maxSessionSets - others.sumOf { it.plannedSets })
        if (allowed < 1 || replacement.clusterPattern != null && allowed < replacement.plannedSets) return null
        return replacement.copy(plannedSets = allowed)
    }

    private fun slot(type: SessionType, variant: SessionVariant, order: Int, actual: Exercise, filters: Filters): PlannedSlot {
        val original = templates.getValue(type)[order]
        val short = variant == SessionVariant.SHORT
        val sets = EngineConfig.ordinarySets
        val reason = when {
            actual.id != original -> Reason(ReasonCode.SUBSTITUTED, listOf(ReasonArg.ExerciseId(original)))
            short -> Reason(ReasonCode.SHORT_SESSION)
            else -> Reason(ReasonCode.PLANNED)
        }
        return PlannedSlot(order, actual, requireNotNull(filters.equipment(actual)).id, sets,
            null, normalRest(actual.id), null, reason)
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
        if (!matchesCatalog(slot.exercise) || filters.exclude(exercise) != null) return null
        if (slot.clusterPattern != null && !filters.health.allowClustersAndLoadIncrease) return null
        val gear = filters.equipment(exercise)?.takeIf { it.id == slot.equipmentId } ?: return null
        val working = workTarget(slot, 0, slot.clusterPattern?.let { 0 }, history, gear, filters.inputs.pain[exercise.id])
        return ramp(slot, filters, working?.loadGrams)
    }

    fun filterWarmup(warmup: WarmupPlan, inputs: PlanInputs): WarmupPlan {
        val allowed = openFilters(inputs)?.let { activities(it, warmup.slot) }.orEmpty()
        return warmup.copy(activities = warmup.activities.filter { it in allowed })
    }

    private fun activities(filters: Filters, slot: PlannedSlot) =
        (if (slot.targetMuscle == null) warmupMovements else dayWarmups).filter { filters.exclude(it.id, it.tags, it.equipment) == null }.map { it.activity }

    private fun ramp(slot: PlannedSlot, filters: Filters, grams: Int?): WarmupPlan? {
        val gear = filters.inputs.equipment.singleOrNull { it.id == slot.equipmentId } ?: return null
        return WarmupPlan(slot, activities(filters, slot), EngineConfig.cardioMinutes, rampTargets(slot.exercise, grams, gear))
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

// Only the browser has the additional activity. Apply the same knee limit as the bike.
private val dayWarmups = warmupMovements + WarmupActivity.entries.filter { it.name == "ELLIPTICAL" }.map {
    WarmupMovement(it, "elliptical", setOf(BioTag.DEEP_KNEE), setOf("elliptical"))
}
