package tech.levian.body.engine

import java.time.Duration
import java.time.Instant
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test
import tech.levian.body.model.*

class ProgressionTest {
    private val now = Instant.parse("2026-05-16T18:00:00Z")
    private val machine = Equipment("station", "stack", "", true, 5000, 0, 150000)
    private fun slot(id: String, min: Int = 8, max: Int = 12, type: LoadType = LoadType.MACHINE_STACK,
        cluster: Boolean = false): PlannedSlot {
        val lift = Exercise(id, "", "", Muscle.BACK, BodyPosition.SEATED, type, machine.type,
            min, max, cluster, true, 1, emptySet(), emptyList(), emptyList(), YoutubeLink.Search(""))
        return PlannedSlot(0, lift, machine.id, if (cluster) 4 else 3, listOf(2, 2, 2).takeIf { cluster },
            90, 20.takeIf { cluster }, Reason(ReasonCode.PLANNED))
    }

    private fun session(slot: PlannedSlot, grams: Int, days: Int = 1,
        reps: List<List<Int>> = List(slot.plannedSets) { slot.clusterPattern ?: listOf(slot.exercise.repMax) }): SessionSummary {
        val end = now.minus(Duration.ofDays(days.toLong()))
        val id = 100L - days
        val records = reps.mapIndexed { i, parts -> SetRecord(i.toLong(), SetPosition(id, 0, false, i, null),
            slot.exercise.id, slot.equipmentId, slot.exercise.loadType, grams, parts, SetRating.OK, 2, SetStatus.DONE, end) }
        return SessionSummary(id, SessionType.UPPER_A, SessionVariant.FULL, SessionStatus.COMPLETED,
            end, end, slot.plannedSets, records, emptyList(), plannedSlots = listOf(slot))
    }
    private fun two(slot: PlannedSlot, grams: Int) = listOf(session(slot, grams, 3), session(slot, grams))
    private fun target(slot: PlannedSlot, history: List<SessionSummary>, gear: Equipment = machine, index: Int = 0,
        assessment: Boolean = false, deload: DeloadCause? = null) =
        progressionTarget(slot, index, slot.clusterPattern?.let { 0 }, history, gear, now,
            allowIncrease = !assessment, deload = deload)
    private fun assertTarget(grams: Int?, reps: Int, target: SetTarget?) {
        assertEquals(grams, requireNotNull(target).loadGrams)
        assertEquals(reps, target.reps)
    }

    @Test fun bridgeFromClusterUsesRealGridWithoutMakingClustersOrdinarySuccesses() {
        val old = slot("press", cluster = true)
        val lift = slot("press")
        val logs = two(old, 80000)
        val first = target(lift, logs)
        assertTarget(70000, 8, first)
        assertEquals(ReasonCode.FROM_CLUSTER, first!!.reason.code)
        assertEquals(first, workTarget(lift, 0, null, logs, machine))
        assertEquals(listOf(25000, 40000, 55000), rampTargets(lift.exercise, first.loadGrams, machine).map { it.loadGrams })
        assertTarget(72000, 8, target(lift, logs, machine.copy(extraLoadsGrams = listOf(72000))))
        assertTarget(45000, 12, target(lift, logs + session(lift, 45000, 4)))
        assertTarget(null, 8, target(lift.copy(equipmentId = "other"), logs, machine.copy(id = "other")))
        assertTarget(null, 8, target(slot("other"), logs))
        assertTarget(null, 8, target(slot("press", type = LoadType.TOTAL), logs))
        assertTarget(60000, 8, target(lift, listOf(session(old, 80000, 28))))
        assertTarget(70000, 8, target(lift, logs, deload = DeloadCause.TRAINING_WEEKS))
        assertTarget(55000, 8, progressionTarget(lift, 0, null, listOf(session(old, 80000, 60)),
            machine, now, true, PainState(PainStatus.RETURNING), DeloadCause.TRAINING_WEEKS))
    }

