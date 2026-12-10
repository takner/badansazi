package tech.levian.body.testing

import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import tech.levian.body.model.*

class FakePlanningTest {
    @Test fun newUserCanResumePartiallyAnsweredScreening() = runBlocking {
        val app = fakeApp(FakeScenario.FIRST_RUN, clock)
        assertEquals(OnboardingStep.DISCLAIMER, app.onboarding.state.first().currentStep)
        app.onboarding.save(OnboardingAnswer.Disclaimer(clock.instant()))
        app.onboarding.save(OnboardingAnswer.Profile(GoalType.PERFORMANCE, 28, Experience.BEGINNER, 25))
        val partial = HealthAnswers(conditions = mapOf(HealthTag.SHOULDER to HealthAnswer.UNKNOWN))
        app.health.update(partial)
        assertEquals(OnboardingStep.HEALTH, app.onboarding.state.first().currentStep)
        assertEquals(partial, app.onboarding.state.first().health?.answers)
        assertNull(app.plan.next.first())
        assertTrue(app.session.start(SessionVariant.SHORT, emptyMap()) is StartResult.GateClosed)
    }

    @Test fun allConditionsAndRedFlagsCloseUntilResolved() = runBlocking {
        val app = fakeApp(FakeScenario.HEALTH_GATE_CLOSED, clock)
        val clear = app.health.screening.first().answers.copy(redFlags = RedFlag.entries.associateWith { HealthAnswer.NO })
        for (flag in RedFlag.entries) for (answer in listOf(HealthAnswer.YES, HealthAnswer.UNKNOWN)) {
            app.health.update(clear.copy(redFlags = clear.redFlags + (flag to answer)))
            assertEquals(TrainingGate.Blocked(setOf(flag)), app.health.gate.first())
            assertNull(app.plan.preview(SessionVariant.FULL))
            assertTrue(app.session.start(SessionVariant.SHORT, emptyMap()) is StartResult.GateClosed)
        }
        val date = LocalDate.now(clock)
        app.health.confirmClearance(date)
        assertEquals(TrainingGate.Open, app.health.gate.first())
        for (tag in HealthTag.entries) for (answer in listOf(HealthAnswer.YES, HealthAnswer.UNKNOWN)) {
            app.health.update(clear.copy(conditions = clear.conditions + (tag to answer)))
            if (tag == HealthTag.PREGNANCY) {
                assertEquals(TrainingGate.Blocked(emptySet(), true), app.health.gate.first())
                app.health.confirmClearance(date)
            }
            assertEquals(TrainingGate.NeedsSpecialistLimits(setOf(tag)), app.health.gate.first())
            assertTrue(app.plan.substitutes(SessionType.UPPER_A, 0).isEmpty())
            app.health.setMovementLimits(setOf(BioTag.OVERHEAD), true, null)
            assertEquals(TrainingGate.Open, app.health.gate.first())
            assertFalse(app.plan.next.first()!!.slots.any { BioTag.OVERHEAD in it.exercise.tags })
        }
        app.health.update(clear.copy(currentPain = HealthAnswer.UNKNOWN))
        assertEquals(TrainingGate.NeedsSpecialistLimits(emptySet(), currentPain = true), app.health.gate.first())
        app.health.update(HealthAnswers())
        assertEquals(TrainingGate.NeedsScreening, app.health.gate.first())
        assertNull(app.plan.next.first())
    }

    @Test fun changedAnswersKeepExistingMovementLimits() = runBlocking {
        val app = fakeApp(clock = clock)
        app.health.setMovementLimits(setOf(BioTag.OVERHEAD), true, null)
        val original = app.health.screening.first().answers
        app.health.update(original.copy(conditions = original.conditions + (HealthTag.NECK to HealthAnswer.YES)))
        assertTrue(app.health.gate.first() is TrainingGate.NeedsSpecialistLimits)
        app.health.update(original)
        val plan = requireNotNull(app.plan.next.first())
        assertTrue(plan.slots.none { BioTag.OVERHEAD in it.exercise.tags })
        assertTrue(app.health.screening.first().limits.single().fromSpecialist)
    }

