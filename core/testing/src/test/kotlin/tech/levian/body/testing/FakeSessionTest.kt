package tech.levian.body.testing

import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import tech.levian.body.contract.AppContainer
import tech.levian.body.model.*

internal val clock: Clock = Clock.fixed(Instant.parse("2024-04-08T14:00:00Z"), ZoneOffset.UTC)

private suspend fun AppContainer.active() = requireNotNull(session.active.first())
private suspend fun AppContainer.position() = requireNotNull(active().position)

class FakeSessionTest {
    @Test fun completeUpperAThroughPublicContracts() = runBlocking {
        val app = fakeApp(clock = clock)
        val plan = requireNotNull(app.plan.next.first())
        assertEquals(7, plan.slots.size)
        assertEquals(21, plan.slots.sumOf { it.plannedSets })
        assertTrue(app.session.start(SessionVariant.FULL, emptyMap()) is StartResult.Started)
        for (slot in plan.slots) {
            if (slot.order == 0) {
                for ((index, load) in listOf(20000, 30000, 40000).withIndex()) {
                    val cursor = app.position()
                    assertEquals(index, cursor.setIndex)
                    assertTrue(cursor.isWarmup)
                    val target = requireNotNull(app.active().target)
                    assertEquals(load, target.loadGrams)
                    assertEquals(LogResult.Saved(cursor), app.session.logWarmup(cursor, load, target.reps))
                    assertEquals(LogResult.AlreadyLogged(cursor), app.session.logWarmup(cursor, load, target.reps))
                    app.timer.skip()
                }
            }
            repeat(slot.plannedSets) { index ->
                val pattern = slot.clusterPattern
                if (pattern != null) {
                    repeat(pattern.size) { part ->
                        val at = app.position()
                        assertEquals(part, at.clusterPart)
                        assertEquals(index, at.setIndex)
                        val actual = if (part == pattern.lastIndex) 1 else 2
                        val result = if (part == pattern.lastIndex) app.session.finishCluster(at, 50000, actual, SetRating.OK)
                            else app.session.logClusterPart(at, 50000, actual)
                        assertEquals(LogResult.Saved(at), result)
                        val kind = if (part == pattern.lastIndex) TimerKind.CLUSTER_INTER else TimerKind.CLUSTER_INTRA
                        assertEquals(TimerState.Running(kind, clock.instant().plusSeconds(if (part == 2) 150 else 20), clock.instant()), app.timer.state.first())
                        app.timer.skip()
                    }
                } else {
                    val at = app.position()
                    assertEquals(slot.order, at.slotOrder)
                    val target = requireNotNull(app.active().target)
                    assertEquals(LogResult.Saved(at), app.session.logSet(at, requireNotNull(target.loadGrams), target.reps, SetRating.OK))
                    assertEquals(TimerState.Running(TimerKind.REST, clock.instant().plusSeconds(slot.restSeconds.toLong()), clock.instant()), app.timer.state.first())
                    app.timer.skip()
                }
            }
        }
        assertNull(app.active().position)
        val firstWork = app.active().records.first { !it.position.isWarmup }
        assertEquals(listOf(6), firstWork.reps)
        assertEquals(LogResult.Saved(firstWork.position), app.session.editSet(firstWork.id, 50000, listOf(8), SetRating.EASY))
        val summary = requireNotNull(app.session.finish())
        assertEquals(21, summary.doneWorkSets)
        assertEquals(24, summary.records.size)
        assertEquals(8, summary.records.first { it.id == firstWork.id }.reps.sum())
        assertEquals(SessionStatus.COMPLETED, summary.status)
        assertEquals(summary, app.history.sessions.first().first())
        assertEquals(summary, app.session.finish())
        assertNull(app.session.active.first())
        assertEquals(TimerState.Idle, app.timer.state.first())
    }

