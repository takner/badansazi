package tech.levian.body.data

import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import tech.levian.body.engine.*
import tech.levian.body.model.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MuscleDayTest {
    private val data = TrainingData.load(RuntimeEnvironment.getApplication().assets)
    private val catalog = data.exercises.associateBy { it.id }
    private val context = RuntimeEnvironment.getApplication()
    private val oldGym = defaultGear(context, data)
    private val fullGym = oldGym + machineGear(context, data)
    private val withoutSix = fullGym.filterNot { it.type in setOf("smith", "lateral_raise_machine",
        "seated_leg_curl_machine", "standing_calf_machine", "chest_machine", "shoulder_machine") }
    private val base = PlanInputs(HealthScreening(HealthAnswers(HealthTag.entries.associateWith { HealthAnswer.NO },
        RedFlag.entries.associateWith { HealthAnswer.NO }, HealthAnswer.NO, HealthAnswer.NO)),
        fullGym)
    private val origin = Instant.parse("2026-01-03T12:00:00Z")
    private val zone = ZoneId.of("Asia/Tehran")
    private val full = SessionVariant.FULL
    private fun time(day: Int) = origin.plusSeconds(86400L * day)
    private fun limited(tags: Set<BioTag>) = base.copy(screening = base.screening.copy(
        limits = listOf(MovementLimits(tags, false, null))))
    private fun engine(inputs: PlanInputs = base, history: List<SessionSummary> = emptyList(), at: Instant = origin) =
        MuscleDay(data.exercises, data.healthRules, inputs, history, emptyMap(), at, zone)

    private fun session(day: Int, slots: List<PlannedSlot>): SessionSummary {
        val at = time(day)
        val id = day + 1L
        val records = slots.flatMap { slot ->
            List(slot.plannedSets) { index ->
                SetRecord(day * 100L + slot.order * 10 + index, SetPosition(id, slot.order, false, index, null),
                    slot.exercise.id, slot.equipmentId, slot.exercise.loadType,
                    if (slot.exercise.equipmentType == ASSISTED_STATION) -20000 else 5000, listOf(12), SetRating.OK, 2,
                    SetStatus.DONE, at)
            }
        }
        return SessionSummary(id, SessionType.LOWER_A, full, SessionStatus.COMPLETED, at, at, records.size,
            records, emptyList())
    }

    @Test fun calendarRecoveryAndLastComparableUseOnlyClosedActualWork() {
        val slot = engine().select(full, listOf(DayPick(BodyMuscle.CHEST, listOf("dumbbell_bench_press"))))!!.slots.single()
        val original = session(0, listOf(slot))
        val record = original.records.first()
        val last = origin.plusSeconds(3600)
        val incomplete = original.copy(status = SessionStatus.INCOMPLETE, records = listOf(record,
            record.copy(position = record.position.copy(isWarmup = true)), record.copy(status = SetStatus.SKIPPED_PAIN)))
        val one = engine(history = listOf(incomplete, original.copy(status = SessionStatus.ACTIVE)), at = last)
        val chest = one.statuses.single { it.muscle == BodyMuscle.CHEST }
        assertEquals(2, chest.weekHalfSets)
        assertTrue(chest.ready)
        assertEquals(1, one.statuses.first().weekHalfSets)
        assertEquals(record.exerciseId, chest.exerciseIds.first())
        assertEquals(0, engine(history = listOf(incomplete), at = time(-1)).daysSinceSession)
        val tomorrow = engine(history = listOf(incomplete, incomplete), at = origin.plusSeconds(9 * 3600L))
        assertEquals(1, tomorrow.daysSinceSession)
        assertEquals(1, tomorrow.statuses.single { it.muscle == BodyMuscle.CHEST }.readyInDays)
        assertFalse(tomorrow.select(full, null)!!.muscles.any { it.muscle == BodyMuscle.CHEST })
        val manual = tomorrow.select(full, listOf(DayPick(BodyMuscle.CHEST, listOf(record.exerciseId))))!!
        assertEquals(5000, manual.muscles.single().suggestions.first().lastLoadGrams)
        assertEquals(0, engine(history = listOf(original), at = time(7)).statuses.sumOf { it.weekHalfSets })
        assertNull(engine(history = listOf(original.copy(records = emptyList()))).daysSinceSession)
    }

    @Test fun assistanceOnlyDecreasesAfterTwoDistinctSuccessfulDays() {
        val gear = fullGym.single { it.type == ASSISTED_STATION }
        for (ex in catalog.values.filter { it.equipmentType == ASSISTED_STATION }.also { assertEquals(2, it.size) }) {
            val picks = listOf(DayPick(requireNotNull(ex.muscle), listOf(ex.id)))
            val slot = engine().select(full, picks)!!.slots.single()
            fun attempt(day: Int, load: Int = -20000, rating: SetRating = SetRating.OK): SessionSummary {
                val done = session(day, listOf(slot))
                return done.copy(plannedSlots = listOf(slot), records = done.records.map { it.copy(loadGrams = load, rating = rating) })
            }
            val history = listOf(attempt(0), attempt(2))
            val cycle = DeloadCause.TRAINING_WEEKS
            fun target(past: List<SessionSummary> = history, day: Int = 4, pain: PainState? = null,
                deload: DeloadCause? = null, active: List<SetRecord> = emptyList()) =
                progressionTarget(slot, active.size, null, past, gear, time(day), true, pain, deload,
                    activeRecords = active, zone = zone)?.loadGrams
            assertEquals(-15000, target())
            assertEquals(0, target(listOf(attempt(0, -5000), attempt(2, -5000))))
            assertEquals(0, target(listOf(attempt(0, 0), attempt(2, 0))))
            assertEquals(-20000, target(day = 2))
            val midnightUtc = Instant.parse("2026-01-06T00:10:00Z")
            val localRepeat = listOf(attempt(0), attempt(2).copy(endedAt = midnightUtc.minusSeconds(1200)))
            assertEquals(-20000, progressionTarget(slot, 0, null, localRepeat, gear, midnightUtc, true, zone = zone)?.loadGrams)
            assertEquals(-15000, progressionTarget(slot, 0, null, localRepeat, gear, midnightUtc, true, zone = ZoneId.of("UTC"))?.loadGrams)
            assertEquals(-20000, target(listOf(attempt(2), attempt(2).copy(id = 99))))
            assertEquals(-20000, target(active = attempt(4).records.take(1)))
            assertEquals(-25000, target(listOf(attempt(2, rating = SetRating.HARD))))
            assertEquals(-35000, target(active = attempt(4, -30000, SetRating.HARD).records.take(1)))
            assertEquals(-30000, target(pain = PainState(PainStatus.RETURNING)))
            assertNull(target(pain = PainState(PainStatus.NEEDS_CHECK)))
            assertNull(target(pain = PainState(PainStatus.SUSPENDED)))
            assertEquals(-30000, target(deload = cycle))
            assertEquals(-30000, target(day = 16))
            assertEquals(-40000, target(day = 30))
            assertEquals(-50000, target(day = 58))
            val afterCycle = history + attempt(3, -40000).copy(deload = cycle)
            assertEquals(-40000, target(afterCycle))
            assertEquals(-50000, target(afterCycle, day = 17))
            assertEquals(-25000, target(listOf(attempt(2, -20001))))
            assertEquals(gear.minGrams, target(listOf(attempt(2, gear.minGrams)), deload = cycle))
            for (g in gear.minGrams..0 step 137) assertTrue(roundDown(gear, g.toLong())!! <= g)
            val series = LiftSeries(ex.id, gear.id, ex.loadType)
            fun best(load: Int, attempts: List<SessionSummary>): Int? {
                val goal = Goal(GoalDirection.GAIN, null, null, null, null, mapOf(ex.id to Span(-40000, load)), origin)
                return goalReport(goal, emptyList(), attempts, listOf(series), time(5), zone, true).lifts.single().current
            }
            val mixed = listOf(attempt(0, 0), attempt(1, -15000), attempt(2, -30000))
            assertEquals(0, best(0, mixed))
            assertNull(best(0, history))
            assertEquals(-15000, best(-10000, mixed))
            assertEquals(-20000, engine(history = history, at = time(4)).select(full, picks)!!
                .muscles.single().suggestions.single { it.exerciseId == ex.id }.lastLoadGrams)
        }
    }

    @Test fun defaultPrioritiesForEightWeeks() {
        assertEquals(93, catalog.size)
        assertEquals(74, data.exercises.count { ex -> oldGym.map { it.type }.containsAll(ex.requiredEquipmentTypes) })
        assertEquals(17, fullGym.size - oldGym.size)
        assertEquals(6, fullGym.size - withoutSix.size)
        for (gym in listOf(oldGym, fullGym, withoutSix)) for (days in listOf(setOf(0, 2, 4), setOf(0, 2, 4, 5))) {
            for (tag in listOf(null) + BioTag.entries) simulate(gym, days, tag)
        }
    }

    private fun simulate(gym: List<Equipment>, days: Set<Int>, tag: BioTag?) {
        val inputs = limited(setOfNotNull(tag)).copy(equipment = gym)
        val types = gym.map { it.type }
        val label = "gym=${gym.size} sessions=${days.size} limit=$tag"
        val history = mutableListOf<SessionSummary>()
        val totals = List(56) { BodyMuscle.entries.associateWith { 0 }.toMutableMap() }
        val permitted = data.exercises.filter { types.containsAll(it.requiredEquipmentTypes) && (tag == null || tag !in it.tags) }
        val trainable = permitted.flatMap { it.helpers + it.muscle!! }.toSet()
        for (d in totals.indices) {
            if (d % 7 !in days) continue
            val today = engine(inputs, history, time(d))
            val plan = today.select(full, null)!!
            assertEquals(7, plan.slots.size)
            for (s in plan.muscles.flatMap { it.suggestions }) assertTrue(catalog.getValue(s.exerciseId) in permitted)
            for (slot in plan.slots) {
                val ex = slot.exercise
                assertTrue(ex in permitted)
                assertEquals(3, slot.plannedSets)
                val tally = totals[d]
                val m = requireNotNull(ex.muscle)
                tally[m] = tally.getValue(m) + 6
                for (h in ex.helpers) tally[h] = tally.getValue(h) + 3
            }
            history += session(d, plan.slots)
        }
        for (m in trainable) {
            for (window in totals.windowed(10)) assertTrue("$label $m missed ten days", window.any { it.getValue(m) > 0 })
            for (week in totals.windowed(7)) assertTrue("$label $m over cap", week.sumOf { it.getValue(m) } <= 32)
            if (m.defaultLevel == 1) for ((i, week) in totals.chunked(7).withIndex()) if (i >= 2) {
                assertTrue("$label $m week ${i + 1}", week.sumOf { it.getValue(m) } >= 18)
            }
        }
        for (skip in listOf(0, 2)) {
            val average = trainable.associateWith { m -> totals.drop(skip * 7).sumOf { it.getValue(m) } / (2.0 * (8 - skip)) }
            val levels = (1..4).map { level -> average.filterKeys { it.defaultLevel == level }.values.average() }
            assertEquals("$label skip=$skip", levels.sortedDescending(), levels)
            val includingBlocked = (1..4).map { level ->
                BodyMuscle.entries.filter { it.defaultLevel == level }.map { average[it] ?: 0.0 }.average()
            }
            assertEquals("$label skip=$skip including blocked", includingBlocked.sortedDescending(), includingBlocked)
            if (tag == null) println("$label skip=$skip $levels $average")
        }
    }

    @Test fun everyPickAndReplacementRechecksAllLimitsEquipmentAndPain() {
        val scenarios = buildList {
            add(base)
            for (tag in BioTag.entries) {
                add(limited(setOf(tag)))
                for (other in BioTag.entries.drop(tag.ordinal + 1)) add(limited(setOf(tag, other)))
            }
            for (gear in base.equipment) add(base.copy(equipment = base.equipment - gear))
            add(base.copy(equipment = emptyList()))
            add(base.copy(bodyweight = false))
            add(base.copy(screening = HealthScreening(HealthAnswers())))
            add(base.copy(screening = HealthScreening(base.screening.answers.copy(currentPain = HealthAnswer.UNKNOWN))))
            // Force each target to draw on helpers, even where two direct lifts usually exist.
            for (target in BodyMuscle.entries) add(base.copy(pain = catalog.filterValues { it.muscle == target }
                .mapValues { PainState(PainStatus.SUSPENDED) }))
            for (status in PainStatus.entries) {
                add(base.copy(pain = catalog.keys.associateWith { PainState(status) }))
                add(base.copy(pain = catalog.keys.filterIndexed { i, _ -> i % 2 == 0 }.associateWith { PainState(status) }))
            }
        }
        // A stale manifest that acquires a floor tag must also become unusable.
        val exercises = data.exercises.map { if (it.id == "face_pull") it.copy(tags = it.tags + BioTag.FLOOR_CONTACT) else it }
        val planner = Planner(exercises, data.healthRules)
        for (inputs in scenarios) {
            val closed = inputs.screening.answers != base.screening.answers
            val forbidden = inputs.screening.limits.flatMap { it.tags } + BioTag.FLOOR_CONTACT
            val gear = inputs.equipment.filter { it.available }.map { it.type }
            val allowed = exercises.filter { ex ->
                !closed && ex.tags.none { it in forbidden } && gear.containsAll(ex.requiredEquipmentTypes) &&
                    (inputs.bodyweight || ex.loadType != LoadType.BODYWEIGHT) &&
                    inputs.pain[ex.id]?.status !in listOf(PainStatus.NEEDS_CHECK, PainStatus.SUSPENDED)
            }.map { it.id }.toSet()
            val today = MuscleDay(exercises, data.healthRules, inputs, emptyList(), emptyMap(), origin, zone)
            fun verify(selection: DaySelection) {
                val shown = selection.muscles.flatMap { it.suggestions }.map { it.exerciseId }
                assertEquals(shown.distinct(), shown)
                assertTrue(allowed.containsAll(shown))
                assertTrue(selection.slots.all { it.exercise.id in allowed && planner.canPerform(it, inputs) })
                assertTrue(selection.muscles.flatMap { it.picked }.all { it in shown })
            }
            for (variant in SessionVariant.entries) {
                val plan = today.select(variant, null)
                if (closed) assertNull(plan) else verify(requireNotNull(plan))
            }
            for (s in today.statuses) {
                val direct = exercises.filter { it.muscle == s.muscle }
                val all = direct + exercises.filter { s.muscle in it.helpers }
                val eligible = (if (direct.count { it.id in allowed } < 2) all else direct).map { it.id }.filter { it in allowed }
                assertEquals(eligible.toSet(), s.exerciseIds.toSet())
                assertEquals(eligible.isEmpty(), s.blocked != null)
                val original = direct.first()
                val slot = PlannedSlot(0, original, original.equipmentType, 3, null, 60, null,
                    Reason(ReasonCode.PLANNED), s.muscle)
                val stale = SessionPreview(SessionType.UPPER_A, full, listOf(slot), emptyList(), emptyList(), 55..70)
                val options = planner.substitutes(stale, 0, inputs)
                assertEquals(eligible.toSet() - original.id, options.map { it.id }.toSet())
                for (ex in all) {
                    val single = DayPick(s.muscle, listOf(ex.id))
                    val selection = today.select(full, listOf(single))
                    if (ex.id in eligible) verify(requireNotNull(selection)) else assertNull(selection)
                    val pair = listOfNotNull(eligible.firstOrNull { it != ex.id }, ex.id)
                    val two = today.select(SessionVariant.SHORT, listOf(single.copy(exerciseIds = pair)))
                    if (ex.id in eligible) verify(requireNotNull(two)) else assertNull(two)
                    val swap = planner.replacement(stale, 0, ex.id, inputs)
                    assertEquals(ex.id in eligible && ex.id != original.id, swap != null)
                    if (swap != null) assertTrue(planner.canPerform(swap, inputs))
                }
            }
        }
    }
}
