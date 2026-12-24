package tech.levian.body.data

import tech.levian.body.engine.ASSISTED_STATION

import java.time.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import tech.levian.body.model.*
import tech.levian.body.contract.StorageAction

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SessionRecoveryTest {
    private val context = RuntimeEnvironment.getApplication()
    private val clock = Clock.fixed(Instant.parse("2026-01-02T10:00:00Z"), ZoneOffset.UTC)
    private val name = "recovery-test.db"
    private lateinit var db: GymDatabase
    private lateinit var gym: GymRepositories
    private fun open(at: Clock = clock) {
        db = GymDatabase.open(context, name)
        gym = GymRepositories(db, TrainingData.load(context.assets), at)
    }
    @Before fun setUp() = runBlocking {
        context.deleteDatabase(name)
        open()
        val data = TrainingData.load(context.assets)
        val gear = data.exercises.flatMap { it.requiredEquipmentTypes }.distinct().map {
            Equipment(it, it, it, true, 2500, 0, 100000)
        }
        gym.save(OnboardingAnswer.Disclaimer(clock.instant()))
        gym.save(OnboardingAnswer.Profile(GoalType.PERFORMANCE, 30, Experience.INTERMEDIATE, 60))
        gym.update(HealthAnswers(HealthTag.entries.associateWith { HealthAnswer.NO },
            RedFlag.entries.associateWith { HealthAnswer.NO }, HealthAnswer.NO, HealthAnswer.NO))
        gym.save(OnboardingAnswer.Gym(gear, DumbbellEntryMode.PER_HAND))
        gym.save(OnboardingAnswer.TrainingStyle(true, true))
        gym.save(OnboardingAnswer.Schedule(setOf(DayOfWeek.FRIDAY), LocalTime.NOON, true))
        assertTrue(gym.start(SessionVariant.SHORT, emptyMap()) is StartResult.Started)
    }
    @After fun close() { db.close() }
    private suspend fun session() = requireNotNull(gym.active.first())
    private suspend fun position() = requireNotNull(session().position)
    private suspend fun warmup() {
        while (position().isWarmup) {
            val at = position()
            assertEquals(LogResult.Saved(at), gym.logWarmup(at, 10000, 8))
            gym.timer.skip()
        }
    }
    private suspend fun part(): SetPosition {
        val at = position()
        assertEquals(LogResult.Saved(at), gym.logClusterPart(at, 40000, 2))
        return at
    }

    private fun reopenAt(start: Instant): java.util.concurrent.atomic.AtomicReference<Instant> {
        db.close()
        val current = java.util.concurrent.atomic.AtomicReference(start)
        open(object : Clock() {
            override fun instant() = current.get()
            override fun getZone() = ZoneOffset.UTC
            override fun withZone(zone: ZoneId) = fixed(instant(), zone)
        })
        return current
    }

    private suspend fun resumeOldCluster(grams: Int = 40000) {
        warmup()
        val at = position()
        val store = GymStore(db, TrainingData.load(context.assets), clock)
        store.transaction {
            val row = store.dao.workout(at.sessionId)
            val plan = row.plan.unpack<SessionPreview>()
            val first = plan.slots.first()
            val old = first.copy(exercise = first.exercise.copy(tags = emptySet()),
                clusterPattern = listOf(2, 2, 2), intraClusterSeconds = 20, restSeconds = 150)
            store.dao.update(row.copy(plan = plan.copy(slots = listOf(old) + plan.slots.drop(1)).pack()))
            store.dao.update(store.dao.cursor()!!.copy(position = at.copy(clusterPart = 1).pack(),
                pendingLoad = grams, pendingReps = listOf(2).pack()))
        }
        db.close()
        open()
    }

    private fun interruptedCluster(action: suspend (SetPosition) -> Unit) = runBlocking {
        resumeOldCluster()
        part()
        val at = position()
        val partial = PartialCluster(at, session().currentSlot!!.exercise.id, 40000, listOf(2, 2))
        action(at)
        db.close()
        open()
        val summary = requireNotNull(gym.finish())
        assertEquals(partial, summary.unfinishedCluster)
        assertEquals(0, summary.doneWorkSets)
        assertTrue(summary.records.all { it.rating == null })
        assertEquals(summary, gym.sessions.first().single())
    }

    @Test fun painAndSubsequentSkipKeepTheInterruptedCluster() = interruptedCluster { at ->
        gym.reportPain(at, BodyArea.WRIST, null)
        assertEquals(BodyArea.WRIST, session().painEvents.single().area)
        assertTrue(session().records.filterNot { it.position.isWarmup }.all { it.status == SetStatus.SKIPPED_PAIN })
        val decision = position()
        assertEquals(LogResult.Saved(decision), gym.skipSlot(decision))
    }

    @Test fun swapPreservesTheOutgoingCluster() = interruptedCluster { at ->
        val replacement = gym.substitutes(SessionType.UPPER_A, at.slotOrder).first()
        assertEquals(LogResult.Saved(at), gym.swap(at, replacement.id))
    }

    @Test fun skipKeepsTheInterruptedCluster() = interruptedCluster { at ->
        assertEquals(LogResult.Saved(at), gym.skipSlot(at))
    }

    @Test fun directFinishKeepsTheInterruptedCluster() = interruptedCluster { }

    @Test fun upgradeResumesInTheMiddleOfAnOldCluster() = runBlocking {
        resumeOldCluster()
        gym.setMovementLimits(setOf(BioTag.HIGH_BRACING), false, null)
        assertNull(session().target)
        assertEquals(LogResult.Failed(LogFailure.EXERCISE_UNAVAILABLE), gym.logClusterPart(position(), 40000, 2))
        gym.setMovementLimits(emptySet(), false, null)
        assertEquals(40000, session().target?.loadGrams)
        assertEquals(2, session().target?.reps)
        part()
        gym.timer.skip()
        val last = position()
        assertEquals(LogResult.Saved(last), gym.finishCluster(last, 40000, 1, SetRating.OK))
        assertEquals(listOf(2, 2, 1), session().records.last().reps)
        assertEquals(1, session().doneWorkSets)
        assertEquals(0, position().clusterPart)

        assertEquals(SessionStatus.INCOMPLETE, gym.finish()!!.status)
        assertTrue(gym.start(SessionVariant.SHORT, emptyMap(), confirmedSameDay = true) is StartResult.Started)
        assertTrue(session().preview.slots.all { it.clusterPattern == null && it.plannedSets == 3 })
        assertEquals(listOf(12500, 20000, 27500), session().preview.warmup!!.ramp.map { it.loadGrams })
        warmup()
        assertEquals(35000, session().target?.loadGrams)
        assertEquals(ReasonCode.FROM_CLUSTER, session().target?.reason?.code)
        assertEquals(6, session().target?.reps)
    }

    @Test fun resumedTargetUsesTodaysAbsenceButNeverChangesAPendingLoad() = runBlocking {
        resumeOldCluster(80000)
        val afterGap = clock.instant().plus(Duration.ofDays(60))
        reopenAt(afterGap)
        assertEquals(80000, session().target?.loadGrams)
        val second = position()
        assertEquals(LogResult.Saved(second), gym.logClusterPart(second, 80000, 2))
        gym.timer.skip()
        val third = position()
        assertEquals(LogResult.Saved(third), gym.finishCluster(third, 80000, 2, SetRating.OK))
        gym.finish()
        assertTrue(gym.start(SessionVariant.SHORT, emptyMap(), confirmedSameDay = true) is StartResult.Started)
        warmup()
        assertEquals(70000, session().target?.loadGrams)
        reopenAt(afterGap.plus(Duration.ofDays(60)))
        assertEquals(55000, session().target?.loadGrams)
    }

    @Test fun recoveredCardioRechecksBothMovementLimitsAndEquipmentWithoutChangingRamp() = runBlocking {
        gym.finish()
        val bike = Equipment("bike", "bike", "bike", true, 0, 0, 0)
        gym.update(bike)
        assertTrue(gym.start(SessionVariant.SHORT, emptyMap(), confirmedSameDay = true) is StartResult.Started)
        val saved = session().preview.warmup!!
        assertTrue(WarmupActivity.STATIONARY_BIKE in saved.activities)
        val filtered = saved.copy(activities = saved.activities - WarmupActivity.STATIONARY_BIKE)
        gym.setMovementLimits(setOf(BioTag.DEEP_KNEE), false, null)
        db.close()
        open()
        assertEquals(filtered, session().preview.warmup)
        gym.setMovementLimits(emptySet(), false, null)
        assertEquals(saved, session().preview.warmup)
        gym.update(bike.copy(available = false))
        assertEquals(filtered, session().preview.warmup)
    }

    @Test fun homeObservesLastNightsGraceDeadlineWithoutADatabaseWrite() = runBlocking {
        gym.finish()
        gym.save(OnboardingAnswer.Schedule(setOf(DayOfWeek.MONDAY), LocalTime.of(22, 30), true))
        val deadline = Instant.parse("2026-01-06T01:30:00Z")
        val current = reopenAt(deadline.minusMillis(200))
        val misses = mutableListOf<LocalDate?>()
        withTimeout(5000) {
            gym.next.take(2).collect {
                misses += requireNotNull(it).missedTrainingDate
                current.set(deadline)
            }
        }
        assertEquals(listOf(null, LocalDate.parse("2026-01-05")), misses)
    }

    @Test fun homeRollsOverOnSaturdayWithNoDatabaseWrite() = runBlocking {
        gym.finish()
        val beforeMidnight = Instant.parse("2026-01-09T23:59:59.800Z")
        val current = reopenAt(beforeMidnight)
        val weeks = mutableListOf<MissedWeek>()
        withTimeout(5000) {
            gym.next.take(2).collect {
                weeks += requireNotNull(it?.missedWeek)
                current.set(beforeMidnight.plusSeconds(1))
            }
        }
        assertEquals(listOf(1, 7), weeks.map { it.daysUntilFriday })
        assertEquals(listOf(7L, 8L), weeks.map { it.daysSinceSession })
        assertEquals(weeks.first().remainingSets, weeks.last().remainingSets)
    }

    @Test fun missedWeekUsesClosedVisitsAndThisWeeksWorkingSets() = runBlocking {
        gym.finish()
        gym.save(OnboardingAnswer.Schedule(setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY), LocalTime.NOON, true))
        fun move(days: Long) {
            db.close()
            open(Clock.offset(clock, Duration.ofDays(days)))
        }
        move(4) // Tuesday after the first scheduled Monday
        val monday = LocalDate.parse("2026-01-05")
        val first = requireNotNull(gym.next.first())
        assertEquals(monday, first.missedTrainingDate)
        gym.save(OnboardingAnswer.TrainingStyle(true, false))
        assertTrue(gym.start(SessionVariant.SHORT, emptyMap()) is StartResult.Started)
        warmup()
        val at = position()
        assertEquals(LogResult.Saved(at), gym.logSet(at, 20_000, 8, SetRating.OK))
        gym.timer.skip()
        gym.reportPain(position(), BodyArea.SHOULDER, null)
        gym.skipSlot(position())
        assertEquals(SessionStatus.INCOMPLETE, gym.finish()!!.status)
        assertNull(gym.next.first()!!.missedTrainingDate)

        move(6) // Thursday: Tuesday covered one due visit, Wednesday is outstanding
        val thursday = gym.next.first()!!
        val week = requireNotNull(thursday.missedWeek)
        assertEquals(monday.plusDays(2), thursday.missedTrainingDate)
        assertEquals(2, week.daysUntilFriday)
        assertEquals(2L, week.daysSinceSession)
        // The one working set counts for its recorded muscle; warmups and skips earn no sets.
        val data = TrainingData.load(context.assets)
        val store = GymStore(db, data, Clock.offset(clock, Duration.ofDays(6)))
        val expected = store.transaction {
            listOf(SessionType.UPPER_A, SessionType.LOWER_A).flatMap {
                store.planner.preview(it, SessionVariant.FULL, store.inputs())!!.slots
            }.groupBy { it.exercise.primaryMuscle }.mapValues { (muscle, slots) ->
                slots.sumOf { it.plannedSets } - if (muscle == Muscle.CHEST) 1 else 0
            }.filterValues { it > 0 }
        }
        assertEquals(expected, week.remainingSets)
        move(29)
        val later = gym.next.first()!!.missedWeek!!
        assertEquals(25L, later.daysSinceSession)
        assertEquals(2, later.sessionsLeft)

        val openAnswers = gym.screening.first().answers
        gym.update(openAnswers.copy(currentPain = HealthAnswer.YES))
        assertNull(gym.next.first())
        gym.update(openAnswers)
        assertNull(gym.next.first()!!.missedTrainingDate)
    }

    @Test fun defaultButtonsReachWorkingWeightsForEveryLoadedStation() = runBlocking {
        val data = TrainingData.load(context.assets)
        val defaults = defaultGear(context, data) + machineGear(context, data)
        gym.save(OnboardingAnswer.Gym(defaults, DumbbellEntryMode.PER_HAND))
        for (type in data.exercises.map { it.equipmentType }.distinct()) {
            val item = defaults.single { it.type == type }
            val target = when (type) {
                "dumbbell" -> 25_000
                "ez_bar" -> 30_000
                ASSISTED_STATION -> 0
                "leg_press_machine", "hack_squat_machine" -> 160_000
                "barbell", "smith" -> 80_000
                else -> 40_000
            }
            var load = item.minGrams
            while (load < target) {
                val next = requireNotNull(gym.loadStep(item.id, load, true)) { type }
                assertEquals(type, load + item.stepGrams, next)
                load = next
            }
            assertEquals(target, load)
        }
    }

    @Test fun reopeningWidensOnlyTheUntouchedLegacyGym() = runBlocking {
        val defaults = defaultGear(context, TrainingData.load(context.assets))
        val old = defaults.map { it.copy(maxGrams = it.minGrams + it.stepGrams) }
        gym.save(OnboardingAnswer.Gym(old, DumbbellEntryMode.PER_HAND))
        gym.initializeGear(context)
        assertEquals(defaults.toSet(), gym.equipment.first().toSet())
        val customized = old.map { if (it.type == "barbell") it.copy(maxGrams = 65_000) else it }
        gym.save(OnboardingAnswer.Gym(customized, DumbbellEntryMode.PER_HAND))
        gym.initializeGear(context)
        assertEquals(customized.toSet(), gym.equipment.first().toSet())
    }

    @Test fun defaultBenchRampRisesAndTypedWeightCanExceedButtonRange() = runBlocking {
        gym.finish()
        gym.save(OnboardingAnswer.Gym(defaultGear(context, TrainingData.load(context.assets)), DumbbellEntryMode.PER_HAND))
        gym.save(OnboardingAnswer.TrainingStyle(true, false))
        gym.start(SessionVariant.SHORT, emptyMap(), confirmedSameDay = true)
        warmup()
        val at = position()
        assertEquals(LogResult.Saved(at), gym.logSet(at, 260_000, 8, SetRating.OK))
        assertEquals(260_000, session().records.last().loadGrams)
        gym.editSet(session().records.last().id, 60_000, listOf(8), SetRating.OK)
        gym.finish()
        val ramp = requireNotNull(gym.preview(SessionVariant.SHORT)?.warmup).ramp
        assertEquals(listOf(22_500, 35_000, 47_500), ramp.map { it.loadGrams })
        gym.start(SessionVariant.SHORT, emptyMap(), confirmedSameDay = true)
        val station = gym.equipment.first().single { it.type == "barbell" }
        gym.update(station.copy(stepGrams = 10_000))
        assertEquals(20_000, session().target!!.loadGrams)
    }

    @Test fun failedWritesLeaveSessionActiveAndPublishTypedFailures() = runBlocking {
        val before = session()
        suspend fun checkFailure(kind: StorageAction, sql: String, action: suspend () -> Unit) {
            db.openHelper.writableDatabase.execSQL("CREATE TRIGGER fail $sql BEGIN SELECT RAISE(ABORT,'test failure'); END")
            val event = async(start = CoroutineStart.UNDISPATCHED) { gym.storageFailures.first() }
            action()
            assertEquals(kind, withTimeout(3000) { event.await() })
            db.openHelper.writableDatabase.execSQL("DROP TRIGGER fail")
        }
        checkFailure(StorageAction.PAIN, "BEFORE INSERT ON PainRow") {
            assertTrue(gym.reportPain(position(), BodyArea.OTHER, null).isEmpty())
        }
        checkFailure(StorageAction.FINISH, "BEFORE UPDATE ON Workout") { assertNull(gym.finish()) }
        checkFailure(StorageAction.EQUIPMENT, "BEFORE UPDATE ON EquipmentRow") { gym.update(gym.equipment.first().first()) }
        checkFailure(StorageAction.HEALTH, "BEFORE UPDATE ON ScreeningRow") { gym.update(gym.screening.first().answers) }
        checkFailure(StorageAction.ONBOARDING, "BEFORE UPDATE ON ProfileRow") { gym.save(OnboardingAnswer.TrainingStyle(false, false)) }
        checkFailure(StorageAction.TIMER, "BEFORE UPDATE ON ActiveCursor") { gym.timer.skip() }
        assertEquals(before, session())
    }

    @Test fun racingTapsAndStaleTokenCannotFillNextPart() = runBlocking {
        warmup()
        val at = position()
        val results = List(2) { async(Dispatchers.Default) { gym.logSet(at, 40000, 8, SetRating.OK) } }.awaitAll()
        assertEquals(setOf(LogResult.Saved(at), LogResult.AlreadyLogged(at)), results.toSet())
        val before = session()
        assertEquals(1, before.doneWorkSets)
        assertEquals(LogResult.StalePosition(before.position), gym.skipSlot(at.copy(revision = 99)))
        assertEquals(before, session())
    }

    @Test fun reopenedDatabaseRecoversPartialClusterDeadlineAndUndoAcrossFinalPart() = runBlocking {
        warmup()
        val first = position()
        assertEquals(LogResult.Saved(first), gym.logSet(first, 40000, 8, SetRating.OK))
        val before = session()
        val deadline = TimerState.Running(TimerKind.REST, clock.instant().plusSeconds(90), clock.instant())
        db.close()
        open()
        assertEquals(before, session())
        assertEquals(deadline, gym.timer.state.first())
        assertEquals(LogResult.AlreadyLogged(first), gym.logSet(first, 40000, 8, SetRating.OK))
        gym.timer.skip()
        val second = position()
        assertEquals(LogResult.Saved(second), gym.logSet(second, 40000, 8, SetRating.OK))
        assertEquals(listOf(8), session().records.last().reps)
        assertEquals(TimerState.Running(TimerKind.REST, clock.instant().plusSeconds(90), clock.instant()), gym.timer.state.first())
        db.close()
        open()
        assertEquals(LogResult.Saved(second), gym.undo(second))
        assertEquals(second, position())
        assertEquals(1, session().doneWorkSets)
        assertEquals(TimerState.Idle, gym.timer.state.first())
    }

    @Test fun adjustmentsAndSkipSurviveReopeningWithoutRestartingTheCountdown() = runBlocking {
        val at = position()
        gym.logWarmup(at, 10000, 8)
        gym.timer.adjust(30)
        db.close()
        open(Clock.offset(clock, Duration.ofSeconds(70)))
        assertEquals(TimerState.Running(TimerKind.REST, clock.instant().plusSeconds(90), clock.instant()), gym.timer.state.first())
        gym.timer.adjust(-30)
        assertEquals(TimerState.Finished(TimerKind.REST), gym.timer.state.first())
        assertNull(session().undoPosition)
        gym.timer.skip()
        db.close()
        open(Clock.offset(clock, Duration.ofSeconds(80)))
        assertEquals(TimerState.Idle, gym.timer.state.first())
        assertEquals(1, session().records.size)
    }

    @Test fun adjustedRestKeepsItsOriginalStartAfterReopening() = runBlocking {
        val at = position()
        gym.logWarmup(at, 10000, 8)
        assertEquals(60, (gym.timer.state.first() as TimerState.Running).totalSeconds)
        db.close()
        open(Clock.offset(clock, Duration.ofSeconds(15)))
        gym.timer.adjust(30)
        db.close()
        open(Clock.offset(clock, Duration.ofSeconds(30)))
        val extended = gym.timer.state.first() as TimerState.Running
        assertEquals(90, extended.totalSeconds)
        assertEquals(clock.instant(), extended.startedAt)
        gym.timer.adjust(-30)
        db.close()
        open(Clock.offset(clock, Duration.ofSeconds(45)))
        val shortened = gym.timer.state.first() as TimerState.Running
        assertEquals(60, shortened.totalSeconds)
        assertEquals(clock.instant().plusSeconds(60), shortened.endsAt)
    }

    @Test fun expiredDeadlineAndResumePromptUseTheReopenedClock() = runBlocking {
        val at = position()
        gym.logWarmup(at, 10000, 8)
        db.close()
        open(Clock.offset(clock, Duration.ofHours(12)))
        assertTrue(session().resumeConfirmationRequired)
        assertNull(session().undoPosition)
        assertEquals(TimerState.Finished(TimerKind.REST), gym.timer.state.first())
        assertEquals(LogResult.Failed(LogFailure.UNDO_EXPIRED), gym.undo(at))
    }

    @Test fun abortedCursorWriteRollsBackSetReceiptAndTimer() = runBlocking {
        val at = position()
        val before = session()
        val sql = db.openHelper.writableDatabase
        sql.execSQL("CREATE TRIGGER fail_cursor BEFORE UPDATE ON ActiveCursor BEGIN SELECT RAISE(ABORT,'test failure'); END")
        assertEquals(LogResult.Failed(LogFailure.SAVE_FAILED), gym.logWarmup(at, 10000, 8))
        db.close()
        open()
        assertEquals(before, session())
        assertEquals(TimerState.Idle, gym.timer.state.first())
        db.openHelper.writableDatabase.execSQL("DROP TRIGGER fail_cursor")
        assertEquals(LogResult.Saved(at), gym.logWarmup(at, 10000, 8))
    }

    private suspend fun workSet(reps: Int = 8) {
        val at = position()
        assertEquals(LogResult.Saved(at), gym.logSet(at, 40000, reps, SetRating.OK))
    }

    @Test fun recoveredTargetsFollowWorkingRecordsThroughUndoEditDeleteAndSwap() = runBlocking {
        warmup()
        assertNull(session().target!!.loadGrams)
        workSet(8)
        val last = session().records.last()
        assertEquals(40000, session().target!!.loadGrams)
        assertEquals(LogResult.Saved(last.position), gym.undo(last.position))
        assertEquals(0, session().doneWorkSets)
        assertNull(session().target!!.loadGrams)
        assertEquals(LogResult.Saved(last.position), gym.logSet(last.position, 40000, 8, SetRating.OK))
        val first = session().records.last()
        gym.timer.skip()
        workSet(8)
        val second = session().records.last()
        assertEquals(LogResult.Saved(second.position), gym.editSet(second.id, 42500, listOf(7), SetRating.OK))
        db.close()
        open()
        val next = session().target!!
        assertEquals(42500, next.loadGrams)
        assertEquals(6, next.reps)
        assertEquals(ReasonCode.PREVIOUS_SET_THIS_SESSION, next.reason.code)
        assertEquals(LogResult.Saved(second.position), gym.deleteSet(second.id))
        assertEquals(first.loadGrams, session().target!!.loadGrams)
        val at = position()
        val replacement = gym.substitutes(SessionType.UPPER_A, at.slotOrder).first()
        assertEquals(LogResult.Saved(at), gym.swap(at, replacement.id))
        assertEquals(replacement.id, session().currentSlot!!.exercise.id)
        assertNull(session().target!!.loadGrams)
    }

    @Test fun earlyFinishAfterReopeningCountsOnlyCompletedWorkAndPreservesPartialCluster() = runBlocking {
        warmup()
        workSet(8)
        gym.timer.skip()
        db.close()
        open()
        val active = session()
        assertTrue(active.doneWorkSets < active.plannedWorkSets)
        assertEquals(1, active.doneWorkSets)
        val summary = requireNotNull(gym.finish())
        db.close()
        open()
        assertNull(gym.active.first())
        assertEquals(summary, gym.sessions.first().single())
        assertEquals(active.plannedWorkSets, summary.plannedWorkSets)
        assertEquals(1, summary.doneWorkSets)
    }

    @Test fun editedTotalsAndCompletionAtHalfSurviveRestartAndAdvanceCycleOnlyOnce() = runBlocking {
        gym.finish()
        val gear = gym.equipment.first().filter { it.type in setOf("barbell", "rack", "bench") }
        gym.save(OnboardingAnswer.Gym(gear, DumbbellEntryMode.PER_HAND))
        for (count in 2..3) {
            assertTrue(gym.start(SessionVariant.FULL, emptyMap(), confirmedSameDay = true) is StartResult.Started)
            warmup()
            repeat(count) {
                workSet(8)
                gym.timer.skip()
            }
            val record = session().records.last()
            val position = position()
            assertEquals(LogResult.Saved(record.position), gym.editSet(record.id, 40000, listOf(7), SetRating.EASY))
            assertEquals(position, position())
            val summary = requireNotNull(gym.finish())
            assertEquals(6, summary.plannedWorkSets)
            assertEquals(count, summary.doneWorkSets)
            assertEquals(count * 8 - 1, summary.workReps)
            assertEquals(if (count == 3) SessionStatus.COMPLETED else SessionStatus.INCOMPLETE, summary.status)
            db.close()
            open()
            assertEquals(summary, gym.finish())
            assertEquals(summary, gym.sessions.first().first())
            assertEquals(if (count == 3) SessionType.LOWER_A else SessionType.UPPER_A, gym.next.first()!!.type)
        }
    }

    @Test fun gateEquipmentAndLimitsAreReadInsideSessionActions() = runBlocking {
        warmup()
        val at = position()
        val original = session().currentSlot!!.exercise.id
        val gear = gym.equipment.first().single { it.type == "rack" }
        gym.update(gear.copy(available = false))
        assertNull(session().target)
        assertEquals(LogResult.Failed(LogFailure.EXERCISE_UNAVAILABLE), gym.logSet(at, 40000, 8, SetRating.OK))
        assertFalse(gym.substitutes(SessionType.UPPER_A, at.slotOrder).any { "rack" in it.requiredEquipmentTypes })
        gym.setMovementLimits(setOf(BioTag.OVERHEAD), false, null)
        assertFalse(gym.reportPain(at, BodyArea.OTHER, null).any { BioTag.OVERHEAD in it.tags || it.id == original })
        gym.finish()
        val answers = gym.screening.first().answers.copy(relatedSurgery = HealthAnswer.UNKNOWN)
        gym.update(answers)
        db.close()
        open()
        val closed = TrainingGate.NeedsSpecialistLimits(emptySet(), relatedSurgery = true)
        assertEquals(closed, gym.gate.first())
        assertEquals(StartResult.GateClosed(closed), gym.start(SessionVariant.FULL, emptyMap()))
        assertNull(gym.preview(SessionVariant.SHORT))
        assertEquals(answers, gym.state.first().health!!.answers)
    }

    @Test fun progressionRoundsTheActualEditedLoadAndAdvancesEditedReps() = runBlocking {
        gym.finish()
        gym.save(OnboardingAnswer.TrainingStyle(true, false))
        gym.start(SessionVariant.SHORT, emptyMap(), confirmedSameDay = true)
        warmup()
        assertNull(session().target!!.loadGrams)
        val at = position()
        assertEquals(LogResult.Saved(at), gym.logSet(at, 21000, 8, SetRating.OK))
        val id = session().records.last().id
        assertEquals(LogResult.Saved(at), gym.editSet(id, 22000, listOf(9), SetRating.EASY))
        gym.timer.skip()
        val second = position()
        assertEquals(LogResult.Saved(second), gym.logSet(second, 30000, 7, SetRating.OK))
        assertEquals(30000, session().target!!.loadGrams)
        assertEquals(LogResult.Saved(second), gym.undo(second))
        assertEquals(22000, session().target!!.loadGrams)
        gym.finish()
        gym.start(SessionVariant.SHORT, emptyMap(), confirmedSameDay = true)
        warmup()
        assertEquals(20000, session().target!!.loadGrams)
        assertEquals(10, session().target!!.reps)
        val repeat = position()
        gym.logSet(repeat, 22000, 9, SetRating.HARD)
        assertEquals(LogResult.Saved(repeat), gym.deleteSet(session().records.last().id))
        assertEquals(LogResult.AlreadyLogged(repeat), gym.logSet(repeat, 22000, 9, SetRating.HARD))
        assertEquals(0, requireNotNull(gym.finish()).doneWorkSets)
    }

    @Test fun editedAndDeletedWorkingSetsChangeLiveSuggestionsAndPendingAssessmentBlocksThem() = runBlocking {
        gym.finish()
        gym.save(OnboardingAnswer.TrainingStyle(true, false))
        suspend fun startBench() {
            assertTrue(gym.start(SessionVariant.SHORT, emptyMap(), confirmedSameDay = true) is StartResult.Started)
            warmup()
        }
        suspend fun recordBench(rating: SetRating) {
            repeat(3) {
                val at = position()
                assertEquals(LogResult.Saved(at), gym.logSet(at, 40000, 10, rating))
                gym.timer.skip()
            }
        }
        startBench()
        recordBench(SetRating.OK)
        gym.finish()
        startBench()
        assertEquals(40000, session().target!!.loadGrams)
        recordBench(SetRating.HARD)
        // The final version of each set supplies both the load and its rating.
        for (set in session().records.filter { !it.position.isWarmup })
            assertEquals(LogResult.Saved(set.position), gym.editSet(set.id, 40000, listOf(10), SetRating.OK))
        gym.finish()
        startBench()
        assertEquals(42500, session().target!!.loadGrams)
        assertEquals(ReasonCode.PROGRESS_STEP, session().target!!.reason.code)
        val data = TrainingData.load(context.assets)
        gym = GymRepositories(db, data.copy(healthRules = data.healthRules.copy(
            reviewStatus = tech.levian.body.engine.ReviewStatus.REVIEWED)), clock)
        val healthy = gym.screening.first().answers
        gym.update(healthy.copy(conditions = healthy.conditions + (HealthTag.KIDNEY to HealthAnswer.UNKNOWN)))
        assertEquals(setOf(HealthTag.KIDNEY), gym.needsAssessment.first())
        assertEquals(40000, session().target!!.loadGrams)
        assertEquals(ReasonCode.ASSESSMENT_HOLD, session().target!!.reason.code)
        gym.update(healthy)
        recordBench(SetRating.OK)
        val deleted = session().records.last()
        assertEquals(LogResult.Saved(deleted.position), gym.deleteSet(deleted.id))
        gym.finish()
        startBench()
        assertEquals(40000, session().target!!.loadGrams)
    }

    @Test fun repeatedMissAnswerSurvivesReopeningAndAcceptsAnotherActualLoad() = runBlocking {
        gym.finish()
        gym.save(OnboardingAnswer.TrainingStyle(true, false))
        repeat(2) {
            gym.start(SessionVariant.SHORT, emptyMap(), confirmedSameDay = true)
            warmup()
            for (reps in listOf(8, 8, 5)) {
                val at = position()
                assertEquals(LogResult.Saved(at), gym.logSet(at, 40000, reps, SetRating.OK))
                gym.timer.skip()
            }
            assertEquals(SessionStatus.INCOMPLETE, gym.finish()!!.status)
        }
        gym.start(SessionVariant.SHORT, emptyMap(), confirmedSameDay = true)
        warmup()
        val at = position()
        val before = session().target!!
        val question = requireNotNull(before.dropQuestion)
        assertEquals(40000, before.loadGrams)
        assertEquals(3, session().currentSlot!!.plannedSets)
        assertEquals(LogResult.Saved(at), gym.answerDrop(at, question, DropChoice.LIGHTER))
        assertTrue(gym.answerDrop(at, question, DropChoice.KEEP) is LogResult.StalePosition)
        db.close()
        open()
        val answered = session()
        assertEquals(DropChoice.LIGHTER, answered.preview.dropAnswers.single().choice)
        assertEquals(2, answered.currentSlot!!.plannedSets)
        assertEquals(35000, answered.target!!.loadGrams)
        assertEquals(ReasonCode.LIGHTER_CHOSEN, answered.target!!.reason.code)
        val point = position()
        assertEquals(LogResult.Saved(point), gym.logSet(point, 38500, 9, SetRating.OK))
        gym.timer.skip()
        assertEquals(38500, session().records.last().loadGrams)
        val last = position()
        assertEquals(LogResult.Saved(last), gym.logSet(last, 40000, 9, SetRating.OK))
        assertTrue(position().slotOrder > at.slotOrder)
    }

    @Test fun painRequiresExplicitReturnAndReducesComparableLoadAfterReopening() = runBlocking {
        warmup()
        workSet(8)
        gym.timer.skip()
        val exercise = session().currentSlot!!.exercise.id
        val alternatives = gym.reportPain(position(), BodyArea.SHOULDER, null)
        assertFalse(alternatives.any { it.id == exercise })
        assertTrue(session().awaitingPainDecision)
        assertEquals(2, requireNotNull(gym.finish()).skippedPainSets)
        db.close()
        open()
        assertFalse(gym.preview(SessionVariant.SHORT)!!.slots.any { it.exercise.id == exercise })
        gym.answerStillInPain(exercise, true)
        assertFalse(gym.preview(SessionVariant.SHORT)!!.slots.any { it.exercise.id == exercise })
        gym.answerStillInPain(exercise, false)
        gym.start(SessionVariant.SHORT, emptyMap(), confirmedSameDay = true)
        warmup()
        assertEquals(exercise, session().currentSlot!!.exercise.id)
        assertEquals(35000, session().target!!.loadGrams)
        assertEquals(ReasonCode.PAIN_RETURN, session().target!!.reason.code)
    }
}