    @Test fun laterOrdinarySetsUseTheLowerOfTheirOwnClusterReductionAndTodaysLoad() {
        val lift = slot("press")
        val old = session(slot("press", cluster = true), 100000, 60)
        val logs = listOf(old.copy(records = listOf(old.records[0], old.records[1].copy(loadGrams = 50000))))
        assertTarget(70000, 8, target(lift, logs))
        fun second(grams: Int) = progressionTarget(lift, 1, null, logs, machine, now, true,
            activeRecords = session(lift, grams, 0).records.take(1))
        assertTarget(35000, 8, second(70000))
        assertTarget(45000, 8, workTarget(lift, 1, null, logs, machine,
            activeRecords = session(lift, 70000, 0).records.take(1)))
        assertEquals(ReasonCode.FROM_CLUSTER, second(70000)!!.reason.code)
        assertTarget(30000, 8, second(30000))
        assertEquals(ReasonCode.PREVIOUS_SET_THIS_SESSION, second(30000)!!.reason.code)
    }

    @Test fun clusterBridgeStaysWithinRequestedBodyweightHistory() {
        val lift = slot("pull", type = LoadType.BODYWEIGHT)
        val old = slot("pull", type = LoadType.BODYWEIGHT, cluster = true)
        val logs = listOf(session(old, -10000, 2), session(old, 20000))
        fun inMode(mode: BodyweightMode) = progressionTarget(lift, 0, null, logs,
            machine.copy(minGrams = -50000), now, true, bodyweightMode = mode)
        assertTarget(-20000, 8, inMode(BodyweightMode.ASSISTED))
        assertTarget(10000, 8, inMode(BodyweightMode.WEIGHTED))
        assertTarget(null, 8, inMode(BodyweightMode.UNASSISTED))
    }

    @Test fun goalStrengthUsesFourCompleteClustersAtOneLoadOnTheSelectedStation() {
        val slot = slot("key", cluster = true)
        val good = session(slot, 55000)
        val heavy = session(slot, 80000)
        val history = listOf(good, session(slot.copy(equipmentId = "other"), 95000),
            session(slot.copy(exercise = slot.exercise.copy(loadType = LoadType.PER_HAND)), 95000),
            session(slot.copy(exercise = slot.exercise.copy(id = "other")), 95000),
            heavy.copy(records = heavy.records.drop(1)),
            heavy.copy(records = heavy.records.mapIndexed { i, set -> if (i == 0) set.copy(reps = listOf(2, 2, 1)) else set }),
            heavy.copy(records = heavy.records.mapIndexed { i, set -> if (i == 0) set.copy(loadGrams = 45000) else set }),
            heavy.copy(status = SessionStatus.INCOMPLETE))
        val series = LiftSeries("key", slot.equipmentId, slot.exercise.loadType)
        val goal = Goal(GoalDirection.GAIN, null, null, null, null, mapOf("key" to Span(50000, 60000)), now)
        val report = goalReport(goal, emptyList(), history, listOf(series), now, java.time.ZoneOffset.UTC, true)
        val lift = report.lifts.single()
        assertEquals(1, lift.samples)
        assertEquals(55000, lift.current)
        assertEquals(good.endedAt, lift.measuredAt)
        assertEquals(50, report.overallPercent)
        assertNull(goalReport(goal, emptyList(), history, emptyList(), now, java.time.ZoneOffset.UTC, true).overallPercent)
    }

    @Test fun exampleA_requiresTwoConsecutiveComparableSuccesses() {
        val lift = slot("lat_pulldown")
        val history = two(lift, 50000)
        assertTarget(50000, 12, target(lift, history.take(1)))
        assertTarget(55000, 8, target(lift, history))
        assertEquals(target(lift, history), target(lift, history.reversed()))
        assertTarget(null, 8, target(lift.copy(equipmentId = "other"), history, machine.copy(id = "other")))
        assertTarget(null, 8, target(lift, emptyList()))
    }

    @Test fun exampleS_painOrOneHardSetOnEitherExecutionVetoesIncrease() {
        val lift = slot("machine_press")
        val history = two(lift, 40000)
        assertTarget(45000, 8, target(lift, history))
        for (index in history.indices) {
            val day = history[index]
            val first = day.records.first()
            val pain = PainEvent(first.position, lift.exercise.id, BodyArea.SHOULDER, null, now)
            for (changed in listOf(day.copy(painEvents = listOf(pain)),
                day.copy(records = listOf(first.copy(rating = SetRating.HARD)) + day.records.drop(1)),
                day.copy(records = day.records.dropLast(1)))) {
                val actual = history.toMutableList().also { it[index] = changed }
                assertTrue(requireNotNull(target(lift, actual)).loadGrams!! <= 40000)
            }
        }
    }

