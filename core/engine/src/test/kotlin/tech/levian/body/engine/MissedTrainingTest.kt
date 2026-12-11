package tech.levian.body.engine

import java.time.*
import org.junit.Assert.*
import org.junit.Test
import tech.levian.body.model.*

class MissedTrainingTest {
    private val saturday = LocalDate.parse("2026-01-03")
    private val schedule = OnboardingAnswer.Schedule(setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY),
        LocalTime.of(18, 0), true)
    private data class Case(val day: Long, val time: String, val visits: List<Long>, val missed: Long?,
        val flexible: Boolean = true, val since: Long = -1)

    @Test fun attendanceAndDeadlines() {
        val cases = listOf(
            Case(2, "20:59", emptyList(), null),
            Case(2, "21:00", emptyList(), 2),
            Case(3, "00:00", emptyList(), 2),
            Case(3, "12:00", listOf(3), null), // Tuesday instead of Monday
            Case(2, "21:01", listOf(1), null), // Sunday in advance
            Case(2, "21:01", listOf(1), 2, flexible = false),
            Case(4, "21:01", listOf(3), 4), // A visit pays for one due session
            Case(4, "21:01", listOf(1, 3), null),
            Case(4, "21:01", listOf(4), null), // No misses from before the last visit
            Case(7, "08:00", emptyList(), 4), // Friday/Saturday rollover retains the missed date
            Case(9, "21:01", listOf(6), 9), // Prior week's Friday cannot pay for Monday
            Case(4, "22:00", emptyList(), null, since = 4),
            Case(32, "22:00", listOf(3), 32),
        )
        for (case in cases) {
            val now = saturday.plusDays(case.day).atTime(LocalTime.parse(case.time)).atZone(ZoneId.of("Asia/Tehran"))
            assertEquals(case.toString(), case.missed?.let(saturday::plusDays), missedTrainingDate(now,
                schedule.copy(canReschedule = case.flexible), saturday.plusDays(case.since), case.visits.map(saturday::plusDays)))
        }
    }

    @Test fun shortSessionPaysOneVisitButOnlyLoggedSetsReduceMuscleDebt() {
        val types = mutableListOf<SessionType>()
        val result = missedWeekProgress(saturday.plusDays(4), saturday.minusDays(1), schedule,
            saturday.plusDays(1), listOf(SessionType.UPPER_B), SessionType.LOWER_B, { _, type ->
                types += type
                if (type == SessionType.UPPER_B) mapOf(Muscle.CHEST to 3) else mapOf(Muscle.QUADS to 3)
            }, mapOf(Muscle.CHEST to 1, Muscle.QUADS to 5))
        assertEquals(listOf(SessionType.UPPER_B, SessionType.LOWER_B), types)
        assertEquals(MissedWeek(mapOf(Muscle.CHEST to 2), 2, 1, 3), result)
    }
}
