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
private fun SessionSummary.summary(): dynamic {
    val result = wire()
    result.doneWorkSets = doneWorkSets
    result.workReps = workReps
    result.skippedPainSets = skippedPainSets
    return result
}

internal val training by lazy { TrainingData.load(Context().assets) }

private class Browser(val db: GymDatabase, val clock: Clock) {
    val store = GymStore(db, training, clock, closedCache = mutableMapOf())
    val gym = GymRepositories(store)
    private val machines = machineGear(Context(), training)

    private fun missing(saved: List<Equipment>) = machines.filter { item -> saved.none { it.type == item.type } }

    private fun validateEquipment(items: List<Equipment>, firstSetup: Boolean) {
        val saved = store.gear()
        for (item in items) {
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
                require(saved.any { it.id == item.id && it.type == item.type } && item.validMachineRange())
                store.dao.put(EquipmentRow(item.id, item.pack()))
            }
            for (item in expected) {
                val choice = items.single { it.type == item.type }
                require(saved.none { it.id == choice.id } && choice.validMachineRange())
                require(if (item.stepGrams == 0) choice.stepGrams == 0 else choice.stepGrams > 0)
                require(choice == item.copy(available = choice.available, stepGrams = choice.stepGrams))
                store.dao.put(EquipmentRow(choice.id, choice.pack()))
            }
            if (mode != null) store.dao.put(store.profile().copy(dumbbellMode = mode))
        }
        gym.refreshGear()
    }

    private var variant: SessionVariant? = null
    private var picks: List<DayPick>? = null

    private fun decision(inputs: PlanInputs, closed: List<SessionSummary>) =
        MuscleDay(training.exercises, training.healthRules, inputs, closed,
            store.dao.priorities().associate { it.muscle to it.level }, clock.instant(), clock.zone)

    private fun preview(variant: SessionVariant, inputs: PlanInputs, selected: DaySelection): SessionPreview {
        val cycle = store.deload()
        val slots = selected.slots.map { store.adjusted(it, cycle.active) }
        val plan = SessionPreview(SessionType.MUSCLE_DAY, variant, slots, emptyList(),
            training.healthRules.assess(inputs.screening).notices,
            if (variant == SessionVariant.SHORT) EngineConfig.shortMinutes else EngineConfig.fullMinutes,
            painFollowUps = selected.followUps, deload = cycle.active, deloadOffer = cycle.offer)
        return plan.copy(warmup = store.warmup(plan, inputs))
    }

    private val catalog: dynamic by lazy<dynamic> {
        val result = json()
        for (exercise in training.exercises) {
            result[exercise.id] = json("exercise" to exercise.wire(), "media" to gym.catalog.media(exercise.id).wire())
        }
        result
    }

    // Project the same closed sets and pain rows as the DAO, once per full
    // snapshot. Switching exercises during a session then needs no history scan.
    private fun history(closed: List<SessionSummary>): Array<dynamic> {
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
        return closed.map { it.summary() }.toTypedArray()
    }

    suspend fun state(activeOnly: Boolean): dynamic {
        val closed = if (activeOnly) emptyList() else store.history()
        val history = if (activeOnly) emptyArray<dynamic>() else history(closed)
        val active = gym.active.first()
        val session = active?.wire()
        if (active != null) {
            session.currentSlot = active.currentSlot.wire()
            session.doneWorkSets = active.doneWorkSets
            session.plannedWorkSets = active.plannedWorkSets
            session.hasUnfinishedWork = active.hasUnfinishedWork
            val timer = active.timer
            if (timer is TimerState.Running) session.timer.totalSeconds = timer.totalSeconds
        }
        if (activeOnly) return json("active" to session, "timer" to (session?.timer ?: "Idle".tag()))
        val user = store.onboarding()
        val health = store.screening()
        val assessment = training.healthRules.assess(health)
        val inputs = store.inputs()
        val today = decision(inputs, closed)
        val mode = variant ?: user.profile?.let { defaultVariant(it.durationMinutes) } ?: SessionVariant.FULL
        val selected = if (user.currentStep != OnboardingStep.COMPLETE) null else
            today.select(mode, picks) ?: today.select(mode, null)
        val plan = selected?.let {
            json("variant" to mode.name, "daysSinceSession" to today.daysSinceSession,
                "lastSessionAt" to today.lastSessionAt?.toString(), "muscles" to it.muscles.wire(),
                "preview" to preview(mode, inputs, it).wire())
        }
        fun step(answer: OnboardingAnswer?) = answer.wire()
        return json(
            "onboarding" to json("currentStep" to user.currentStep.name, "disclaimer" to step(user.disclaimer),
                "profile" to step(user.profile), "health" to step(user.health), "gym" to step(user.gym),
                "style" to step(user.style), "schedule" to step(user.schedule)),
            "screening" to health.wire(), "gate" to assessment.gate.wire(),
            "needsAssessment" to assessment.needsAssessment.wire(), "healthNotices" to assessment.notices.map { it.name }.toTypedArray(),
            "equipment" to (if (user.gym == null && inputs.equipment.isEmpty())
                defaultGear(Context(), training) + machines else inputs.equipment).wire(),
            "newEquipment" to (if (user.gym != null) missing(inputs.equipment) else emptyList()).wire(),
            "catalog" to catalog, "muscles" to today.statuses.wire(), "day" to plan,
            "active" to session, "timer" to (session?.timer ?: "Idle".tag()),
            "history" to history, "summary" to history.firstOrNull())
    }

    suspend fun dispatch(c: dynamic): dynamic {
        fun position() = decode<SetPosition>(c.at)
        fun grams() = decode<Int>(c.loadGrams)
        fun reps() = decode<Int>(c.reps)
        fun setId() = decode<Long>(c.setId)
        fun rating() = decode<SetRating>(c.rating)
        fun alternatives(exercises: List<Exercise>) = json("type" to "Substitutes", "exercises" to exercises.wire())
        if (c.type == "loadStep") gym.refreshGear()
        val result: Any = when (c.type as String) {
            "save" -> {
                val step = JSON.parse<dynamic>(JSON.stringify(c.step))
                step.type = "tech.levian.body.model.OnboardingAnswer." + step.type
                val answer = decode<OnboardingAnswer>(step)
                if (answer is OnboardingAnswer.Gym) validateEquipment(answer.items, store.onboarding().gym == null)
                gym.save(answer)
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
            "setMuscleLevel" -> {
                val muscle = decode<BodyMuscle>(c.muscle)
                val level = decode<Int>(c.level)
                require(level in 1..EngineConfig.weeklyTargets.size)
                store.transaction {
                    if (level == muscle.defaultLevel) store.dao.resetPriority(muscle)
                    else store.dao.put(MusclePriority(muscle, level))
                }
            }
            "resetMuscleLevels" -> store.transaction { store.dao.resetPriorities() }
            "planDay" -> {
                val mode = decode<SessionVariant>(c.variant)
                val requested = decode<List<DayPick>?>(c.picks)
                require(store.onboarding().currentStep == OnboardingStep.COMPLETE)
                requireNotNull(decision(store.inputs(), store.history()).select(mode, requested))
                variant = mode
                picks = requested
                Unit
            }
            "answerDeload" -> if (gym.answerDeload(decode(c.offer), c.accept)) Unit
                else return json("type" to "Failed", "cause" to "STALE_OFFER")
            "answerStillInPain" -> gym.answerStillInPain(c.exerciseId, c.yes)
            "reactivateManually" -> gym.reactivateManually(c.exerciseId)
            "substitutes" -> return alternatives(gym.substitutes(decode(c.sessionType), c.slotOrder, decode(c.swaps)))
            "start" -> RoomSessions(store).startChecked(decode(c.confirmedSameDay)) { inputs ->
                val mode = decode<SessionVariant>(c.variant)
                val requested = decode<List<DayPick>?>(c.picks)
                decision(inputs, store.history()).select(mode, requested)?.let { preview(mode, inputs, it) }
            }
            "logWarmup" -> gym.logWarmup(position(), grams(), reps())
            "logClusterPart" -> gym.logClusterPart(position(), grams(), reps())
            "logSet" -> gym.logSet(position(), grams(), reps(), rating())
            "finishCluster" -> gym.finishCluster(position(), grams(), reps(), rating())
            "undo" -> gym.undo(position())
            "editSet" -> gym.editSet(setId(), grams(), decode(c.reps), rating())
            "deleteSet" -> gym.deleteSet(setId())
            "swap" -> gym.swap(position(), c.exerciseId)
            "reportPain" -> return alternatives(gym.reportPain(position(), decode(c.area), c.noteFa))
            "answerDrop" -> gym.answerDrop(position(), decode(c.question), decode(c.choice))
            "skipSlot" -> gym.skipSlot(position())
            "adjust" -> gym.timer.adjust(decode(c.seconds))
            "skip" -> gym.timer.skip()
            "finish" -> {
                val finished = gym.finish()
                picks = null
                variant = null
                return json("type" to "Finished", "summary" to finished?.summary())
            }
            "refresh", "takeOver" -> Unit
            else -> error("Unknown command")
        }
        return when (result) {
            is StartResult -> result.wire()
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
        override fun instant() = Instant.parse(now())
        override fun getZone() = zone?.let(ZoneId::of) ?: ZoneId.systemDefault()
        override fun withZone(zone: ZoneId) = fixed(instant(), zone)
    }
    val browser = Browser(db, clock)
    db.deviceNumber = device
    db.millis = { clock.instant().toEpochMilli() }
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    return json(
        "tables" to schema.map { json("name" to it.name, "keys" to it.keys.toTypedArray(), "auto" to it.auto) }.toTypedArray(),
        "state" to { activeOnly: Boolean -> scope.promise { browser.state(activeOnly) } },
        "invalidate" to { browser.store.closedCache?.clear() },
        "dispatch" to { command: dynamic -> scope.promise {
            db.failed = false
            val result = browser.dispatch(command)
            check(!db.failed)
            result
        } },
        "lastId" to { db.lastId.toDouble() },
        "resetId" to { id: Double -> db.lastId = id.toLong() })
}

internal fun json(vararg fields: Pair<String,Any?>): dynamic {
    val result = js("({})")
    for ((key,value) in fields) result[key] = value
    return result
}