    @Test fun exampleB_largeJumpNeedsTwoExtendedPerformances() {
        val lift = slot("dumbbell_lateral_raise", 12, 15, LoadType.PER_HAND)
        val gear = machine.copy(stepGrams = 2500)
        val history = two(lift, 7500)
        assertTarget(7500, 16, target(lift, history, gear))
        val extended = history.map { it.copy(records = it.records.map { set -> set.copy(reps = listOf(17)) }) }
        assertTarget(7500, 17, target(lift, listOf(history.first(), extended.last()), gear))
        assertTarget(10000, 12, target(lift, extended, gear))
        assertTarget(8000, 12, target(lift, history, gear.copy(extraLoadsGrams = listOf(8000))))
    }

    @Test fun exampleC_holdUsesEditedActualRepsOfEachSet() {
        val lift = slot("seated_cable_row")
        val history = listOf(session(lift, 60000, reps = listOf(listOf(10), listOf(9), listOf(8))))
        assertEquals(listOf(11, 10, 9), (0..2).map { target(lift, history, index = it)!!.reps })
        val manual = session(lift, 45000).copy(records = session(lift, 45000).records.dropLast(1))
        assertTarget(45000, 12, target(lift, listOf(manual)))
        assertTarget(null, 8, target(lift, listOf(manual), index = 2))
    }

    @Test fun exampleD_allPartsOfAllClustersMustReachTargetTwice() {
        val lift = slot("barbell_bench_press", cluster = true)
        val gear = machine.copy(stepGrams = 2500)
        val incomplete = session(lift, 70000, 4, List(3) { listOf(2,2,2) } + listOf(listOf(2,2,1)))
        assertTarget(70000, 2, target(lift, listOf(incomplete), gear))
        assertTarget(72500, 2, target(lift, listOf(incomplete) + two(lift, 70000), gear))
        val missed = List(2) { listOf(2,2,1) } + List(2) { listOf(2,2,2) }
        val result = target(lift, listOf(session(lift, 70000, 3, missed), session(lift, 70000, 1, missed)), gear)!!
        assertEquals(70000, result.loadGrams)
        assertEquals(65000, result.dropQuestion!!.lighter.loadGrams)
    }

    @Test fun exampleE_absenceUsesActualGridAndTierBoundaries() {
        val lift = slot("romanian_deadlift", 8, 10)
        val gear = machine.copy(stepGrams = 2500)
        for ((days, grams) in mapOf(13 to 80000, 14 to 70000, 20 to 70000, 27 to 70000, 28 to 62500, 55 to 62500, 56 to 55000)) {
            val value = target(lift, listOf(session(lift, 80000, days)), gear)!!
            assertEquals(grams, value.loadGrams)
            if (days >= 14) assertEquals(8, value.reps)
        }
    }

    @Test fun exampleF_repeatedDropsKeepActualLoadUntilAnswered() {
        val lift = slot("leg_press", 10, 15)
        val reps = listOf(listOf(12), listOf(11), listOf(8))
        val history = listOf(session(lift, 120000, 4, reps), session(lift, 120000, 1, reps))
        assertNull(target(lift, history.take(1))!!.dropQuestion)
        val result = target(lift, history)!!
        assertEquals(120000, result.loadGrams)
        assertEquals(DropOption(120000, 10, 3), result.dropQuestion!!.keep)
        assertEquals(DropOption(105000, 10, 2), result.dropQuestion!!.lighter)
    }

    @Test fun exampleG_acceptedDeloadReducesClustersAndThenRestoresBaseline() {
        val lift = slot("barbell_bench_press", cluster = true)
        val history = two(lift, 80000)
        assertEquals(2, deloadSets(lift.plannedSets))
        assertTarget(70000, 2, target(lift, history, deload = DeloadCause.TRAINING_WEEKS))
        val light = session(lift, 70000, 0).copy(deload = DeloadCause.TRAINING_WEEKS)
        assertTarget(80000, 2, target(lift, history + light))
    }