    @Test fun simultaneousTapsUndoAndTimerDeadline() = runBlocking {
        val app = fakeApp(FakeScenario.INTERRUPTED_SESSION, clock)
        val original = app.active()
        assertEquals(1, original.doneWorkSets)
        app.timer.skip()
        val at = app.position()
        val taps = List(2) { async(Dispatchers.Default) { app.session.logSet(at, 50000, 8, SetRating.OK) } }.awaitAll()
        assertEquals(setOf(LogResult.Saved(at), LogResult.AlreadyLogged(at)), taps.toSet())
        val next = app.position()
        assertEquals(LogResult.Failed(LogFailure.REST_RUNNING), app.session.logSet(next, 50000, 8, SetRating.OK))
        app.timer.adjust(30)
        assertEquals(TimerState.Running(TimerKind.REST, clock.instant().plusSeconds(120), clock.instant()), app.timer.state.first())
        assertEquals(LogResult.Saved(at), app.session.undo(at))
        assertEquals(at, app.position())
        assertEquals(TimerState.Idle, app.timer.state.first())
        assertEquals(LogResult.Saved(at), app.session.logSet(at, 50000, 8, SetRating.OK))
        app.timer.adjust(-120)
        assertEquals(TimerState.Finished(TimerKind.REST), app.timer.state.first())
        assertEquals(LogResult.Failed(LogFailure.UNDO_EXPIRED), app.session.undo(at))
        assertEquals(LogResult.Saved(next), app.session.logSet(next, 50000, 8, SetRating.OK))
        assertEquals(3, app.active().records.count { !it.position.isWarmup })
        assertEquals(LogResult.Saved(next), app.session.undo(next))
        assertEquals(2, app.active().records.count { !it.position.isWarmup })
    }

    @Test fun painStopsOriginalAndSwappingRejectsOldTaps() = runBlocking {
        val app = fakeApp(FakeScenario.INTERRUPTED_SESSION, clock)
        val at = app.position()
        val choices = app.session.reportPain(at, BodyArea.SHOULDER, null)
        assertEquals("dumbbell_bench_press", choices.first().id)
        assertEquals(2, app.active().records.count { it.status == SetStatus.SKIPPED_PAIN })
        assertEquals(BodyArea.SHOULDER, app.active().painEvents.single().area)
        val decision = app.position()
        assertEquals(LogResult.StalePosition(decision), app.session.logSet(at, 50000, 8, SetRating.OK))
        assertEquals(LogResult.Failed(LogFailure.PAIN_DECISION_REQUIRED), app.session.logSet(decision, 50000, 8, SetRating.OK))
        assertEquals(LogResult.Saved(decision), app.session.swap(decision, choices.first().id))
        assertFalse(app.active().awaitingPainDecision)
        assertNull(app.active().target?.loadGrams)
        val replaced = app.position()
        assertEquals(LogResult.StalePosition(replaced), app.session.swap(decision, choices.first().id))
        assertFalse(app.plan.substitutes(SessionType.UPPER_A, 0).any { it.id == "barbell_bench_press" })
        assertEquals(LogResult.Saved(replaced), app.session.skipSlot(replaced))
        val normal = app.position()
        assertEquals(1, normal.slotOrder)
        app.session.logSet(normal, 12500, 9, SetRating.HARD)
        val set = app.active().records.last()
        val next = app.position()
        assertEquals(LogResult.Saved(normal), app.session.deleteSet(set.id))
        assertEquals(next, app.position())
        val summary = requireNotNull(app.session.finish())
        assertEquals(SessionStatus.INCOMPLETE, summary.status)
        assertEquals(2, summary.skippedPainSets)
        assertEquals(6, summary.workReps)
    }

    @Test fun emptyInterruptedMissedAndRetryableFixtures() = runBlocking {
        val fresh = fakeApp(FakeScenario.NO_HISTORY, clock)
        assertTrue(fresh.history.sessions.first().isEmpty())
        fresh.session.start(SessionVariant.FULL, emptyMap())
        assertNull(fresh.active().target?.loadGrams)
        val missed = fakeApp(FakeScenario.MISSED_DAY, clock)
        assertNotNull(missed.plan.next.first()?.missedTrainingDate)
        val interrupted = fakeApp(FakeScenario.INTERRUPTED_SESSION, clock)
        assertTrue(interrupted.session.start(SessionVariant.FULL, emptyMap()) is StartResult.AlreadyActive)
        val app = fakeApp(FakeScenario.SAVE_FAILURE, clock)
        val before = app.active()
        val at = requireNotNull(before.position)
        assertEquals(LogResult.Failed(LogFailure.SAVE_FAILED), app.session.logWarmup(at, 20000, 8))
        assertEquals(before, app.active())
        assertEquals(TimerState.Idle, app.timer.state.first())
        assertEquals(LogResult.Saved(at), app.session.logWarmup(at, 20000, 8))
    }
}
