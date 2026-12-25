package tech.levian.body.data

import java.time.Instant
import java.time.LocalDate
import tech.levian.body.engine.ASSISTED_STATION
import tech.levian.body.engine.validMachineRange
import tech.levian.body.engine.isValid
import tech.levian.body.engine.trainingWeekStart
import tech.levian.body.model.*

/** Validate nested JSON and relationships that SQLite column types/foreign keys cannot express. */
internal fun GymStore.validateBackup(allowUnratedWork: Boolean = false) {
    val sql = db.openHelper.writableDatabase
    fun none(query: String) = sql.query(query).use { checkBackup(!it.moveToFirst()) }
    none("PRAGMA foreign_key_check")
    for (table in listOf("ProfileRow", "ScreeningRow", "ActiveCursor", "BackupLog", "GoalRow", "ProgressSettings", "FoodSettings", "ReminderRow"))
        none("SELECT 1 FROM $table WHERE id <> 1")
    none("SELECT 1 FROM ScreeningRow WHERE assessed NOT IN (0,1)")
    none("SELECT 1 FROM LimitRow WHERE specialist NOT IN (0,1)")
    none("SELECT 1 FROM ActiveCursor WHERE awaitingPain NOT IN (0,1)")
    none("SELECT 1 FROM BackupLog WHERE includedPhotos NOT IN (0,1)")
    none("SELECT 1 FROM DeloadResponse d JOIN Workout w ON w.id=d.afterSessionId WHERE d.accepted NOT IN (0,1) OR w.status <> 'COMPLETED'")
    sql.query("SELECT DISTINCT cause FROM DeloadResponse").use { rows ->
        while (rows.moveToNext()) DeloadCause.valueOf(rows.getString(0))
    }
    validateDays()
    dao.priorities().forEach { checkBackup(it.level in 0..4 && it.level != it.muscle.defaultLevel) }
    for (row in dao.extras()) {
        Instant.parse(row.at)
        if (row.sessionId == 0L) {
            checkBackup(ExtraKind.entries.any { it.name == row.slot } && row.detail in listOf("true", "false") && !row.easy)
        } else {
            val extra = row.detail.unpack<Extra>()
            if (row.sessionId == HOME_SESSION) {
                checkBackup(extra.kind == ExtraKind.HOME && extra.state != ExtraState.OPEN &&
                    row.slot.startsWith("home-") && extra.loadGrams == null)
            } else checkBackup(row.sessionId > 0 && dao.workout(row.sessionId).id == row.sessionId && extra.kind != ExtraKind.HOME)
            checkBackup(row.slot == extra.id &&
                extra.step in 1..3 && extra.sets > 0 && (!row.easy || extra.state == ExtraState.DONE))
        }
    }
    onboarding()
    screening()
    painStates()
    val questions = HealthTag.entries.map { it.name } + RedFlag.entries.map { it.name } +
        listOf("currentPain", "relatedSurgery")
    dao.answers().forEach {
        checkBackup(it.question in questions)
        Instant.parse(it.updatedAt)
    }
    dao.limits().forEach { Instant.parse(it.setAt) }
    dao.gear().forEach {
        val item = it.item.unpack<Equipment>()
        checkBackup(item.id == it.id && item.validMachineRange() && item.stepGrams >= 0 && item.maxGrams >= item.minGrams)
    }
    dao.backupLog()?.let { Instant.parse(it.createdAt); checkBackup(it.sessionCountAtBackup >= 0) }
    val cursor = dao.cursor()
    sql.query("SELECT id FROM Workout").use { rows ->
        while (rows.moveToNext()) {
            val row = dao.workout(rows.getLong(0))
            val plan = row.plan.unpack<SessionPreview>()
            checkBackup(row.id > 0 && plan.type == row.type && plan.variant == row.variant &&
                plan.slots.isNotEmpty() && plan.slots.map { it.order }.distinct().size == plan.slots.size &&
                plan.slots.all { it.plannedSets > 0 && (it.clusterPattern == null ||
                    (!it.clusterPattern.isNullOrEmpty() && it.intraClusterSeconds != null)) })
            checkBackup(plan.fullSetsByMuscle.orEmpty().values.all { it in 1..tech.levian.body.engine.EngineConfig.maxSessionSets })
            Instant.parse(row.startedAt)
            row.endedAt?.let(Instant::parse)
            checkBackup((row.status == SessionStatus.ACTIVE) == (row.endedAt == null) &&
                (row.status == SessionStatus.ACTIVE) == (cursor?.sessionId == row.id))
            checkBackup(plan.slots.sumOf { it.plannedSets.toLong() } == row.plannedWorkSets.toLong())
            if (row.status == SessionStatus.ACTIVE) {
                checkBackup(plan.slots.all { planner.recognizesSlot(row.type, it) })
                plan.warmup?.let { checkBackup(planner.recognizesSlot(row.type, it.slot) && it.ramp.isNotEmpty()) }
            }
            row.unfinishedCluster?.unpack<PartialCluster>()
            val slots = plan.slots.map { it.order }.toSet()
            fun token(at: SetPosition) = checkBackup(at.sessionId == row.id && at.slotOrder in slots &&
                at.setIndex >= 0 && (at.clusterPart ?: 0) >= 0 && at.revision >= 0)
            checkBackup(plan.dropAnswers.map { it.at }.distinct().size == plan.dropAnswers.size)
            for (answer in plan.dropAnswers) {
                token(answer.at)
                checkBackup(!answer.at.isWarmup && answer.at.setIndex == 0 && (answer.at.clusterPart ?: 0) == 0 &&
                    answer.exerciseId.isNotBlank())
                val options = answer.question
                checkBackup(options.keep.sets > 0 && options.lighter.sets in 1..options.keep.sets &&
                    options.keep.reps > 0 && options.lighter.reps > 0)
            }
            dao.sets(row.id).forEach { log ->
                val record = log.record()
                token(record.position)
                checkBackup(log.id > 0 && record.reps.all { it >= 0 })
                if (record.status == SetStatus.DONE) {
                    if (data.exercises.any { it.id == record.exerciseId && it.equipmentType == ASSISTED_STATION })
                        checkBackup(record.loadType == LoadType.BODYWEIGHT && (record.loadGrams ?: 1) <= 0)
                    val unratedWork = allowUnratedWork && !record.position.isWarmup &&
                        record.position.clusterPart == null && record.reps.size == 1 && record.reps.single() > 0 &&
                        record.rating == null && log.estimatedRir == null
                    checkBackup(record.reps.isNotEmpty() && record.loadGrams != null &&
                        (unratedWork || record.position.isWarmup == (record.rating == null)))
                } else checkBackup(record.reps.isEmpty() && record.loadGrams == null && record.rating == null)
            }
            dao.pain(row.id).forEach { token(it.event().position) }
            sql.query("SELECT token FROM LogReceipt WHERE sessionId=?", arrayOf(row.id)).use { receipts ->
                while (receipts.moveToNext()) token(receipts.getString(0).unpack())
            }
            if (cursor != null && cursor.sessionId == row.id) {
                validateCursor(cursor, plan)
                target(cursor, plan)
            }
        }
    }
    none("SELECT 1 FROM ProgressSettings WHERE numbersVisible NOT IN (0,1) OR comparisonReminder NOT IN (0,1)")
    val preferences = settings()
    checkBackup(preferences.comparisonDays in tech.levian.body.engine.EngineConfig.comparisonDayRange &&
        preferences.muscles.unpack<Set<Muscle>>().size <= tech.levian.body.engine.EngineConfig.maxPriorityMuscles)
    progress.goal()?.goal?.unpack<Goal>()?.let {
        checkBackup(validGoal(GoalDraft(it.direction, it.weight, it.maintainToleranceGrams, it.waist, it.arm, it.keyLifts)))
        checkBackup(it.liftStations.all { (id, series) -> id in it.keyLifts && id == series.exerciseId &&
            !series.equipmentId.isNullOrBlank() && data.exercises.any { ex -> ex.id == id && ex.loadType == series.loadType } })
    }
    progress.measurements().forEach { checkBackup(it.measurement().value > 0 && it.id > 0) }
    none("SELECT 1 FROM Photo WHERE sessionId IS NOT NULL AND sessionId NOT IN (SELECT id FROM Workout)")
    none("SELECT 1 FROM Photo WHERE NOT EXISTS(SELECT 1 FROM BackupLog WHERE includedPhotos=1)")
    sql.query("SELECT id, takenAt, file, pose FROM Photo").use { rows ->
        while (rows.moveToNext()) {
            val id = rows.getLong(0)
            checkBackup(id > 0 && rows.getString(2).isNotEmpty())
            Instant.parse(rows.getString(1))
            PhotoPose.valueOf(rows.getString(3))
            validateImage(id)
        }
    }
}