    @Test fun bodyweightDeloadCanCrossZeroAndRestoreThePreCycleLoad() {
        val lift = slot("pull_up", type = LoadType.BODYWEIGHT)
        val gear = machine.copy(minGrams = -50000)
        val history = two(lift, 5000)
        val cycle = DeloadCause.TRAINING_WEEKS
        assertTarget(-5000, 8, target(lift, history, gear, deload = cycle))
        val after = history + session(lift, -5000, 0).copy(deload = cycle)
        assertTarget(5000, 8, target(lift, after, gear))
        assertTarget(5000, 8, progressionTarget(lift, 1, null, after, gear, now, true, bodyweightMode = BodyweightMode.WEIGHTED))
    }

    @Test fun examplesQandR_bodyweightAbsenceMovesDownTwoStepsOrStaysAtMinimum() {
        val lift = slot("pull_up", type = LoadType.BODYWEIGHT)
        assertTarget(-30000, 8, target(lift, listOf(session(lift, -20000, 20)), machine.copy(minGrams = -50000)))
        val result = target(lift, listOf(session(lift, 0, 20)))!!
        assertTarget(0, 8, result)
        assertEquals(ReasonCode.BODYWEIGHT_MINIMUM, result.reason.code)
        for (grams in listOf(-5000, 0, 5000)) {
            val gear = machine.copy(minGrams = -50000)
            assertEquals(grams + 5000, target(lift, two(lift, grams), gear)!!.loadGrams)
            assertEquals(grams, target(lift, listOf(session(lift, grams + 5000, 3), session(lift, grams)), gear)!!.loadGrams)
        }
    }

    @Test fun selectedBodyweightModeUsesItsOwnSeriesAndRequiresItsOwnTwoSuccesses() {
        val lift = slot("dip", type = LoadType.BODYWEIGHT)
        val gear = machine.copy(minGrams = -50000)
        val history = listOf(session(lift, -20000, 8), session(lift, 0, 5), session(lift, 5000, 3), session(lift, -20000, 1))
        fun load(mode: BodyweightMode) = progressionTarget(lift, 0, null, history, gear, now, true, bodyweightMode = mode)!!.loadGrams
        assertEquals(-15000, load(BodyweightMode.ASSISTED))
        assertEquals(0, load(BodyweightMode.UNASSISTED))
        assertEquals(5000, load(BodyweightMode.WEIGHTED))
    }

    @Test fun pendingAssessmentBlocksIncreaseAndClusterAndAutoLoadFalseOnlyExtendsReps() {
        val lift = slot("machine_press")
        assertTarget(40000, 12, target(lift, two(lift, 40000), assessment = true))
        val cluster = slot("bench", cluster = true)
        assertNull(target(cluster, two(cluster, 40000), assessment = true))
        val core = lift.copy(exercise = lift.exercise.copy(autoLoad = false))
        assertTarget(40000, 13, target(core, two(core, 40000)))
        val extended = two(core, 40000).map { it.copy(records = it.records.map { set -> set.copy(reps = listOf(18)) }) }
        assertTarget(40000, 14, target(core, extended))
        val light = session(lift, 25000, 0).copy(deload = DeloadCause.TRAINING_WEEKS)
        assertTarget(25000, 8, target(lift, two(lift, 40000) + light, assessment = true, deload = light.deload))
        assertTarget(25000, 8, target(lift, two(lift, 40000) + light, assessment = true))
    }

    @Test fun fatigueRequiresBothHardShareAndThreeComparableRegressions() {
        val lifts = listOf("row", "press", "curl").map { slot(it) }
        fun day(days: Int, reps: Int, hard: Boolean): SessionSummary {
            val rows = lifts.flatMap { lift ->
                session(lift, 40000, days).records.map { it.copy(reps = listOf(reps), rating = if (hard) SetRating.HARD else SetRating.OK) }
            }
            return session(lifts.first(), 40000, days).copy(records = rows)
        }
        fun offer(history: List<SessionSummary>) = deloadState(history, null, now, java.time.ZoneOffset.UTC).offer
        val hard = (4 downTo 1).map { day(it, 10, true) }
        assertNull(offer(hard))
        val weaker = hard.dropLast(1) + day(1, 9, true)
        assertEquals(DeloadCause.HARD_SETS_AND_REGRESSIONS, offer(weaker)?.cause)
        assertNull(offer(weaker.map { it.copy(records = it.records.map { set -> set.copy(rating = SetRating.OK) }) }))
        val changed = weaker.last().copy(records = weaker.last().records.map { it.copy(equipmentId = "new") })
        assertNull(offer(weaker.dropLast(1) + changed))
    }

