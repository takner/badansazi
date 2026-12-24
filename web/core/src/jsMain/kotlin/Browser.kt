@file:OptIn(ExperimentalJsExport::class)

package tech.levian.body.data

import android.content.Context
import java.time.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.*
import tech.levian.body.model.*
import tech.levian.body.engine.nextUp
import tech.levian.body.engine.roundDown
import tech.levian.body.ui.format.*

@JsExport
fun loadEntry(loadType: String, count: Int, mode: String, grams: Int, fromDisplay: Boolean, equipment: dynamic): dynamic {
    val type = LoadType.valueOf(loadType)
    val pref = DumbbellEntryMode.valueOf(mode)
    fun show(value: Int) = displayGramsForMode(value, type, count, pref)
    val stored = if (fromDisplay) storageGramsFromDisplay(grams, type, count, pref) else grams
    val gear = if (equipment != null) decode<Equipment>(equipment) else null
    val high = gear != null && gear.maxGrams > 0 && stored > gear.maxGrams
    val nearest = if (gear == null || gear.stepGrams <= 0 || high) null else
        listOfNotNull(roundDown(gear, stored.toLong()), nextUp(gear, stored))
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
    var variant: SessionVariant? = null

    private val catalog: dynamic by lazy<dynamic> {
        val result = json()
        for (exercise in training.exercises) {
            result[exercise.id] = json("exercise" to exercise.wire(), "media" to gym.catalog.media(exercise.id).wire())
        }
        result
    }

    // Project the same closed sets and pain rows as the DAO, once per full
    // snapshot. Switching exercises during a session then needs no history scan.
    private fun history(): Array<dynamic> {
        val closed = store.history()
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
        val history = if (activeOnly) emptyArray<dynamic>() else history()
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
        val next = gym.next.first()
        val plan = variant?.let { gym.preview(it) } ?: next
        fun step(answer: OnboardingAnswer?) = answer.wire()
        return json(
            "onboarding" to json("currentStep" to user.currentStep.name, "disclaimer" to step(user.disclaimer),
                "profile" to step(user.profile), "health" to step(user.health), "gym" to step(user.gym),
                "style" to step(user.style), "schedule" to step(user.schedule)),
            "screening" to health.wire(), "gate" to assessment.gate.wire(),
            "needsAssessment" to assessment.needsAssessment.wire(), "healthNotices" to assessment.notices.map { it.name }.toTypedArray(),
            "equipment" to (if (user.gym == null && store.gear().isEmpty()) defaultGear(Context(), training) else store.gear()).wire(),
            "catalog" to catalog, "next" to next.wire(), "preview" to plan.wire(),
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
                gym.save(decode<OnboardingAnswer>(step))
            }
            "updateHealth" -> gym.update(decode<HealthAnswers>(c.answers))
            "setMovementLimits" -> gym.setMovementLimits(decode(c.tags), decode(c.fromSpecialist), c.noteFa)
            "confirmClearance" -> gym.confirmClearance(LocalDate.parse(c.date))
            "updateEquipment" -> gym.update(decode<Equipment>(c.item))
            "loadStep" -> return json("type" to "LoadStep", "grams" to gym.loadStep(c.equipmentId, decode(c.fromGrams), c.up))
            "preview" -> { variant = decode<SessionVariant>(c.variant); Unit }
            "answerDeload" -> if (gym.answerDeload(decode(c.offer), c.accept)) Unit
                else return json("type" to "Failed", "cause" to "STALE_OFFER")
            "answerStillInPain" -> gym.answerStillInPain(c.exerciseId, c.yes)
            "reactivateManually" -> gym.reactivateManually(c.exerciseId)
            "substitutes" -> return alternatives(gym.substitutes(decode(c.sessionType), c.slotOrder, decode(c.swaps)))
            "start" -> gym.start(decode(c.variant), decode(c.swaps), c.confirmedSameDay)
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
            "finish" -> return json("type" to "Finished", "summary" to gym.finish()?.summary())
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
