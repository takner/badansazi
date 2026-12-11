package tech.levian.body.engine

import java.time.*
import org.junit.Assert.*
import org.junit.Test
import tech.levian.body.model.*

class TrainingWeekTest {
    private val start = LocalDate.parse("2026-12-12")
    private val schedule = OnboardingAnswer.Schedule(setOf(DayOfWeek.SATURDAY, DayOfWeek.MONDAY,
        DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY), LocalTime.NOON, true)
    private fun week(day: Int, visits: List<Attendance>, pauses: List<PauseDraft> = emptyList(), move: LocalDate? = null,
        since: LocalDate = start.minusDays(1)) = trainingWeek(start.plusDays(day.toLong()).atTime(21,0).atZone(ZoneOffset.UTC),
        since, schedule, visits, pauses, move, SessionType.LOWER_A)
    @Test fun exampleMAndEarningCap() {
        val m = closeWeek(ShieldBalance(5,1,5),4,3,false)
        assertEquals(ShieldBalance(6,0,5,WeekReason.SHIELD_USED),m)
        assertEquals(0,closeWeek(m,4,2,false).streak)
        val earned = closeWeek(ShieldBalance(3,1,3),4,4,false)
        assertEquals(2,earned.shields); assertEquals(WeekReason.SHIELD_EARNED,earned.result)
        assertEquals(2,closeWeek(ShieldBalance(7,2,7),4,4,false).shields)
        val reset = closeWeek(ShieldBalance(7,1,7),4,2,false)
        assertEquals(1,reset.shields)
        assertEquals(WeekReason.SHIELD_EARNED,closeWeek(reset,4,4,false).result)
    }
    @Test fun exampleNAndTwoSessionsOnOneDay() {
        val visits = listOf(Attendance(start,true), Attendance(start,true), Attendance(start,false))
        val pause = PauseDraft(PauseKind.TRAVEL,start.plusDays(1),start.plusDays(3))
        val n = week(3, visits, listOf(pause)).status
        assertEquals(2,n.done); assertEquals(2,n.required); assertEquals(pause.lastDay,n.pausedUntil)
        assertEquals(1,week(7,visits,listOf(pause)).status.streakWeeks)
        val fullPause = pause.copy(firstDay = start, lastDay = start.plusDays(6))
        assertEquals(0,week(7,emptyList(),listOf(fullPause)).status.streakWeeks)
        assertEquals(1,week(7,emptyList(),listOf(fullPause)).status.shields)
    }
    @Test fun historicalSessionsFirstWeekMoveAndIncomplete() {
        val visits = listOf(Attendance(start,false))
        assertEquals(0,week(3,visits,since=start).status.done)
        assertEquals(4,week(3,visits,since=start).status.required)
        assertEquals(3,week(3,emptyList(),since=start).status.required)
        val moved = week(3,visits,move=start.plusDays(4))
        assertNull(moved.missed); assertEquals(start.plusDays(4),moved.status.movedTo)
        assertEquals(start.plusDays(4),week(4,visits,move=start.plusDays(4)).missed)
        val historic = (0L..3L).map { Attendance(start.plusDays(it),true) }
        assertEquals(1,week(7,historic).status.streakWeeks)
        assertEquals(0,week(7,historic).status.done)
    }
    @Test fun exampleOCountsShortSessionButOnlyCreditsItsThreeClusters() {
        val progress = missedWeekProgress(start.plusDays(6),start.minusDays(1),schedule,
            listOf(start,start.plusDays(2),start.plusDays(4)),listOf(SessionType.UPPER_A,SessionType.LOWER_A,SessionType.UPPER_B),
            SessionType.LOWER_B,{ _,type -> mapOf(Muscle.BACK to when(type) {
                SessionType.UPPER_A -> 6
                SessionType.UPPER_B -> 7
                else -> 0
            }) },mapOf(Muscle.BACK to 9))
        assertEquals(4,progress.remainingSets[Muscle.BACK]); assertEquals(1,progress.sessionsLeft)
    }
}