private fun validateCursor(cursor: ActiveCursor, plan: SessionPreview) {
    fun checkPosition(at: SetPosition) {
        checkBackup(at.sessionId == cursor.sessionId && at.revision >= 0 && at.setIndex >= 0)
        val slot = plan.slots.single { it.order == at.slotOrder }
        if (at.isWarmup) checkBackup(at.setIndex in (plan.warmup?.ramp?.indices ?: IntRange.EMPTY) && at.clusterPart == null)
        else checkBackup(at.setIndex < slot.plannedSets && (if (slot.clusterPattern == null) at.clusterPart == null
            else at.clusterPart in slot.clusterPattern.orEmpty().indices))
    }
    cursor.position?.unpack<SetPosition>()?.let(::checkPosition)
    cursor.undoToken?.unpack<SetPosition>()?.let(::checkPosition)
    checkBackup((cursor.timerKind == null) == (cursor.endsAt == null) &&
        (cursor.previousTimerKind == null) == (cursor.previousEndsAt == null))
    checkBackup((cursor.endsAt == null) == (cursor.timerStartedAt == null) &&
        (cursor.previousEndsAt == null) == (cursor.previousTimerStartedAt == null))
    cursor.timerStartedAt?.let(Instant::parse)
    cursor.previousTimerStartedAt?.let(Instant::parse)
    cursor.endsAt?.let(Instant::parse)
    cursor.previousEndsAt?.let(Instant::parse)
    fun parts(value: String?, grams: Int?, position: String?, awaitingPain: Boolean = false) {
        checkBackup((value == null) == (grams == null))
        val reps = value?.unpack<List<Int>>().orEmpty()
        val part = position?.unpack<SetPosition>()?.clusterPart ?: 0
        // A pain report clears the pending cluster and keeps the interrupted position.
        if (value == null) checkBackup(part == 0 || awaitingPain)
        else checkBackup(reps.isNotEmpty() && reps.size == part && reps.all { it >= 0 })
    }
    parts(cursor.pendingReps, cursor.pendingLoad, cursor.position, cursor.awaitingPain)
    parts(cursor.previousPendingReps, cursor.previousPendingLoad, cursor.undoToken)
}

