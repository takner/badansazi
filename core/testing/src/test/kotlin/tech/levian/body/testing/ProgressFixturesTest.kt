package tech.levian.body.testing

import java.time.*
import javax.imageio.ImageIO
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import tech.levian.body.model.*

class ProgressFixturesTest {
    private val clock = Clock.fixed(Instant.parse("2025-06-10T10:00:00Z"), ZoneOffset.UTC)
    private fun app(scenario: FakeScenario) = fakeApp(scenario, clock)

    @Test fun examplesCanBeTracedToDatedMeasurementsAndCompletedClusters() = runBlocking {
        val app = app(FakeScenario.GOAL_K)
        val report = requireNotNull(app.goals.report.first())
        assertEquals(41, report.overallPercent)
        val weight = report.indicators.single { it.kind == IndicatorKind.WEIGHT }
        val recent = app.goals.measurements(MeasureKind.WEIGHT).first().take(3)
        assertEquals(recent.map { it.value }.average().toInt(), weight.current)
        assertEquals(recent.size, weight.samples)
        assertEquals(recent.first().at, weight.measuredAt)
        assertEquals(4, report.lifts.size)
        for (lift in report.lifts) {
            val source = requireNotNull(lift.lift)
            val sets = app.history.exercise(source.exerciseId).first()
            assertEquals(4, sets.size)
            assertTrue(sets.all { it.reps == listOf(2, 2, 2) && it.loadGrams == lift.current })
            assertEquals(sets.maxOf { it.loggedAt }, lift.measuredAt)
        }
        for ((scenario, result) in listOf(FakeScenario.GOAL_L_IN_RANGE to 100, FakeScenario.GOAL_L_OUT_OF_RANGE to 50)) {
            val sample = requireNotNull(app(scenario).goals.report.first())
            assertEquals(result, sample.overallPercent)
            assertEquals(if (result == 100) IndicatorState.IN_RANGE else IndicatorState.OUT_OF_RANGE,
                sample.indicators.single().state)
        }
    }

    @Test fun exceptionalStatesAndVisibilityAreReachable() = runBlocking {
        assertNull(app(FakeScenario.NO_GOAL).goals.goal.first())
        for ((scenario, expected) in mapOf(FakeScenario.TOO_LITTLE_DATA to IndicatorState.NOT_ENOUGH_DATA,
            FakeScenario.STALE to IndicatorState.STALE, FakeScenario.OPPOSITE_DIRECTION to IndicatorState.OPPOSITE_DIRECTION,
            FakeScenario.PASSED_TARGET to IndicatorState.PASSED_TARGET)) {
            val report = requireNotNull(app(scenario).goals.report.first())
            val indicator = report.indicators.single()
            assertEquals(expected, indicator.state)
            when (expected) {
                IndicatorState.NOT_ENOUGH_DATA -> assertNull(report.overallPercent)
                IndicatorState.STALE -> assertTrue(indicator.measuredAt!! < clock.instant().minus(Duration.ofDays(7)))
                IndicatorState.OPPOSITE_DIRECTION -> assertEquals(0, report.overallPercent)
                IndicatorState.PASSED_TARGET -> assertEquals(100, report.overallPercent)
                else -> error("Unexpected scenario")
            }
        }
        val goals = app(FakeScenario.NUMBERS_HIDDEN).goals
        assertTrue(goals.report.first()!!.numbersHidden)
        assertNull(goals.report.first()!!.overallPercent)
        assertFalse(goals.numbersVisible.first())
        assertEquals(SaveResult.SAVED, goals.setNumbersVisible(true))
        assertEquals(41, goals.report.first()!!.overallPercent)
    }