    @Test fun limitsMissingEquipmentAndNoFloorApplyToAllRoutes() = runBlocking {
        val app = fakeApp(clock = clock)
        val history = app.history.sessions.first()
        val cable = app.equipment.equipment.first().single { it.type == "cable" }
        app.equipment.update(cable.copy(available = false))
        for (tag in BioTag.entries) {
            app.health.setMovementLimits(setOf(tag), false, null)
            for (variant in SessionVariant.entries) {
                val plan = requireNotNull(app.plan.preview(variant))
                for (slot in plan.slots) {
                    val options = app.plan.substitutes(plan.type, slot.order)
                    assertTrue(options.none { candidate -> plan.slots.any { it.exercise.id == candidate.id } })
                    for (exercise in options + slot.exercise) {
                        assertFalse(tag in exercise.tags)
                        assertFalse(BioTag.FLOOR_CONTACT in exercise.tags)
                        assertFalse("cable" in exercise.requiredEquipmentTypes)
                    }
                }
            }
        }
        assertEquals(history, app.history.sessions.first())
        val empty = fakeApp(FakeScenario.ALL_FILTERED, clock)
        assertEquals(7, empty.plan.next.first()!!.removed.size)
        assertTrue(empty.plan.next.first()!!.slots.isEmpty())
        assertEquals(StartResult.NoAllowedExercises, empty.session.start(SessionVariant.FULL, emptyMap()))
        assertNull(empty.session.active.first())
    }

    @Test fun preferencesSubstitutionsAndEquipmentSteps() = runBlocking {
        val app = fakeApp(clock = clock)
        assertEquals(52500, app.equipment.loadStep("barbell", 50000, true))
        assertNull(app.equipment.loadStep("barbell", 20000, false))
        for (bodyweight in listOf(false, true)) for (clusters in listOf(false, true)) {
            app.onboarding.save(OnboardingAnswer.TrainingStyle(bodyweight, clusters))
            val plan = requireNotNull(app.plan.preview(SessionVariant.FULL))
            assertEquals(bodyweight, plan.slots.any { it.exercise.loadType == LoadType.BODYWEIGHT })
            assertEquals(clusters, plan.slots.first().clusterPattern != null)
        }
        assertEquals(StartResult.InvalidSwap(0), app.session.start(SessionVariant.SHORT, mapOf(0 to "lat_pulldown")))
        assertNull(app.session.active.first())
        app.session.start(SessionVariant.SHORT, mapOf(0 to "dumbbell_bench_press"))
        val plan = app.session.active.first()!!.preview
        assertEquals(listOf(3, 2, 2), plan.slots.map { it.plannedSets })
        assertEquals("dumbbell_bench_press", plan.slots.first().exercise.id)
        assertEquals(ReasonCode.SUBSTITUTED, plan.slots.first().reason.code)
    }

    @Test fun backupPreviewAndWrongPasswordLeaveCurrentStateIntact() = runBlocking {
        val app = fakeApp(FakeScenario.NO_HISTORY, clock)
        app.session.start(SessionVariant.FULL, emptyMap())
        val original = app.session.active.first()
        val key = "fixture".toCharArray()
        val exported = app.backup.export("memory", key, false) as BackupResult.Exported
        app.session.finish()
        assertEquals(InspectResult.Valid(exported.info), app.backup.inspect("memory", key))
        assertEquals(RestoreResult.Failed(BackupFailure.WRONG_PASSWORD), app.backup.restore("memory", charArrayOf('x')))
        assertNull(app.session.active.first())
        assertEquals(RestoreResult.Restored(exported.info), app.backup.restore("memory", key))
        assertEquals(original, app.session.active.first())
        assertTrue(app.history.sessions.first().isEmpty())
        assertEquals(UpdateCheck.Offline, app.updates.check())
    }
}
