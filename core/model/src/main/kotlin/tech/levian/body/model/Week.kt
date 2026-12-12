@file:kotlinx.serialization.UseSerializers(TimeText::class)

package tech.levian.body.model

import java.time.LocalDate
import java.time.LocalTime

enum class WeekReason { ON_TRACK, COMPLETE, SHIELD_USED, SHIELD_EARNED, STREAK_RESET, PAUSED, AT_RISK, MISSED, SESSION_MOVED }
enum class PauseKind { ILLNESS, INJURY, TRAVEL }
data class PauseDraft(val kind: PauseKind, val firstDay: LocalDate, val lastDay: LocalDate)
data class Pause(val id: Long, val period: PauseDraft)

/** daysLeft includes today. movedTo belongs to the pending session and never increases done. */
data class WeekStatus(val done: Int, val required: Int, val daysLeft: Int, val streakWeeks: Int,
    val shields: Int, val debt: Map<Muscle, Int>, val pausedUntil: LocalDate?,
    val reasons: List<WeekReason>, val pendingSession: SessionType?, val movedTo: LocalDate?, val asOf: LocalDate)

enum class ReminderKind { TRAINING_DAY, MISSED, WEEK_AT_RISK, PHOTO, BACKUP }
@kotlinx.serialization.Serializable
data class ReminderSettings(
    val enabled: Set<ReminderKind> = emptySet(), val trainingTime: LocalTime? = null,
    val quietStart: LocalTime = LocalTime.of(22, 0), val quietEnd: LocalTime = LocalTime.of(8, 0),
    val lockScreenDetail: Boolean = false,
)

data class ReminderMessage(val kind: ReminderKind, val week: WeekStatus, val detail: Boolean, val moveTo: LocalDate?,
    val missed: MissedNotice? = null, val sessionsToSaveStreak: Int = 0)
data class MissedNotice(val date: LocalDate, val closedWeek: WeekStatus?)