    @Test fun editingPreservesBaselineUntilConfirmedAndMeasurementsUpdateTheReport() = runBlocking {
        val goals = app(FakeScenario.NO_GOAL).goals
        val draft = GoalDraft(GoalDirection.GAIN, Span(70_000, 75_000))
        assertEquals(SaveResult.SAVED, goals.save(draft, false))
        val edited = draft.copy(weight = Span(72_000, 78_000))
        goals.save(edited, false)
        assertEquals(70_000, goals.goal.first()!!.weight!!.start)
        goals.save(edited, true)
        assertEquals(72_000, goals.goal.first()!!.weight!!.start)
        repeat(3) { goals.addMeasurement(MeasureKind.WEIGHT, 75_000, clock.instant().minus(Duration.ofDays(it.toLong()))) }
        assertEquals(50, goals.report.first()!!.overallPercent)
        val id = goals.measurements(MeasureKind.WEIGHT).first().first().id
        assertEquals(SaveResult.SAVED, goals.deleteMeasurement(id))
        assertNull(goals.report.first()!!.overallPercent)
    }

    @Test fun photoBytesComparisonIntervalDeletionAndFocusRespondToActions() = runBlocking {
        assertTrue(app(FakeScenario.NO_PHOTOS).photos.photos.first().isEmpty())
        val first = app(FakeScenario.FIRST_PHOTO).photos
        assertEquals(1, first.photos.first().size)
        assertNull(first.comparison.first())
        val app = app(FakeScenario.DUE_COMPARISON)
        val photos = app.photos
        assertEquals(2L, photos.comparison.first()!!.earlier.id)
        assertEquals(SaveResult.INVALID_INPUT, photos.setComparisonDays(43))
        assertEquals(SaveResult.SAVED, photos.setComparisonDays(42))
        assertEquals(1L, photos.comparison.first()!!.earlier.id)
        photos.delete(1)
        assertNull(photos.comparison.first())
        assertNull(photos.thumbnail(1))
        assertNull(photos.full(1))
        val input = byteArrayOf(1, 2, 3)
        for (pose in PhotoPose.entries) {
            assertEquals(SaveResult.SAVED, photos.save(input, pose, 37))
            val photo = photos.photos.first().first()
            assertEquals(37L, photo.sessionId)
            val full = requireNotNull(photos.full(photo.id))
            val thumb = requireNotNull(photos.thumbnail(photo.id))
            assertFalse(full.contentEquals(input))
            assertEquals(288, ImageIO.read(full.inputStream()).width)
            assertEquals(72, ImageIO.read(thumb.inputStream()).width)
        }
        assertEquals(SaveResult.SAVED, photos.deleteAll())
        assertTrue(photos.photos.first().isEmpty())
        val chosen = setOf(Muscle.BACK, Muscle.CHEST)
        assertEquals(SaveResult.SAVED, app.focus.setFocus(chosen))
        assertEquals(SaveResult.INVALID_INPUT, app.focus.setFocus(chosen + Muscle.CORE))
        assertEquals(chosen, app.focus.focus.first())
        assertEquals(SaveResult.SAVED, app.focus.setFocus(emptySet()))
    }

    @Test fun failedWritesPreserveStateAndCanBeRetried() = runBlocking {
        val app = app(FakeScenario.PROGRESS_SAVE_FAILURE)
        val before = app.goals.measurements(MeasureKind.ARM).first()
        suspend fun measure() = app.goals.addMeasurement(MeasureKind.ARM, 340, clock.instant())
        assertEquals(SaveResult.UNAVAILABLE, measure())
        assertEquals(before, app.goals.measurements(MeasureKind.ARM).first())
        assertEquals(SaveResult.SAVED, measure())
        suspend fun capture() = app.photos.save(byteArrayOf(1), PhotoPose.SIDE, null)
        assertEquals(SaveResult.UNAVAILABLE, capture())
        assertTrue(app.photos.photos.first().isEmpty())
        assertEquals(SaveResult.SAVED, capture())
        assertEquals(SaveResult.UNAVAILABLE, app.focus.setFocus(setOf(Muscle.BACK)))
        assertTrue(app.focus.focus.first().isEmpty())
    }
}
