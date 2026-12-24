package tech.levian.body.data

import tech.levian.body.model.BackupFailure

/** Parent tables precede children. SQLite/Room bookkeeping never crosses the file boundary. */
internal val versionOneTables = listOf("ProfileRow", "ScreeningRow", "AnswerRow", "LimitRow", "EquipmentRow",
    "ExercisePain", "Workout", "ActiveCursor", "LogReceipt", "SetLog", "PainRow")
internal val versionTwoTables = versionOneTables + listOf("BackupLog", "Photo", "PhotoPart")
internal val versionFourTables = versionTwoTables + "DeloadResponse"
internal val versionFiveTables = versionFourTables + listOf("GoalRow", "ProgressSettings", "MeasureRow", "PhotoThumb")
internal val versionSixTables = versionFiveTables + listOf("PastSchedule", "FoodSettings", "FoodEdit", "MealEntry", "PauseRow", "ReminderRow", "MoveRow", "ReminderSent")
internal val backupTables = versionSixTables + listOf("MusclePriority", "ExtraRow")
internal const val photoPartSize = 64 * 1024

internal class InvalidBackup(val failure: BackupFailure = BackupFailure.CORRUPT) : Exception()
internal fun checkBackup(valid: Boolean) { if (!valid) throw InvalidBackup() }

internal fun tablesFor(version: Int) = when (version) {
    1 -> versionOneTables
    2, 3 -> versionTwoTables
    4 -> versionFourTables
    5 -> versionFiveTables
    6 -> versionSixTables
    else -> backupTables
}
