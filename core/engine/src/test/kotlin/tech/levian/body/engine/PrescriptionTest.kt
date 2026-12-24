package tech.levian.body.engine

import java.time.Duration
import java.time.Instant
import org.junit.Assert.*
import org.junit.Test
import tech.levian.body.model.*

class PrescriptionTest {
    private val exercise = Exercise("sample_press", "پرس", "Sample Press", Muscle.CHEST, BodyPosition.SEATED,
        LoadType.MACHINE_STACK, "press", 8, 12, true, true, 1, emptySet(), emptyList(), emptyList(),
        YoutubeLink.Search(""))
    private val gear = Equipment("machine-a", "press", "دستگاه الف", true, 5000, 5000, 100000)
    private val slot = PlannedSlot(0, exercise, gear.id, 3, null, 90, null, Reason(ReasonCode.PLANNED))
    private val end = Instant.parse("2025-01-01T00:00:00Z")

    private fun record(index: Int, grams: Int = 40000, reps: List<Int> = listOf(9)) =
        SetRecord(index + 1L, SetPosition(1, 0, false, index, null), exercise.id, gear.id, exercise.loadType,
            grams, reps, SetRating.OK, 2, SetStatus.DONE, end)

    private fun session(vararg records: SetRecord, daysAgo: Long = 0): SessionSummary {
        val stop = end.minus(Duration.ofDays(daysAgo))
        return SessionSummary(1, SessionType.LOWER_A, SessionVariant.FULL, SessionStatus.COMPLETED, stop.minusSeconds(1800),
            stop, records.size, records.map { it.copy(loggedAt = stop) }, emptyList())
    }

    @Test fun finishConfirmationCountsWholeWorkingSetsEvenWhenTheCursorIsExhausted() {
        val plan = SessionPreview(SessionType.UPPER_A, SessionVariant.FULL, listOf(slot), emptyList(), emptyList(), 40..60)
        val work = record(0, reps = listOf(2, 2, 1))
        val active = ActiveSession(1, end, plan, null, null, listOf(work,
            work.copy(position = work.position.copy(isWarmup = true)), record(1).copy(status = SetStatus.SKIPPED),
            record(2).copy(status = SetStatus.SKIPPED_PAIN)), emptyList(), emptyList(), null, false)
        assertEquals(1, active.doneWorkSets)
        assertEquals(3, active.plannedWorkSets)
        assertTrue(active.hasUnfinishedWork)
        assertFalse(active.copy(records = listOf(work, record(1), record(2))).hasUnfinishedWork)
    }

    @Test fun firstLogUsesRepTargetWithoutInventingAnyLoad() {
        val target = workTarget(slot, 0, null, emptyList(), gear)!!
        assertNull(target.loadGrams)
        assertEquals(8, target.reps)
        assertEquals(Reason(ReasonCode.FIRST_LOG), target.reason)
    }

    @Test fun lastComparableSetRequiresSameExerciseEquipmentLoadTypeAndOrdinal() {
        val old = session(record(0, 30000), record(1, 35000), record(2), daysAgo = 8)
        val latest = session(record(0), record(1, 42100, listOf(11)), daysAgo = 2)
        val record = record(1, 90000)
        val unrelated = session(record.copy(loadType = LoadType.TOTAL), record.copy(exerciseId = "other"),
            record.copy(equipmentId = "new-machine"), record.copy(position = record.position.copy(isWarmup = true)),
            record.copy(status = SetStatus.SKIPPED), record.copy(status = SetStatus.SKIPPED_PAIN), record.copy(reps = listOf(2, 2, 2)))
        val history = listOf(old, unrelated, latest)
        val target = workTarget(slot, 1, null, history, gear)!!
        // Actual manually entered off-grid loads stay intact.
        assertEquals(42100, target.loadGrams)
        assertEquals(11, target.reps)
        assertEquals(Reason(ReasonCode.LAST_COMPARABLE_SET), target.reason)
        assertEquals(ReasonCode.FIRST_LOG, workTarget(slot, 2, null, history, gear)!!.reason.code)
        val newGear = gear.copy(id = "never-used")
        assertNull(workTarget(slot.copy(equipmentId = newGear.id), 0, null, history, newGear)!!.loadGrams)
    }

