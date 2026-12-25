package tech.levian.body.data

import java.time.Instant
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
class StartLoadTest {
    private val data = TrainingData.load(RuntimeEnvironment.getApplication().assets)
    private val catalog = data.exercises.associateBy { it.id }
    private val context = RuntimeEnvironment.getApplication()
    private val fullGym = defaultGear(context, data) + machineGear(context, data)
    private val base = PlanInputs(HealthScreening(HealthAnswers(HealthTag.entries.associateWith { HealthAnswer.NO },
        RedFlag.entries.associateWith { HealthAnswer.NO }, HealthAnswer.NO, HealthAnswer.NO)),
        fullGym, web = true)
    private val person = StartProfile(80000, 30, Experience.BEGINNER, base.screening)
    private val now = Instant.parse("2026-01-03T12:00:00Z")
    private val press = "machine_chest_press"
    private fun equipment(id: String) = fullGym.first { it.type == catalog.getValue(id).equipmentType }
    private fun slot(id: String) = PlannedSlot(0, catalog.getValue(id), equipment(id).id, 3, null, 90, null,
        Reason(ReasonCode.PLANNED))
    private fun first(id: String = press, profile: StartProfile? = person, gear: Equipment = equipment(id)) =
        progressionTarget(slot(id), 0, null, emptyList(), gear, now, true, start = profile)!!

    @Test fun allCatalogLoadsAreMonotoneAndOnTheRealGrid() {
        assertEquals(98, EngineConfig.startPercent.size)
        assertEquals(catalog.keys, EngineConfig.startPercent.keys)
        for ((id, percent) in EngineConfig.startPercent) {
            val gear = equipment(id)
            val lift = catalog.getValue(id)
            val target = first(id)
            println("START_LOAD $id ${lift.loadType} $percent ${gear.minGrams} ${gear.stepGrams} ${gear.maxGrams} " +
                "${target.loadGrams} ${target.reason.code} ${lift.careful ?: "-"}")
            assertEquals(ReasonCode.FIRST_LOG, first(id, null).reason.code)
            assertNull(first(id, null).loadGrams)
            if (gear.type == ASSISTED_STATION) assertTrue(percent <= -60)
            else if (lift.loadType == LoadType.BODYWEIGHT) assertEquals(0, percent)
            else assertTrue(id, percent in 1..60)
            var previous: Int? = null
            for (kg in 35..140) {
                val result = first(id, person.copy(weightGrams = kg * 1000))
                val raw = percent * minOf(kg, if (percent < 0) kg else 90) * 10
                val grid = gear.minGrams..gear.maxGrams step gear.stepGrams
                val minimum = grid.first { it != 0 || lift.loadType != LoadType.MACHINE_STACK }
                val expected = grid.lastOrNull { it in minimum..raw }
                    ?: minimum.takeIf { raw > 0 && it * 100 <= raw * 120 }
                assertEquals("$id $kg", expected, result.loadGrams)
                val load = result.loadGrams
                if (load == null) {
                    assertEquals(ReasonCode.START_TOO_HEAVY, result.reason.code)
                    continue
                }
                assertEquals(ReasonCode.START_ESTIMATE, result.reason.code)
                if (previous != null) assertTrue(id, if (percent < 0) previous >= load else previous <= load)
                previous = load
            }
        }
    }

    @Test fun exactFactorsAndMinimumToleranceUseUnroundedGrams() {
        val gear = equipment(press).copy(stepGrams = 1)
        fun load(profile: StartProfile) = first(profile = profile, gear = gear).loadGrams
        assertEquals(24000, load(person))
        assertEquals(16500, load(person.copy(weightGrams = null, experience = null)))
        assertEquals(27000, load(person.copy(weightGrams = 123000)))
        assertEquals(26400, load(person.copy(experience = Experience.INTERMEDIATE)))
        assertEquals(28800, load(person.copy(experience = Experience.ADVANCED)))
        assertEquals(24000, load(person.copy(ageYears = 49)))
        assertEquals(19200, load(person.copy(ageYears = 50)))
        assertEquals(15360, load(person.copy(ageYears = 50, screening = HealthScreening(HealthAnswers()))))
        assertEquals(19200, load(person.copy(unresolvedPain = true)))
        for (tag in BioTag.entries) assertEquals(19200, load(person.copy(screening =
            base.screening.copy(limits = listOf(MovementLimits(setOf(tag), true, null))))))
        val answers = base.screening.answers
        for (answer in listOf(HealthAnswer.YES, HealthAnswer.UNKNOWN)) {
            val checks = HealthTag.entries.map { answers.copy(conditions = answers.conditions + (it to answer)) } +
                RedFlag.entries.map { answers.copy(redFlags = answers.redFlags + (it to answer)) } +
                listOf(answers.copy(currentPain = answer), answers.copy(relatedSurgery = answer))
            for (check in checks) assertEquals(19200, load(person.copy(screening = HealthScreening(check))))
        }
        assertEquals(28800, first(gear = gear.copy(minGrams = 28800)).loadGrams)
        assertNull(first(gear = gear.copy(minGrams = 28801)).loadGrams)
        assertNull(first(profile = person.copy(weightGrams = 79999), gear = gear.copy(minGrams = 28800)).loadGrams)
        assertEquals(23999, first(gear = equipment(press).copy(extraLoadsGrams = listOf(23999, 24001))).loadGrams)
        assertEquals(20000, first("smith_incline_press").loadGrams)
        assertEquals(7500, first("dumbbell_bench_press").loadGrams)
        assertEquals(15000, first("plate_loaded_chest_press").loadGrams)
        assertEquals(10000, first("ez_bar_curl").loadGrams)
        for (id in listOf("assisted_pull_up", "assisted_dip")) {
            assertEquals(-50000, first(id).loadGrams)
            assertEquals(-65000, first(id, person.copy(weightGrams = 100001, experience = Experience.ADVANCED)).loadGrams)
            assertEquals(-60000, first(id, person.copy(ageYears = 50, unresolvedPain = true)).loadGrams)
            assertNull(first(id, gear = equipment(id).copy(minGrams = -45000)).loadGrams)
        }
    }

