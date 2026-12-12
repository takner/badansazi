package tech.levian.body.data

import android.content.Context
import androidx.room.Room
import java.time.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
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
    private suspend fun setup(training: LocalTime = LocalTime.NOON,
        days: Set<DayOfWeek> = setOf(DayOfWeek.MONDAY,DayOfWeek.THURSDAY)) {
        val gym = GymRepositories(store(Clock.offset(clock,Duration.ofDays(-2))))
        gym.save(OnboardingAnswer.Disclaimer(clock.instant().minus(Duration.ofDays(2))))
        gym.save(OnboardingAnswer.Profile(GoalType.PERFORMANCE,30,Experience.INTERMEDIATE,60))
        gym.update(no)
        gym.save(OnboardingAnswer.Gym(defaultGear(context,data),DumbbellEntryMode.PER_HAND))
        gym.save(OnboardingAnswer.TrainingStyle(true,false))
        gym.save(OnboardingAnswer.Schedule(days,training,true))
    }
    @After fun close() = db.close()

    @Test fun openWeekRefreshesWhenTheDeviceClockChanges() = runBlocking {
        setup()
        val instant = java.util.concurrent.atomic.AtomicReference(clock.instant())
        val deviceClock = object : Clock() {
            override fun instant() = instant.get()
            override fun getZone() = clock.zone
            override fun withZone(zone: ZoneId) = Clock.fixed(instant(), zone)
        }
        val week = reminders(deviceClock)
        val days = withTimeout(5_000) {
            week.week.onEach { status ->
                if (status?.asOf == monday) {
                    instant.set(clock.instant().plus(Duration.ofDays(1)))
                    week.clockChanged()
                }
            }.take(2).toList().map { it?.asOf }
        }
        assertEquals(listOf(monday, monday.plusDays(1)), days)
    }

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

    private fun at(date: LocalDate, time: LocalTime) = Clock.fixed(date.atTime(time).toInstant(ZoneOffset.UTC),ZoneOffset.UTC)
    private fun reminders(clock: Clock) = RoomWeek(store(clock)) { true }
    private val missedOnly = ReminderSettings(setOf(ReminderKind.MISSED))

    @Test fun sameDayAndDeferredMissesSurviveLateAlarmsAndRestartOncePerWorkoutDate() = runBlocking {
        val cases = listOf("06:00" to "18:00","12:00" to "18:00","18:00" to "21:00",
            "19:00" to "08:00","20:00" to "08:00","22:30" to "08:00")
        for ((index, times) in cases.withIndex()) {
            val (usual, eligible) = times
            val day = monday.plusWeeks(index.toLong())
            setup(LocalTime.parse(usual),setOf(DayOfWeek.MONDAY))
            val deliveryDay = if (eligible == "08:00") day.plusDays(1) else day
            val due = at(deliveryDay,LocalTime.parse(eligible))
            val early = reminders(Clock.offset(due,Duration.ofSeconds(-1)))
            early.save(missedOnly)
            assertEquals(usual, due.instant(), early.schedule().nextCheck)
            assertNull(usual,early.claim())
            val late = reminders(Clock.offset(due,Duration.ofMinutes(37)))
            val notice = requireNotNull(late.claim()) { usual }
            val missed = requireNotNull(notice.missed)
            assertEquals(day,missed.date)
            assertNull(missed.closedWeek)
            assertEquals(deliveryDay,notice.week.asOf)
            assertNull(usual,reminders(at(day.plusDays(1),LocalTime.NOON)).claim())
        }
    }

    @Test fun graceCrossingMidnightAndCustomDaytimeSilence() = runBlocking {
        setup(LocalTime.of(22,30),setOf(DayOfWeek.MONDAY))
        val tuesday = monday.plusDays(1)
        val before = reminders(at(tuesday,LocalTime.of(0,15)))
        before.save(missedOnly.copy(quietStart=LocalTime.NOON,quietEnd=LocalTime.NOON))
        assertNull(before.claim())
        assertEquals(at(tuesday,LocalTime.of(1,30)).instant(),before.schedule().nextCheck)
        assertEquals(monday,reminders(at(tuesday,LocalTime.of(1,30))).claim()!!.missed!!.date)
        setup(LocalTime.NOON,setOf(DayOfWeek.MONDAY))
        val next = monday.plusWeeks(1)
        val quiet = reminders(at(next,LocalTime.of(18,15)))
        quiet.save(missedOnly.copy(quietStart=LocalTime.of(17,30),quietEnd=LocalTime.of(20,15)))
        assertNull(quiet.claim())
        assertEquals(at(next,LocalTime.of(20,15)).instant(),quiet.schedule().nextCheck)
        assertEquals(next,reminders(at(next,LocalTime.of(20,15))).claim()!!.missed!!.date)
    }

    @Test fun movedPausedOrAttendedMissIsNotDeliveredOnWakeup() = runBlocking {
        setup(LocalTime.of(19,0))
        suspend fun morningAfter(day: LocalDate) = reminders(at(day.plusDays(1),LocalTime.of(8,0))).claim()
        val evening = reminders(at(monday,LocalTime.of(23,0)))
        evening.save(missedOnly)
        evening.moveSession(monday.plusDays(2))
        assertNull(morningAfter(monday))
        val next = monday.plusWeeks(1)
        evening.addPause(PauseDraft(PauseKind.TRAVEL,next.plusDays(1),next.plusDays(1)))
        assertNull(morningAfter(next))
        assertNull(reminders(at(next.plusDays(2),LocalTime.NOON)).claim())
        val third = monday.plusWeeks(2)
        val gym = GymRepositories(store(at(third.plusDays(1),LocalTime.of(6,30))))
        assertTrue(gym.start(SessionVariant.SHORT,emptyMap()) is StartResult.Started)
        gym.finish()
        assertNull(morningAfter(third))
    }

    @Test fun twoDifferentMissesCanArriveOnOneDayWithoutReplayingEither() = runBlocking {
        setup(LocalTime.NOON,setOf(DayOfWeek.MONDAY,DayOfWeek.TUESDAY))
        val tuesday = monday.plusDays(1)
        val morning = reminders(at(tuesday,LocalTime.of(8,0)))
        morning.save(missedOnly)
        assertEquals(monday,morning.claim()!!.missed!!.date)
        assertNull(morning.claim())
        val evening = reminders(at(tuesday,LocalTime.of(18,0)))
        assertEquals(tuesday,evening.claim()!!.missed!!.date)
        assertNull(evening.claim())
        val receipts = store(clock).transaction { db.days().sent(tuesday.toString()).map(ReminderSent::receipt) }
        assertEquals(listOf(monday,tuesday),receipts.map { it.missedOn }.sortedBy { it })
        assertTrue(receipts.all { it.date == tuesday })
        assertNull(reminders(at(tuesday.plusDays(1),LocalTime.NOON)).claim())
    }

    @Test fun firstCheckAfterTwoDueDatesDeliversYesterdaysMissFirst() = runBlocking {
        setup(LocalTime.NOON, setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY))
        val wake = reminders(at(monday.plusDays(1), LocalTime.of(19, 0)))
        wake.save(missedOnly)
        val before = wake.examples.first().getValue(ReminderKind.MISSED)
        for (expected in listOf(monday, monday.plusDays(1))) {
            val notice = requireNotNull(wake.claim())
            assertEquals(expected, notice.missed!!.date)
            assertEquals(notice, wake.examples.first().getValue(ReminderKind.MISSED))
            if (expected == monday) assertEquals(before, notice)
        }
        assertNull(wake.claim())
    }

    private suspend fun completeShort(workoutClock: Clock) {
        val gym = GymRepositories(store(workoutClock))
        gym.save(OnboardingAnswer.TrainingStyle(true,false))
        assertTrue(gym.start(SessionVariant.SHORT,emptyMap()) is StartResult.Started)
        while (true) {
            val at = gym.active.first()?.position ?: break
            val result = if (at.isWarmup) gym.logWarmup(at,0,8) else gym.logSet(at,0,8,SetRating.OK)
            assertEquals(LogResult.Saved(at),result)
            gym.timer.skip()
        }
        assertEquals(SessionStatus.COMPLETED,gym.finish()!!.status)
    }

    @Test fun riskMessageCountsOnlySessionsStillNeededAfterStoredShields() = runBlocking {
        setup(days=setOf(DayOfWeek.MONDAY,DayOfWeek.WEDNESDAY,DayOfWeek.FRIDAY))
        for (offset in listOf(0L,2L,4L)) completeShort(at(monday.plusDays(offset),LocalTime.NOON))
        val thursday = reminders(at(monday.plusDays(10),LocalTime.of(19,0)))
        thursday.save(missedOnly)
        val notice = requireNotNull(thursday.claim())
        assertEquals(1,notice.week.streakWeeks)
        assertEquals(1,notice.week.shields)
        assertEquals(3,notice.week.required - notice.week.done)
        assertEquals(2,notice.sessionsToSaveStreak)
    }

    @Test fun saturdayRecapUsesTheClosedWeeksActualAttendance() = runBlocking {
        setup(LocalTime.of(22,30),setOf(DayOfWeek.MONDAY,DayOfWeek.FRIDAY))
        completeShort(clock)
        val friday = monday.plusDays(4)
        val lateFriday = reminders(at(friday,LocalTime.of(23,45)))
        lateFriday.save(missedOnly)
        assertNull(lateFriday.claim())
        val saturday = reminders(at(friday.plusDays(1),LocalTime.of(10,30)))
        val notice = requireNotNull(saturday.claim())
        val missed = requireNotNull(notice.missed)
        assertEquals(friday,missed.date)
        val closed = requireNotNull(missed.closedWeek)
        assertEquals(1,closed.done)
        assertEquals(2,closed.required)
        assertEquals(0,notice.week.done)
        assertNull(saturday.claim())
        assertNull(reminders(at(friday.plusDays(2),LocalTime.NOON)).claim())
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
        assertTrue(week.act(monday,0,notice.kind,null,requireNotNull(notice.moveTo)))
        assertFalse(week.act(monday,0,notice.kind,null,null))
        assertFalse(week.act(monday,0,notice.kind,null,notice.moveTo))
        assertNull(GymRepositories(store).next.first()!!.missedWeek)
        assertEquals(notice.week.done,week.week.first()!!.done)
        assertNull(RoomWeek(store) { true }.claim())
        val next = store(Clock.offset(clock,Duration.ofDays(1)))
        val tomorrow = RoomWeek(next) { true }
        assertEquals(SaveResult.SAVED,tomorrow.save(ReminderSettings(setOf(ReminderKind.TRAINING_DAY))))
        assertEquals(ReminderKind.TRAINING_DAY,tomorrow.claim()!!.kind)
        val gym = GymRepositories(next)
        assertTrue(tomorrow.act(monday.plusDays(1),0,ReminderKind.TRAINING_DAY,notice.moveTo,null))
        assertEquals(SessionVariant.SHORT,gym.active.first()!!.preview.variant)
        assertFalse(tomorrow.act(monday.plusDays(1),0,ReminderKind.TRAINING_DAY,notice.moveTo,null))
        gym.finish()
        assertFalse(tomorrow.act(monday.plusDays(1),0,ReminderKind.TRAINING_DAY,notice.moveTo,null))
    }
}