    @Test fun missingOrdinalUsesLatestMatchingActiveWorkLoadAndPlannedReps() {
        val latest = record(1, 42500, listOf(1))
        val other = record(2, 90000)
        val active = listOf(record(0), latest, other.copy(exerciseId = "other"), other.copy(equipmentId = "other"),
            other.copy(loadType = LoadType.TOTAL), other.copy(position = other.position.copy(isWarmup = true)),
            other.copy(status = SetStatus.SKIPPED), other.copy(status = SetStatus.SKIPPED_PAIN))
        val history = listOf(session(record(0)))
        val target = workTarget(slot, 2, null, history, gear, activeRecords = active)!!
        assertEquals(42500, target.loadGrams)
        assertEquals(slot.exercise.repMin, target.reps)
        assertEquals(ReasonCode.PREVIOUS_SET_THIS_SESSION, target.reason.code)
        val sameOrdinal = workTarget(slot, 0, null, history, gear, activeRecords = active)!!
        assertEquals(40000, sameOrdinal.loadGrams)
        assertEquals(9, sameOrdinal.reps)
        assertEquals(ReasonCode.LAST_COMPARABLE_SET, sameOrdinal.reason.code)
        val returning = PainState().report(end).answerStillInPain(false)
        assertNull(workTarget(slot, 2, null, history, gear, returning, activeRecords = active)!!.loadGrams)
        assertNull(workTarget(slot, 2, null, history, gear, PainState().report(end), activeRecords = active))
    }

    @Test fun mostRecentClusterSuppliesActualMiniSetRepsAndPendingLoadWins() {
        val pattern = listOf(2, 2, 2)
        val cluster = slot.copy(clusterPattern = pattern)
        val history = listOf(session(record(0, reps = listOf(2, 2, 1))))
        val first = workTarget(cluster, 0, 0, history, gear)!!
        assertEquals(40000, first.loadGrams)
        assertEquals(2, first.reps)
        val finalPart = workTarget(cluster, 0, 2, history, gear, pendingLoad = 37500)!!
        assertEquals(37500, finalPart.loadGrams)
        assertEquals(1, finalPart.reps)
        assertEquals(pattern, finalPart.clusterPattern)
        assertEquals(2, workTarget(cluster, 1, 2, history, gear)!!.reps)
    }

    @Test fun rampRoundsDownAtEachStageIncludingIrregularLoadsAndMinimum() {
        val loads = gear.copy(extraLoadsGrams = listOf(23500))
        val targets = rampTargets(exercise, 40000, loads)
        assertEquals(listOf(15000, 23500, 30000), targets.map { it.loadGrams })
        assertEquals(listOf(8, 5, 3), targets.map { it.reps })
        assertTrue(targets.all { it.reason.code == ReasonCode.WARMUP && it.clusterPattern == null })
        for (unknownOrMinimum in listOf(null, 5000)) {
            val light = rampTargets(exercise, unknownOrMinimum, loads).single()
            assertNull(light.loadGrams)
            assertEquals(ReasonCode.LIGHT_WARMUP, light.reason.code)
        }
        assertNull(roundDown(loads.copy(available = false), 40000))
    }