    @Test fun zeroOriginStacksRequireARealSettingWithinTwentyPercent() {
        val id = "cable_lateral_raise"
        val gear = equipment(id)
        assertEquals(ReasonCode.START_TOO_HEAVY, first(id).reason.code)
        assertNull(first("cable_external_rotation").loadGrams)
        assertEquals(5000, first("low_to_high_cable_fly").loadGrams)
        assertEquals(2880, first(id, gear = gear.copy(stepGrams = 2880)).loadGrams)
        assertNull(first(id, gear = gear.copy(stepGrams = 2881)).loadGrams)
        assertEquals(2500, first(id, gear = gear.copy(extraLoadsGrams = listOf(2500))).loadGrams)
        assertNull(first(id, gear = gear.copy(maxGrams = 0)).loadGrams)
        assertEquals(0, first("plate_loaded_chest_press", person.copy(weightGrams = 20000)).loadGrams)
        assertEquals(0, first("pull_up").loadGrams)
    }

    @Test fun actualLoadAndExistingRulesTakePriority() {
        val slot = slot(press)
        val gear = equipment(press)
        val set = SetRecord(1, SetPosition(1, 0, false, 0, null), press, gear.id, slot.exercise.loadType,
            15000, listOf(10), SetRating.OK, 2, SetStatus.DONE, now, 20000, ReasonCode.START_ESTIMATE)
        fun next(record: SetRecord, allow: Boolean = true, machine: Equipment = gear) =
            progressionTarget(slot, 1, null, emptyList(), machine, now, allow, activeRecords = listOf(record), start = person)!!.loadGrams
        val easy = set.copy(rating = SetRating.EASY)
        assertEquals(15000, next(set))
        assertEquals(12000, next(set, machine = gear.copy(stepGrams = 4000)))
        assertEquals(16000, next(easy, machine = gear.copy(stepGrams = 4000)))
        assertEquals(12000, next(easy, false, gear.copy(stepGrams = 4000)))
        assertEquals(10000, next(set.copy(rating = SetRating.HARD)))
        assertEquals(20000, next(easy))
        assertEquals(15000, next(easy.copy(reasonCode = ReasonCode.PREVIOUS_SET_THIS_SESSION)))
        assertEquals(15000, next(easy, false))
        assertEquals(15000, next(easy, machine = gear.copy(maxGrams = 15000, extraLoadsGrams = listOf(20001))))
        assertEquals(16500, next(easy, machine = gear.copy(stepGrams = 500, maxGrams = 15000, extraLoadsGrams = listOf(16500))))
        assertEquals(15000, next(easy, machine = gear.copy(stepGrams = 500, maxGrams = 15000, extraLoadsGrams = listOf(16501))))
        assertNull(progressionTarget(slot, 0, null, emptyList(), gear, now, true, PainState(PainStatus.RETURNING), start = person)!!.loadGrams)
        assertNull(progressionTarget(slot, 0, null, emptyList(), gear, now, true, deload = DeloadCause.TRAINING_WEEKS, start = person)!!.loadGrams)
        assertNull(progressionTarget(slot.copy(clusterPattern = listOf(2, 2, 2)), 0, 0, emptyList(), gear, now, true, start = person)!!.loadGrams)
        val last = SessionSummary(1, SessionType.UPPER_A, SessionVariant.FULL, SessionStatus.COMPLETED,
            now, now, 3, listOf(set), emptyList(), plannedSlots = listOf(slot))
        for (record in listOf(set, set.copy(reps = listOf(2, 2, 2)))) {
            val history = listOf(last.copy(records = listOf(record)))
            if (record.reps.size == 1) assertEquals(12000, progressionTarget(slot, 0, null, history,
                gear.copy(stepGrams = 4000), now, true, deload = DeloadCause.TRAINING_WEEKS, start = person)!!.loadGrams)
            val original = progressionTarget(slot, 0, null, history, gear, now, true)
            assertNotNull(original?.loadGrams)
            assertEquals(original, progressionTarget(slot, 0, null, history, gear, now, true, start = person))
        }
    }
}
