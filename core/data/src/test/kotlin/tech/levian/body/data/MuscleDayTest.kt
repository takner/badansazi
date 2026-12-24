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
    private val base = PlanInputs(HealthScreening(HealthAnswers(HealthTag.entries.associateWith { HealthAnswer.NO },
        RedFlag.entries.associateWith { HealthAnswer.NO }, HealthAnswer.NO, HealthAnswer.NO)),
        defaultGear(RuntimeEnvironment.getApplication(), data))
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
                    slot.exercise.id, slot.equipmentId, slot.exercise.loadType, 5000, listOf(12), SetRating.OK, 2,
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

    @Test fun defaultPrioritiesForEightWeeks() {
        for (days in listOf(setOf(0, 2, 4), setOf(0, 2, 4, 5))) {
            for (tag in listOf(null) + BioTag.entries) simulate(days, tag)
        }
    }

    private fun simulate(days: Set<Int>, tag: BioTag?) {
        val inputs = limited(setOfNotNull(tag))
        val label = "sessions=${days.size} limit=$tag"
        val history = mutableListOf<SessionSummary>()
        val totals = List(56) { BodyMuscle.entries.associateWith { 0 }.toMutableMap() }
        val trainable = data.exercises.filter { tag == null || tag !in it.tags }.flatMap { it.helpers + it.muscle!! }.toSet()
        for (d in totals.indices) {
            if (d % 7 !in days) continue
            val today = engine(inputs, history, time(d))
            val plan = today.select(full, null)!!
            assertEquals(7, plan.slots.size)
            for (s in plan.muscles.flatMap { it.suggestions }) assertTrue(tag == null || tag !in catalog.getValue(s.exerciseId).tags)
            for (slot in plan.slots) {
                val ex = slot.exercise
                assertTrue(tag == null || tag !in ex.tags)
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
            if (tag == null) println("$label skip=$skip $levels $average")
        }
    }
}