    @Test fun painNeedsAnswerAndRepeatWindowIsInclusiveAndLatched() {
        val first = PainState().report(end)
        assertEquals(PainState(PainStatus.SUSPENDED, end), first.report(end.minusSeconds(1)))
        assertEquals(PainStatus.NEEDS_CHECK, first.status)
        assertEquals(first, first.answerStillInPain(true))
        assertEquals(PainStatus.RETURNING, first.answerStillInPain(false).status)
        val cutoff = end.plus(Duration.ofDays(14))
        val suspended = first.answerStillInPain(false).finishReturn().report(cutoff)
        assertEquals(PainStatus.SUSPENDED, suspended.status)
        assertEquals(suspended, suspended.answerStillInPain(false))
        assertEquals(PainStatus.SUSPENDED, suspended.report(cutoff.plus(Duration.ofDays(100))).status)
        assertEquals(PainStatus.RETURNING, suspended.reactivateManually().status)
        assertEquals(PainStatus.NEEDS_CHECK, first.report(cutoff.plusNanos(1)).status)
        val history = listOf(session(record(0, 40000, listOf(12))))
        assertNull(workTarget(slot, 0, null, history, gear, suspended))
        assertNull(workTarget(slot, 0, null, history, gear, first))
        val reduced = workTarget(slot, 0, null, history, gear, first.answerStillInPain(false))!!
        assertEquals(35000, reduced.loadGrams)
        assertEquals(8, reduced.reps)
        assertEquals(ReasonCode.PAIN_RETURN, reduced.reason.code)
    }

    @Test fun bodyweightReturnStepsDownEvenFromNegativeAssistanceAndSeparatesLoadModes() {
        val bw = slot.copy(exercise = exercise.copy(loadType = LoadType.BODYWEIGHT))
        val assistedGear = gear.copy(minGrams = -50000)
        val pain = PainState().report(end).answerStillInPain(false)
        val history = listOf(session(record(0, -20000).copy(loadType = LoadType.BODYWEIGHT), daysAgo = 10),
            session(record(0, 5000).copy(loadType = LoadType.BODYWEIGHT)))
        val target = workTarget(bw, 0, null, history, assistedGear, pain, BodyweightMode.ASSISTED)!!
        assertEquals(-30000, target.loadGrams)
        assertEquals(ReasonCode.PAIN_RETURN, target.reason.code)
        assertEquals(5000, workTarget(bw, 0, null, history, assistedGear, mode = BodyweightMode.WEIGHTED)!!.loadGrams)
        assertNull(workTarget(bw, 0, null, history, assistedGear, mode = BodyweightMode.UNASSISTED)!!.loadGrams)
        assertNull(workTarget(bw, 0, null, history, gear.copy(minGrams = 0), mode = BodyweightMode.ASSISTED)!!.loadGrams)
        val offGrid = listOf(session(record(0, -17000).copy(loadType = LoadType.BODYWEIGHT)))
        assertEquals(-25000, workTarget(bw, 0, null, offGrid, assistedGear, pain)!!.loadGrams)
        val unassisted = listOf(session(record(0, 0).copy(loadType = LoadType.BODYWEIGHT)))
        val minimum = workTarget(bw, 0, null, unassisted, gear.copy(minGrams = 0), pain)!!
        assertEquals(0, minimum.loadGrams)
        assertEquals(ReasonCode.PAIN_RETURN_AT_MINIMUM, minimum.reason.code)
        assertTrue(rampTargets(bw.exercise, -20000, assistedGear).all { it.loadGrams!! < -20000 })
    }

    @Test fun cycleFollowsLatestCompletedSessionIncludingShortAcrossAbsence() {
        val complete = session(daysAgo = 9).copy(variant = SessionVariant.SHORT)
        val incomplete = session().copy(type = SessionType.LOWER_B, status = SessionStatus.INCOMPLETE)
        val active = session().copy(type = SessionType.UPPER_B, status = SessionStatus.ACTIVE)
        assertEquals(SessionType.UPPER_A, nextSession(listOf(incomplete, active)))
        assertEquals(SessionType.UPPER_B, nextSession(listOf(incomplete, complete, active)))
        for (type in splitCycle) {
            assertEquals(splitCycle[(type.ordinal + 1) % 4], nextSession(listOf(complete.copy(type = type))))
        }
        assertEquals(SessionVariant.SHORT, defaultVariant(54))
        assertEquals(SessionVariant.FULL, defaultVariant(55))
    }
}
