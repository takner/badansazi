package tech.levian.body.data

import androidx.room.Room
import androidx.room.withTransaction
import java.time.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import tech.levian.body.model.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FirstTrainingWeekTest {
    @Test fun saturdaySetupAndWorkoutLeaveMondayMissedOnTuesday() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val data = TrainingData.load(context.assets)
        val zone = ZoneId.of("Asia/Tehran")
        val saturday = LocalDate.of(2026, 12, 12)
        fun morning(date: LocalDate) = Clock.fixed(date.atTime(10, 0).atZone(zone).toInstant(), zone)
        val db = Room.inMemoryDatabaseBuilder(context, GymDatabase::class.java).build()
        try {
            val setup = morning(saturday)
            val gym = GymRepositories(db, data, setup)
            gym.save(OnboardingAnswer.Disclaimer(setup.instant()))
            gym.save(OnboardingAnswer.Profile(GoalType.PERFORMANCE, 30, Experience.INTERMEDIATE, 60))
            gym.update(HealthAnswers(HealthTag.entries.associateWith { HealthAnswer.NO },
                RedFlag.entries.associateWith { HealthAnswer.NO }, HealthAnswer.NO, HealthAnswer.NO))
            gym.save(OnboardingAnswer.Gym(defaultGear(context, data), DumbbellEntryMode.PER_HAND))
            gym.save(OnboardingAnswer.TrainingStyle(bodyweight = true, clusters = false))
            gym.save(OnboardingAnswer.Schedule(setOf(DayOfWeek.SATURDAY, DayOfWeek.MONDAY,
                DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY), LocalTime.of(18, 0), true))

            assertTrue(gym.start(SessionVariant.FULL, emptyMap()) is StartResult.Started)
            while (true) {
                val at = gym.active.first()?.position ?: break
                val saved = if (at.isWarmup) gym.logWarmup(at, 0, 8) else gym.logSet(at, 0, 8, SetRating.OK)
                assertEquals(LogResult.Saved(at), saved)
                gym.timer.skip()
            }
            assertEquals(SessionStatus.COMPLETED, gym.finish()!!.status)

            val tuesday = morning(saturday.plusDays(3))
            val store = GymStore(db, data, tuesday)
            val home = GymRepositories(store)
            val expectedDebt = store.transaction {
                listOf(SessionType.LOWER_A, SessionType.UPPER_B, SessionType.LOWER_B).flatMap {
                    store.planner.preview(it, SessionVariant.FULL, store.inputs())!!.slots
                }.groupBy { it.exercise.primaryMuscle }.mapValues { (_, slots) -> slots.sumOf { it.plannedSets } }
            }
            val profile = db.withTransaction { requireNotNull(db.gym().profile()) }
            val saved = requireNotNull(gym.state.first().schedule)
            val legacy = """{"days":["SATURDAY","MONDAY","WEDNESDAY","THURSDAY"],"time":"18:00","canReschedule":true}"""
            val cases = mapOf(
                "Saturday setup" to profile,
                "0.1 schedule opened on Tuesday" to profile.copy(schedule = legacy),
                // Saturday's session still determines rotation. Its completion and sets
                // must not pay for any of the three obligations of a new Sunday schedule.
                "Sunday schedule start" to profile.copy(schedule = saved.copy(effectiveFrom = saturday.plusDays(1)).pack()),
            )
            for ((case, row) in cases) {
                db.withTransaction { db.gym().put(row) }
                val preview = requireNotNull(home.next.first())
                assertEquals(case, saturday.plusDays(2), preview.missedTrainingDate)
                assertEquals(case, SessionType.LOWER_A, preview.type)
                assertEquals(case, MissedWeek(expectedDebt, 3, 3, 3), preview.missedWeek)
            }
        } finally {
            db.close()
        }
    }
}
