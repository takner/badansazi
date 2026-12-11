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

    @Test fun firstWeekAttendanceAndRequiredVolume() {
        // Offsets from Saturday 12 December. All visits here are incomplete, so they
        // count as attendance and leave the full required session/set budget visible.
        data class Row(val name: String, val setup: Int, val today: Int, val visits: List<Int>,
            val missed: Int?, val required: Int, val flexible: Boolean = true, val fridayPreferred: Boolean = false)
        val cases = listOf(
            Row("preferred Saturday worked", 0, 3, listOf(0), 2, 4),
            Row("setup is never a miss, even after grace", 0, 0, emptyList(), null, 3),
            Row("setup unworked, Monday missed", 0, 3, emptyList(), 2, 3),
            Row("non-preferred Sunday pays for Monday", 1, 3, listOf(1), null, 3),
            Row("visit before Sunday setup earns no credit", 1, 3, listOf(0), 2, 3),
            Row("two Saturday visits pay for Saturday and Monday", 0, 3, listOf(0, 0), null, 4),
            Row("two visits do not cover Wednesday too", 0, 4, listOf(0, 0), 4, 4),
            Row("fixed days keep Monday due", 0, 3, listOf(0, 0), 2, 4, flexible = false),
            Row("fixed days give Sunday no Monday credit", 1, 3, listOf(1), 2, 3, flexible = false),
            Row("preferred Friday worked", 6, 6, listOf(6), null, 1, fridayPreferred = true),
            Row("preferred Friday unworked", 6, 6, emptyList(), null, 0, fridayPreferred = true),
            Row("Friday visit cannot cover next Saturday", 6, 8, listOf(6), 7, 4),
            Row("a later visit does not erase setup attendance from the weekly budget", 0, 5, listOf(0, 4), 5, 4),
        )
        val start = LocalDate.of(2026, 12, 12)
        fun day(offset: Int) = start.plusDays(offset.toLong())
        val days = setOf(DayOfWeek.SATURDAY, DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY)
        for (case in cases) {
            val schedule = OnboardingAnswer.Schedule(if (case.fridayPreferred) days + DayOfWeek.FRIDAY else days,
                LocalTime.of(18, 0), case.flexible)
            val visits = case.visits.map(::day)
            val today = day(case.today)
            val now = today.atTime(22, 0).atZone(ZoneId.of("Asia/Tehran"))
            assertEquals(case.name, case.missed?.let(::day), missedTrainingDate(now, schedule, day(case.setup), visits))
            val week = missedWeekProgress(today, day(case.setup), schedule, visits, emptyList(), SessionType.UPPER_A,
                { _, _ -> mapOf(Muscle.CHEST to 3) }, emptyMap())
            assertEquals(case.name, case.required, week.sessionsLeft)
            assertEquals(case.name, case.required * 3, week.remainingSets.getOrDefault(Muscle.CHEST, 0))
        }
    }

    @Test fun shortSessionPaysOneVisitButOnlyLoggedSetsReduceMuscleDebt() {
        val types = mutableListOf<SessionType>()
        val result = missedWeekProgress(saturday.plusDays(4), saturday.minusDays(1), schedule,
            listOf(saturday.plusDays(1)), listOf(SessionType.UPPER_B), SessionType.LOWER_B, { _, type ->
                types += type
                if (type == SessionType.UPPER_B) mapOf(Muscle.CHEST to 3) else mapOf(Muscle.QUADS to 3)
            }, mapOf(Muscle.CHEST to 1, Muscle.QUADS to 5))
        assertEquals(listOf(SessionType.UPPER_B, SessionType.LOWER_B), types)
        assertEquals(MissedWeek(mapOf(Muscle.CHEST to 2), 3, 1, 3), result)
    }
}