    @Test fun sixConsecutiveTrainingWeeksOfferFourSessionsAndDecliningDefersFourCompletions() {
        val lift = slot("row")
        val weeks = (0 until 6).flatMap { week -> (1..3).map { session(lift, 40000, week * 7 + it) } }
        fun state(rows: List<SessionSummary>, decision: DeloadDecision? = null) =
            deloadState(rows, decision, now, java.time.ZoneOffset.UTC)
        assertNull(state(weeks.dropLast(1)).offer)
        val offer = requireNotNull(state(weeks).offer)
        assertEquals(DeloadCause.TRAINING_WEEKS, offer.cause)
        val accept = DeloadDecision(offer, true)
        val decline = DeloadDecision(offer, false)
        val next = (1..4).map { session(lift, 40000, 0).copy(id = offer.afterSessionId + it) }
        for (count in 0..3) {
            assertEquals(offer.cause, state(weeks + next.take(count), accept).active)
            assertNull(state(weeks + next.take(count), decline).offer)
        }
        assertNotNull(state(weeks + next, decline).offer)
        val completedCycle = weeks + next.map { it.copy(deload = offer.cause) }
        assertNull(state(completedCycle, accept).active)
        assertNull(state(completedCycle, accept).offer)
    }

    @Test fun interveningDifferentLoadBreaksTheStreakAndWarmupsNeverCount() {
        val lift = slot("row")
        val (earlier, latest) = two(lift, 40000)
        val intermediate = session(lift, 35000, 2)
        assertTarget(40000, 12, target(lift, listOf(earlier, intermediate, latest)))
        val edited = latest.records.first().copy(loadGrams = 35000)
        assertEquals(40000, target(lift, listOf(earlier, latest.copy(records = listOf(edited) + latest.records.drop(1))), index = 1)!!.loadGrams)
        val warmup = intermediate.copy(records = intermediate.records.map { it.copy(position = it.position.copy(isWarmup = true)) })
        assertTarget(45000, 8, target(lift, listOf(earlier, warmup, latest)))
    }

    @Test fun suggestionsUseRealGridForOneThousandSyntheticInputs() {
        val random = Random(603)
        val lift = slot("machine_press")
        repeat(1000) {
            val gear = machine.copy(stepGrams = random.nextInt(1, 10000), minGrams = random.nextInt(5000),
                extraLoadsGrams = List(3) { random.nextInt(150000) })
            val history = two(lift, random.nextInt(200000))
            val grams = target(lift, history, gear)?.loadGrams
            if (grams != null) assertTrue(grams in gear.extraLoadsGrams ||
                (grams in gear.minGrams..gear.maxGrams && (grams - gear.minGrams) % gear.stepGrams == 0))
        }
    }

    @Test fun hardCalibrationUsesTheLightestPlateButAllowsAnEmptySled() {
        fun next(type: LoadType, gear: Equipment, used: Int): Int? {
            val lift = slot("press", type = type)
            val hard = session(lift, used, 0).records.first().copy(rating = SetRating.HARD)
            return progressionTarget(lift, 1, null, emptyList(), gear, now, true, activeRecords = listOf(hard),
                start = StartProfile(null, null, null, HealthScreening(HealthAnswers())))?.loadGrams
        }
        assertEquals(5000, next(LoadType.MACHINE_STACK, machine, 5000))
        val extra = machine.copy(extraLoadsGrams = listOf(2500))
        assertEquals(2500, next(LoadType.MACHINE_STACK, extra, 5000))
        assertEquals(2500, next(LoadType.MACHINE_STACK, extra, 2500))
        assertEquals(0, next(LoadType.PLATES_ADDED, machine, 5000))
    }

