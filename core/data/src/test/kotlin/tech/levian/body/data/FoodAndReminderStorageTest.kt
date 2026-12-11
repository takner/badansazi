package tech.levian.body.data

import android.content.Context
import androidx.room.Room
import java.time.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import tech.levian.body.model.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FoodAndReminderStorageTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val db = Room.inMemoryDatabaseBuilder(context,GymDatabase::class.java).build()
    private val data = TrainingData.load(context.assets)
    private val monday = LocalDate.parse("2026-12-14")
    private val clock = Clock.fixed(monday.atTime(18,0).toInstant(ZoneOffset.UTC),ZoneOffset.UTC)
    private fun store(clock: Clock) = GymStore(db,data,clock)
    private val no = HealthAnswers(HealthTag.entries.associateWith { HealthAnswer.NO },
        RedFlag.entries.associateWith { HealthAnswer.NO },HealthAnswer.NO,HealthAnswer.NO)
    private suspend fun setup() {
        val gym = GymRepositories(store(Clock.offset(clock,Duration.ofDays(-2))))
        gym.save(OnboardingAnswer.Disclaimer(clock.instant().minus(Duration.ofDays(2))))
        gym.save(OnboardingAnswer.Profile(GoalType.PERFORMANCE,30,Experience.INTERMEDIATE,60))
        gym.update(no)
        gym.save(OnboardingAnswer.Gym(defaultGear(context,data),DumbbellEntryMode.PER_HAND))
        gym.save(OnboardingAnswer.TrainingStyle(true,false))
        gym.save(OnboardingAnswer.Schedule(setOf(DayOfWeek.MONDAY,DayOfWeek.THURSDAY),LocalTime.NOON,true))
    }
    @After fun close() = db.close()

    @Test fun dayEditsExpireAndReferralLeavesPlainMealLogsAccessible() = runBlocking {
        setup()
        val food = RoomFood(store(clock))
        val start = LocalTime.NOON
        val profile = FoodProfile(start,start.plusHours(9),listOf(start,start.plusHours(8)),start.minusHours(5),
            setOf(Allergen.DAIRY),emptySet(),null,false,null,null,null)
        assertEquals(SaveResult.SAVED,food.save(profile))
        val early = food.today.first()!!
        val choice = early.choices.filterIsInstance<DayChoice.MoveWindow>().single()
        assertEquals(SaveResult.SAVED,food.choose(choice,monday))
        val changed = food.today.first()!!
        assertEquals(choice.start,changed.windowStart)
        val replacement = changed.meals[0].alternatives.first()
        assertEquals(SaveResult.SAVED,food.replace(0,replacement.id,monday))
        assertEquals(replacement,food.today.first()!!.meals.first().dish)
        val next = RoomFood(store(Clock.offset(clock,Duration.ofDays(1))))
        assertEquals(tech.levian.body.engine.foodDay(monday.plusDays(1),profile,data.dishes,false,60),next.today.first())
        assertEquals(SaveResult.NOT_FOUND,next.replace(0,replacement.id,monday))
        GymRepositories(store(clock)).update(no.copy(conditions=no.conditions + (HealthTag.KIDNEY to HealthAnswer.UNKNOWN)))
        assertTrue(food.today.first()!!.referral)
        assertEquals(SaveResult.SAVED,food.addLog(monday,0,null,"یادداشت"))
        assertEquals("یادداشت",food.log(monday).first().single().noteFa)
        assertEquals(SaveResult.SAVED,food.deleteLog(food.log(monday).first().single().id))
    }

    @Test fun concurrentDeliveriesAndMovesUseStoredStateAtDelivery() = runBlocking {
        setup()
        val store = store(clock)
        var permission = false
        val week = RoomWeek(store) { permission }
        val prefs = ReminderSettings(setOf(ReminderKind.MISSED),LocalTime.NOON)
        assertNull(week.schedule().nextCheck)
        assertEquals(SaveResult.SAVED,week.save(prefs))
        assertTrue(week.schedule().nextCheck!! > clock.instant())
        assertNull(week.claim())
        permission = true
        val notices = coroutineScope { List(4) { async { week.claim() } }.awaitAll().filterNotNull() }
        val notice = notices.single()
        assertEquals(ReminderKind.MISSED,notice.kind)
        val preview = requireNotNull(GymRepositories(store).next.first())
        assertEquals(notice.week.debt,preview.missedWeek!!.remainingSets)
        assertEquals(notice.week.required-notice.week.done,preview.missedWeek!!.sessionsLeft)
        assertEquals(monday,preview.missedTrainingDate)
        assertEquals(SaveResult.SAVED,week.moveSession(requireNotNull(notice.moveTo)))
        assertNull(GymRepositories(store).next.first()!!.missedWeek)
        assertEquals(notice.week.done,week.week.first()!!.done)
        assertNull(RoomWeek(store) { true }.claim())
        val next = store(Clock.offset(clock,Duration.ofDays(1)))
        val tomorrow = RoomWeek(next) { true }
        assertEquals(SaveResult.SAVED,tomorrow.save(ReminderSettings(setOf(ReminderKind.TRAINING_DAY))))
        assertEquals(ReminderKind.TRAINING_DAY,tomorrow.claim()!!.kind)
        val gym = GymRepositories(next)
        assertTrue(tomorrow.act(monday.plusDays(1),0,ReminderKind.TRAINING_DAY,null))
        assertEquals(SessionVariant.SHORT,gym.active.first()!!.preview.variant)
        assertFalse(tomorrow.act(monday.plusDays(1),0,ReminderKind.TRAINING_DAY,null))
        gym.finish()
        assertFalse(tomorrow.act(monday.plusDays(1),0,ReminderKind.TRAINING_DAY,null))
    }
}