private fun GymStore.validateDays() {
    val day = db.days()
    day.pastSchedules().forEach {
        val first = LocalDate.parse(it.firstDay)
        val saved = it.schedule.unpack<OnboardingAnswer.Schedule>()
        checkBackup(saved.effectiveFrom == null || saved.effectiveFrom == first)
    }
    day.food()?.let { checkBackup(it.profile.unpack<FoodProfile>().isValid()) }
    day.reminders()?.settings?.unpack<ReminderSettings>()
    day.pauses().map(PauseRow::model).forEach {
        checkBackup(it.id > 0 && it.period.firstDay <= it.period.lastDay)
    }
    day.meals("").map(MealEntry::model).forEach {
        checkBackup(it.id > 0 && it.meal in 0..2 && (it.dishId != null || !it.noteFa.isNullOrBlank()))
    }
    day.sent("").forEach { it.receipt() }
    val sql = db.openHelper.readableDatabase
    sql.query("SELECT week,date,completedCount FROM MoveRow").use { rows ->
        while (rows.moveToNext()) checkBackup(LocalDate.parse(rows.getString(0)) ==
            LocalDate.parse(rows.getString(1)).trainingWeekStart() && rows.getInt(2) >= 0)
    }
    sql.query("SELECT date,profile,chosen,dishes FROM FoodEdit").use { rows ->
        while (rows.moveToNext()) {
            LocalDate.parse(rows.getString(0))
            val profile = rows.getString(1).unpack<FoodProfile>()
            checkBackup(profile.isValid() && rows.getInt(2) in 0..1 &&
                rows.getString(3).unpack<Map<Int,String>>().keys.all { it in profile.meals.indices })
        }
    }
}
