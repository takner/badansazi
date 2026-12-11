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
    private val facts = ReminderFacts(week,true,false,false,true,at,true,true,true)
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
            assertNull(reminderDue(prefs,at,facts,listOf(day to kind)))
            assertNull(reminderDue(prefs,at,facts,listOf(day to ReminderKind.BACKUP,day to ReminderKind.PHOTO)))
            if (kind in setOf(ReminderKind.PHOTO,ReminderKind.BACKUP)) {
                assertNull(reminderDue(prefs,at,facts,listOf(day.minusDays(6) to kind)))
                assertEquals(kind,reminderDue(prefs,at,facts,listOf(day.minusDays(7) to kind)))
            }
        }
        assertNull(reminderDue(ReminderSettings(setOf(ReminderKind.WEEK_AT_RISK)),at,
            facts.copy(week=week.copy(reasons=listOf(WeekReason.ON_TRACK))),emptyList()))
    }
}
