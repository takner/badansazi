package tech.levian.body.data

import androidx.room.withTransaction
import java.time.*
import kotlinx.coroutines.flow.first
import tech.levian.body.engine.*
import tech.levian.body.model.*

/** Run unchanged in Room and the browser. Only generated IDs are canonicalized,
 * in insertion order, with the same mapping for all references and tokens. */
internal suspend fun parityTrace(db: GymDatabase, data: TrainingData, backup: suspend () -> Unit): List<String> {
    val trace = mutableListOf<String>()
    val ids = mutableMapOf<String, MutableMap<String, Int>>()
    fun key(table: String, raw: String): String {
        val map = ids.getOrPut(table) { mutableMapOf() }
        return map.getOrPut(raw) { map.size + 1 }.toString()
    }
    fun tokens(text: String) = Regex("""("(?:sessionId|afterSessionId)":)([0-9]+)""").replace(text) {
        it.groupValues[1] + key("Workout", it.groupValues[2])
    }
    val zone = ZoneId.of("Asia/Tehran")
    var now = Instant.parse("2026-03-20T20:29:59Z")
    val clock = object : Clock() {
        override fun instant() = now
        override fun getZone() = zone
        override fun withZone(zone: ZoneId) = fixed(now, zone)
    }
    val gym = GymRepositories(db, data, clock)
    val dao = db.gym()
    suspend fun snapshot() {
        db.withTransaction {
            val sql = db.openHelper.readableDatabase
            for (table in backupTables) {
                sql.query("SELECT * FROM $table ORDER BY rowid").use { c ->
                    while (c.moveToNext()) {
                        val values = c.columnNames.mapIndexed { i, field ->
                            if (c.isNull(i)) null else {
                                val text = c.getString(i)
                                when {
                                    field == "id" && table in setOf("Workout", "SetLog", "PainRow") -> key(table, text)
                                    field == "sessionId" || field == "afterSessionId" -> key("Workout", text)
                                    else -> tokens(text)
                                }
                            }
                        }
                        trace.add(table + values.pack())
                    }
                }
            }
        }
        trace.add(tokens(gym.active.first()?.target.pack()))
        trace.add(tokens(gym.next.first().pack()))
    }
    for ((region, date, hour) in listOf(Triple("Asia/Tehran","2021-03-22",0),
        Triple("America/New_York","2026-03-08",2), Triple("America/New_York","2026-11-01",1),
        Triple("Asia/Dubai","2026-03-21",0))) {
        val day = LocalDate.parse(date)
        val z = ZoneId.of(region)
        trace.add(day.atStartOfDay(z).toInstant().toString())
        trace.add(day.atTime(hour,30).atZone(z).plus(EngineConfig.missedDayGrace).toInstant().toString())
    }
    val no = HealthAnswers(HealthTag.entries.associateWith { HealthAnswer.NO },
        RedFlag.entries.associateWith { HealthAnswer.NO }, HealthAnswer.NO, HealthAnswer.NO)
    gym.save(OnboardingAnswer.Disclaimer(now))
    gym.save(OnboardingAnswer.Profile(GoalType.PERFORMANCE, 33, Experience.INTERMEDIATE, 60))
    gym.update(no)
    // Reproduce the legacy split gym, before day-only stations were added.
    val gear = data.exercises.filterNot { it.dayOnly }.flatMap { it.requiredEquipmentTypes }.distinct().map {
        Equipment(it, it, it, true, 2500, 0, 100000)
    }
    gym.save(OnboardingAnswer.Gym(gear, DumbbellEntryMode.PER_HAND))
    gym.save(OnboardingAnswer.TrainingStyle(true, false))
    gym.save(OnboardingAnswer.Schedule(setOf(DayOfWeek.SATURDAY, DayOfWeek.MONDAY), LocalTime.NOON, true))
    for (tag in BioTag.entries) {
        gym.setMovementLimits(setOf(tag), false, null)
        snapshot()
    }
    gym.setMovementLimits(emptySet(), false, null)
    for (tag in HealthTag.entries) {
        gym.update(no.copy(conditions = no.conditions + (tag to HealthAnswer.UNKNOWN)))
        trace.add(gym.gate.first().pack())
    }
    gym.update(no)
    suspend fun active() = requireNotNull(gym.active.first())
    suspend fun at() = requireNotNull(active().position)
    suspend fun start() {
        check(gym.start(SessionVariant.FULL, emptyMap(), true) is StartResult.Started)
        snapshot()
        while (at().isWarmup) {
            check(gym.logWarmup(at(), 10000, 8) is LogResult.Saved)
            gym.timer.skip()
        }
    }
    suspend fun work() {
        check(gym.logSet(at(), 30000, 8, SetRating.OK) is LogResult.Saved)
        snapshot()
    }
    start()
    work()
    check(gym.undo(requireNotNull(active().undoPosition)) is LogResult.Saved)
    snapshot()
    work()
    gym.timer.skip()
    check(gym.editSet(active().records.last().id, 27500, listOf(9), SetRating.EASY) is LogResult.Saved)
    snapshot()
    while (active().position != null) {
        now = now.plusSeconds(120)
        work()
        gym.timer.skip()
    }
    check(gym.finish()?.status == SessionStatus.COMPLETED)
    snapshot()
    start()
    val swap = gym.substitutes(active().preview.type, at().slotOrder).first()
    check(gym.swap(at(), swap.id) is LogResult.Saved)
    snapshot()
    gym.reportPain(at(), BodyArea.WRIST, null)
    check(active().awaitingPainDecision)
    snapshot()
    check(gym.skipSlot(at()) is LogResult.Saved)
    check(gym.skipSlot(at()) is LogResult.Saved)
    gym.finish()
    snapshot()

    // Exercise an allowed legacy cluster on both platforms. Retired lifts
    // are covered separately by the web upgrade tests.
    start()
    while (active().currentSlot!!.exercise.careful != null) check(gym.skipSlot(at()) is LogResult.Saved)
    val point = at()
    db.withTransaction {
        val row = dao.workout(point.sessionId)
        val plan = row.plan.unpack<SessionPreview>()
        val slots = plan.slots.map { slot ->
            if (slot.order == point.slotOrder) slot.copy(clusterPattern = listOf(2, 2, 2), intraClusterSeconds = 20) else slot
        }
        dao.update(row.copy(plan = plan.copy(slots = slots).pack()))
        dao.update(dao.cursor()!!.copy(position = point.copy(clusterPart = 2).pack(),
            pendingReps = listOf(2, 2).pack(), pendingLoad = 30000))
    }
    snapshot()
    backup()
    check(gym.finishCluster(at(), 30000, 1, SetRating.HARD) is LogResult.Saved)
    gym.finish()
    snapshot()
    now = now.plus(Duration.ofDays(48))
    val plan = requireNotNull(gym.preview(SessionVariant.FULL))
    db.withTransaction {
        val first = dao.completed().last()
        trace.add(progressionTarget(first.plan.unpack<SessionPreview>().slots.first(), 0, null,
            gym.store.history(), gear.first { it.id == first.plan.unpack<SessionPreview>().slots.first().equipmentId },
            now, true)?.also { check(it.reason.code == ReasonCode.ABSENCE_RETURN) }.pack())
        repeat(EngineConfig.deloadWeeks) { week ->
            repeat(EngineConfig.trainingWeekSessions) {
                val time = now.minus(Duration.ofDays(week * 7L)).toString()
                dao.insert(Workout(startedAt = time, endedAt = time, type = plan.type, variant = plan.variant,
                    status = SessionStatus.COMPLETED, plan = plan.pack(), plannedWorkSets = plan.slots.sumOf { it.plannedSets }))
            }
        }
    }
    val offer = requireNotNull(gym.preview(SessionVariant.FULL)?.deloadOffer)
    check(gym.answerDeload(offer, true))
    check(gym.preview(SessionVariant.FULL)?.deload == offer.cause)
    snapshot()
    return trace
}