    @Test fun signedGridCeilingAppliesToProposalsAndQuestionsButNotTheOwnersClusterEntry() {
        val lift = slot("machine_chest_press")
        val old = slot(lift.exercise.id, cluster = true)
        val age = StartProfile(80000, 30, Experience.BEGINNER, HealthScreening(HealthAnswers()))
        fun capped(slot: PlannedSlot = lift, history: List<SessionSummary> = emptyList(),
            pending: Int? = null, gear: Equipment = machine, limit: Int = 12345) =
            progressionTarget(slot, 0, slot.clusterPattern?.let { 1 }, history, gear, now, true,
                pendingLoad = pending, start = age, visitCeiling = limit)!!
        assertEquals(10000, capped().loadGrams)
        assertEquals(10000, capped(history = two(old, 80000)).loadGrams)
        assertEquals(10000, capped(old, history = two(old, 55000)).loadGrams)
        assertNull(capped(old, history = two(old, 55000), gear = machine.copy(minGrams = 15000)).loadGrams)
        assertEquals(55000, capped(old, pending = 55000).loadGrams)
        assertEquals(55000, capped(old, pending = 55000, gear = machine.copy(minGrams = 15000)).loadGrams)
        val misses = two(lift, 50000).map { s -> s.copy(records = s.records.map { it.copy(reps = listOf(4)) }) }
        val question = requireNotNull(capped(history = misses).dropQuestion)
        assertEquals(10000, question.keep.loadGrams)
        assertEquals(10000, question.lighter.loadGrams)
        val help = machine.copy(type = ASSISTED_STATION, minGrams = -100000, maxGrams = 0)
        val assisted = lift.copy(exercise = lift.exercise.copy(id = "assisted_pull_up",
            loadType = LoadType.BODYWEIGHT, equipmentType = ASSISTED_STATION))
        assertEquals(-55000, capped(assisted, two(assisted, -20000), gear = help, limit = -51000).loadGrams)
    }

    @Test fun randomVisitsRespectEachLowerCeilingAndLeaveUnreducedLiftsAlone() {
        val random = Random(604)
        repeat(1000) { case ->
            val assisted = random.nextBoolean()
            val cluster = !assisted && random.nextBoolean()
            val gear = if (assisted) machine.copy(type = ASSISTED_STATION, minGrams = -150000, maxGrams = 0) else machine
            val lift = if (assisted) {
                val bw = slot("assisted_pull_up", type = LoadType.BODYWEIGHT)
                bw.copy(exercise = bw.exercise.copy(equipmentType = gear.type))
            } else slot("press")
            val prior = if (cluster) slot("press", cluster = true) else lift
            val days = listOf(2, 14, 28, 60).random(random)
            val pain = PainState(PainStatus.RETURNING).takeIf { random.nextBoolean() }
            val cycle = DeloadCause.TRAINING_WEEKS.takeIf { random.nextBoolean() }
            val reduced = pain != null || cycle != null || days >= 14 || cluster
            fun grams() = (if (assisted) -1 else 1) * 5000 * random.nextInt(3, 17)
            val past = session(prior, grams(), days)
            val history = listOf(past.copy(records = past.records.map { it.copy(loadGrams = grams()) }))
            val work = mutableListOf<SetRecord>()
            var limit: Int? = null
            for (i in 0 until lift.plannedSets) {
                fun next(bound: Int?) = progressionTarget(lift, i, null, history, gear, now, true,
                    pain, cycle, activeRecords = work, visitCeiling = bound)!!
                val proposal = next(limit)
                val load = requireNotNull(proposal.loadGrams)
                if (reduced) {
                    assertTrue("case $case, set $i", load <= (limit ?: load))
                } else if (!assisted) {
                    assertEquals(history.single().records[i].loadGrams, load)
                } else {
                    val base = history.single().records.mapNotNull { it.loadGrams }.min()
                    val expected = work.minOfOrNull { requireNotNull(it.loadGrams) - if (it.rating == SetRating.HARD) 5000 else 0 }
                    assertEquals(minOf(base, expected ?: base), load)
                }
                val actual = grams()
                val record = session(lift, actual, 0).records[i].copy(rating = SetRating.entries.random(random),
                    suggestedLoadGrams = load, reasonCode = proposal.reason.code)
                if (reduced) limit = minOf(load, actual)
                work += record
            }
        }
    }
}
