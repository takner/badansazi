package tech.levian.body.engine

import java.time.*
import org.junit.Assert.*
import org.junit.Test
import tech.levian.body.model.*

class ReminderPolicyTest {
    private val day = LocalDate.parse("2026-12-17")
    private val at = LocalTime.of(18,0)
    private val week = WeekStatus(2,4,2,5,1,mapOf(Muscle.BACK to 4),null,
        listOf(WeekReason.AT_RISK),SessionType.LOWER_B,null,day)
    private val facts = ReminderFacts(week,true,false,false,true,at,day,true,true)
    private fun receipt(date: LocalDate, kind: ReminderKind) =
        ReminderReceipt(date, kind, date.takeIf { kind == ReminderKind.MISSED })

    @Test fun firstEligibleCheckUsesTheWorkoutDateAcrossMidnight() {
        val defaults = ReminderSettings()
        fun check(training: String, expected: String, settings: ReminderSettings = defaults) {
            val result = missedReminderAt(day, LocalTime.parse(training), settings, ZoneOffset.UTC)
            assertEquals(LocalDateTime.parse(expected), result.toLocalDateTime())
        }
        check("06:00", "2026-12-17T18:00")
        check("12:00", "2026-12-17T18:00")
        check("18:00", "2026-12-17T21:00")
        check("19:00", "2026-12-18T08:00")
        check("20:00", "2026-12-18T08:00")
        check("22:30", "2026-12-18T08:00")
        check("22:30", "2026-12-18T01:30", defaults.copy(quietStart=at, quietEnd=at))
        check("18:00", "2026-12-18T06:15", defaults.copy(quietStart=LocalTime.of(20,45), quietEnd=LocalTime.of(6,15)))
        check("12:00", "2026-12-17T19:15", defaults.copy(quietStart=LocalTime.of(17,30), quietEnd=LocalTime.of(19,15)))
    }
    @Test fun everyKindRespectsOptInQuietHoursDailyCapAndTrainingState() {
        assertNull(reminderDue(ReminderSettings(),at,facts,emptyList()))
        for (kind in ReminderKind.entries) {
            val prefs = ReminderSettings(setOf(kind))
            assertEquals(kind,reminderDue(prefs,at,facts,emptyList()))
            for (blocked in listOf(facts.copy(trained=true),facts.copy(running=true),facts.copy(gateOpen=false),
                facts.copy(week=week.copy(pausedUntil=day)))) assertNull(reminderDue(prefs,at,blocked,emptyList()))
            for (time in listOf(LocalTime.of(22,0),LocalTime.of(7,59),LocalTime.MIDNIGHT))
                assertNull(reminderDue(prefs,time,facts,emptyList()))
            assertFalse(prefs.isQuiet(LocalTime.of(8,0)))
            assertNull(reminderDue(prefs,at,facts,listOf(receipt(day,kind))))
            assertNull(reminderDue(prefs,at,facts,listOf(receipt(day,ReminderKind.BACKUP),receipt(day,ReminderKind.PHOTO))))
            if (kind in setOf(ReminderKind.PHOTO,ReminderKind.BACKUP)) {
                assertNull(reminderDue(prefs,at,facts,listOf(receipt(day.minusDays(6),kind))))
                assertEquals(kind,reminderDue(prefs,at,facts,listOf(receipt(day.minusDays(7),kind))))
            }
        }
        assertNull(reminderDue(ReminderSettings(setOf(ReminderKind.WEEK_AT_RISK)),at,
            facts.copy(week=week.copy(reasons=listOf(WeekReason.ON_TRACK))),emptyList()))
    }
}
