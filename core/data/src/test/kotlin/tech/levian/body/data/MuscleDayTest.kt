package tech.levian.body.data

import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import tech.levian.body.engine.*
import tech.levian.body.model.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MuscleDayTest {
    private val data = TrainingData.load(RuntimeEnvironment.getApplication().assets)
    private val catalog = data.exercises.associateBy { it.id }
    private val context = RuntimeEnvironment.getApplication()
    private val oldGym = defaultGear(context, data)
    private val fullGym = oldGym + machineGear(context, data)
    private val withoutSix = fullGym.filterNot { it.type in setOf("smith", "lateral_raise_machine",
        "seated_leg_curl_machine", "standing_calf_machine", "chest_machine", "shoulder_machine") }
    private val base = PlanInputs(HealthScreening(HealthAnswers(HealthTag.entries.associateWith { HealthAnswer.NO },
        RedFlag.entries.associateWith { HealthAnswer.NO }, HealthAnswer.NO, HealthAnswer.NO)),
        fullGym, web = true)
    private val origin = Instant.parse("2026-01-03T12:00:00Z")
    private val zone = ZoneId.of("Asia/Tehran")
    private val full = SessionVariant.FULL
    private fun time(day: Int) = origin.plusSeconds(86400L * day)
    private fun limited(tags: Set<BioTag>) = base.copy(screening = base.screening.copy(
        limits = listOf(MovementLimits(tags, false, null))))
    private fun engine(inputs: PlanInputs = base, history: List<SessionSummary> = emptyList(), at: Instant = origin) =
        MuscleDay(data.exercises, data.healthRules, inputs, history, emptyMap(), at, zone)

    private fun session(day: Int, slots: List<PlannedSlot>): SessionSummary {
        val at = time(day)
        val id = day + 1L
        val records = slots.flatMap { slot ->
            List(slot.plannedSets) { index ->
                SetRecord(day * 100L + slot.order * 10 + index, SetPosition(id, slot.order, false, index, null),
                    slot.exercise.id, slot.equipmentId, slot.exercise.loadType,
                    if (slot.exercise.equipmentType == ASSISTED_STATION) -20000 else if (slot.exercise.speed) 20000 else 5000, listOf(12), SetRating.OK, 2,
                    SetStatus.DONE, at)
            }
        }
        return SessionSummary(id, SessionType.LOWER_A, full, SessionStatus.COMPLETED, at, at, records.size,
            records, emptyList(), plannedSlots = slots)
    }

    @Test fun reducedWorkingLoadCannotReboundWithinVisit() {
        for (id in listOf("machine_chest_press", "assisted_pull_up")) {
            val ex = catalog.getValue(id)
            val slot = engine().select(full, listOf(DayPick(requireNotNull(ex.muscle), listOf(id))))!!.slots.single()
            val gear = fullGym.single { it.id == slot.equipmentId }
            val start = if (id == "assisted_pull_up") -20000 else 50000
            val last = session(0, listOf(slot))
            val history = listOf(last.copy(records = last.records.map { it.copy(loadGrams = start) }))
            for (cause in listOf("absence","pain","deload")) for (rating in SetRating.entries) {
                val day = if (cause == "absence") 30 else 2
                val active = mutableListOf<SetRecord>()
                fun load() = progressionTarget(slot, active.size, null, history, gear, time(day), true,
                    pain = PainState(PainStatus.RETURNING).takeIf { cause == "pain" },
                    deload = DeloadCause.TRAINING_WEEKS.takeIf { cause == "deload" }, activeRecords = active)!!.loadGrams!!
                val limit = load()
                assertTrue(limit < start)
                val work = session(day, listOf(slot)).records
                for (manual in listOf(limit, limit - 5000, start)) {
                    active.clear()
                    active += work[0].copy(loadGrams = manual, rating = rating)
                    assertTrue("$id $cause $rating second", load() <= minOf(limit, manual))
                    active += work[1].copy(loadGrams = start, rating = SetRating.EASY)
                    assertTrue("$id $cause $rating third", load() <= minOf(limit, manual))
                }
            }
        }
    }

    @Test fun laterReductionAlsoCapsTheRemainingWork() {
        val slot = engine().select(full, listOf(DayPick(BodyMuscle.CHEST, listOf("machine_chest_press"))))!!.slots.single()
        val gear = fullGym.single { it.id == slot.equipmentId }
        val prior = session(0, listOf(slot))
        val history = listOf(prior.copy(records = prior.records.map {
            it.copy(loadGrams = if (it.position.setIndex == 1) 30000 else 50000)
        }))
        val work = session(2, listOf(slot)).records.map { it.copy(loadGrams = 40000) }
        for (returning in listOf(true, false)) {
            fun load(index: Int) = progressionTarget(slot, index, null, history, gear, time(2), true,
                pain = PainState(PainStatus.RETURNING).takeIf { returning },
                deload = DeloadCause.TRAINING_WEEKS.takeUnless { returning },
                activeRecords = work.take(index))!!.loadGrams!!
            assertTrue(load(1) < load(0))
            assertTrue("a manually heavier second set cannot cancel its reduction", load(2) <= load(1))
            val recorded = work[0].copy(suggestedLoadGrams = 20000, reasonCode = ReasonCode.ABSENCE_RETURN)
            val changedHistory = progressionTarget(slot, 1, null, history, gear, time(2), true,
                activeRecords = listOf(recorded))
            assertTrue("new history cannot cancel a saved limit", changedHistory!!.loadGrams!! <= 20000)
        }
    }

    @Test fun openVisitAbsenceUsesLastComparableWork() {
        for ((id, expected) in listOf("assisted_pull_up" to -40000, "machine_chest_press" to 15000)) {
            val slot = engine().select(full, listOf(DayPick(requireNotNull(catalog.getValue(id).muscle), listOf(id))))!!.slots.single()
            val gear = fullGym.single { it.id == slot.equipmentId }
            val first = session(0, listOf(slot)).records.first()
            val warm = first.copy(position = first.position.copy(isWarmup = true), loggedAt = time(30))
            fun target(records: List<SetRecord>, history: List<SessionSummary> = emptyList()) =
                progressionTarget(slot, 1, null, history, gear, time(30), true, activeRecords = records)!!
            val resumed = target(listOf(first, warm))
            assertEquals(id, ReasonCode.ABSENCE_RETURN, resumed.reason.code)
            assertEquals(id, expected, resumed.loadGrams)
            val recent = first.copy(loggedAt = time(29), loadGrams = expected)
            val next = target(listOf(first, recent), listOf(session(-10, listOf(slot))))
            assertNotEquals(ReasonCode.ABSENCE_RETURN, next.reason.code)
            assertEquals(id, expected, next.loadGrams)
        }
    }

    @Test fun lateFinishDoesNotResetAbsence() {
        for (id in listOf("assisted_pull_up", "machine_chest_press")) {
            val pick = DayPick(requireNotNull(catalog.getValue(id).muscle), listOf(id))
            val slot = engine().select(full, listOf(pick))!!.slots.single()
            val gear = fullGym.single { it.id == slot.equipmentId }
            val past = listOf(session(0, listOf(slot)), session(2, listOf(slot)))
            val late = past.take(1) + past.last().copy(endedAt = time(30))
            fun target(history: List<SessionSummary>) =
                progressionTarget(slot, 0, null, history, gear, time(32), true)!!
            assertEquals(id, target(past), target(late))
            assertEquals(ReasonCode.ABSENCE_RETURN, target(late).reason.code)
            assertEquals(30, engine(history = late, at = time(32)).daysSinceSession)
        }
    }

    @Test fun calendarRecoveryAndLastComparableUseOnlyClosedActualWork() {
        val slot = engine().select(full, listOf(DayPick(BodyMuscle.CHEST, listOf("dumbbell_bench_press"))))!!.slots.single()
        val original = session(0, listOf(slot))
        val record = original.records.first()
        val last = origin.plusSeconds(3600)
        val incomplete = original.copy(status = SessionStatus.INCOMPLETE, records = listOf(record,
            record.copy(position = record.position.copy(isWarmup = true)), record.copy(status = SetStatus.SKIPPED_PAIN)))
        val one = engine(history = listOf(incomplete, original.copy(status = SessionStatus.ACTIVE)), at = last)
        val chest = one.statuses.single { it.muscle == BodyMuscle.CHEST }
        assertEquals(2, chest.weekHalfSets)
        assertTrue(chest.ready)
        assertEquals(1, one.statuses.first().weekHalfSets)
        assertEquals("high_to_low_cable_fly", chest.exerciseIds.first()) // Lower chest has no work yet.
        assertEquals("machine_chest_press", chest.exerciseIds.first { MusclePart.CHEST_MID in catalog.getValue(it).parts })
        assertEquals(listOf("2026-01-03"), one.trainedDays)
        assertTrue(engine(history = listOf(original.copy(records = listOf(record.copy(status = SetStatus.SKIPPED_PAIN))))).trainedDays.isEmpty())
        val future = engine(history = listOf(incomplete), at = time(-1))
        assertEquals(0, future.daysSinceSession)
        assertEquals(listOf("2026-01-02"), future.trainedDays)
        val tomorrow = engine(history = listOf(incomplete, incomplete), at = origin.plusSeconds(9 * 3600L))
        assertEquals(1, tomorrow.daysSinceSession)
        assertEquals(1, tomorrow.daysInRow)
        assertEquals(listOf("2026-01-03"), tomorrow.trainedDays)
        val west = MuscleDay(data.exercises, data.healthRules, base, listOf(incomplete), emptyMap(),
            origin.plusSeconds(9 * 3600L), ZoneId.of("America/Los_Angeles"))
        assertEquals(0, west.daysSinceSession)
        assertEquals(0, west.daysInRow)
        val helped = engine(history = listOf(original, original.copy(id = 9)))
        assertEquals(1, helped.statuses.single { it.muscle == BodyMuscle.FRONT_DELT }.readyInDays)
        assertEquals(1, helped.trainedDays.size)

        assertEquals(1, tomorrow.statuses.single { it.muscle == BodyMuscle.CHEST }.readyInDays)
        assertFalse(tomorrow.select(full, null)!!.muscles.any { it.muscle == BodyMuscle.CHEST })
        val manual = tomorrow.select(full, listOf(DayPick(BodyMuscle.CHEST, listOf(record.exerciseId))))!!
        assertEquals(5000, manual.muscles.single().suggestions.single { it.exerciseId == record.exerciseId }.lastLoadGrams)
        assertEquals(0, engine(history = listOf(original), at = time(7)).statuses.sumOf { it.weekHalfSets })
        assertNull(engine(history = listOf(original.copy(records = emptyList()))).daysSinceSession)
    }

    @Test fun assistanceOnlyDecreasesAfterTwoDistinctSuccessfulDays() {
        val gear = fullGym.single { it.type == ASSISTED_STATION }
        for (ex in catalog.values.filter { it.equipmentType == ASSISTED_STATION }.also { assertEquals(2, it.size) }) {
            val picks = listOf(DayPick(requireNotNull(ex.muscle), listOf(ex.id)))
            val selected = engine().select(full, picks)
            // Preserve progression coverage for historical dips, even though web picks now reject them.
            val slot = if (ex.id == "assisted_dip") {
                assertNull(selected)
                PlannedSlot(0, ex, gear.id, 3, null, 120, null, Reason(ReasonCode.PLANNED), ex.muscle)
            } else requireNotNull(selected).slots.single()
            fun attempt(day: Int, load: Int = -20000, rating: SetRating = SetRating.OK): SessionSummary {
                val done = session(day, listOf(slot))
                return done.copy(plannedSlots = listOf(slot), records = done.records.map { it.copy(loadGrams = load, rating = rating) })
            }
            val history = listOf(attempt(0), attempt(2))
            val cycle = DeloadCause.TRAINING_WEEKS
            fun target(past: List<SessionSummary> = history, day: Int = 4, pain: PainState? = null,
                deload: DeloadCause? = null, active: List<SetRecord> = emptyList()) =
                progressionTarget(slot, active.size, null, past, gear, time(day), true, pain, deload,
                    activeRecords = active, zone = zone)?.loadGrams
            assertEquals(-15000, target())
            assertEquals(0, target(listOf(attempt(0, -5000), attempt(2, -5000))))
            assertEquals(0, target(listOf(attempt(0, 0), attempt(2, 0))))
            assertEquals(-20000, target(day = 2))
            val midnightUtc = Instant.parse("2026-01-06T00:10:00Z")
            val late = midnightUtc.minusSeconds(1200)
            val localRepeat = listOf(attempt(0), attempt(2).let { session ->
                session.copy(endedAt = late, records = session.records.map { it.copy(loggedAt = late) })
            })
            assertEquals(-20000, progressionTarget(slot, 0, null, localRepeat, gear, midnightUtc, true, zone = zone)?.loadGrams)
            assertEquals(-15000, progressionTarget(slot, 0, null, localRepeat, gear, midnightUtc, true, zone = ZoneId.of("UTC"))?.loadGrams)
            assertEquals(-20000, target(listOf(attempt(2), attempt(2).copy(id = 99))))
            assertEquals(-20000, target(active = attempt(4).records.take(1)))
            assertEquals(-25000, target(listOf(attempt(2, rating = SetRating.HARD))))
            assertEquals(-35000, target(active = attempt(4, -30000, SetRating.HARD).records.take(1)))
            assertEquals(-30000, target(pain = PainState(PainStatus.RETURNING)))
            assertNull(target(pain = PainState(PainStatus.NEEDS_CHECK)))
            assertNull(target(pain = PainState(PainStatus.SUSPENDED)))
            assertEquals(-30000, target(deload = cycle))
            assertEquals(-30000, target(day = 16))
            assertEquals(-40000, target(day = 30))
            assertEquals(-50000, target(day = 58))
            val afterCycle = history + attempt(3, -40000).copy(deload = cycle)
            assertEquals(-40000, target(afterCycle))
            assertEquals(-50000, target(afterCycle, day = 17))
            assertEquals(-25000, target(listOf(attempt(2, -20001))))
            assertEquals(gear.minGrams, target(listOf(attempt(2, gear.minGrams)), deload = cycle))
            for (g in gear.minGrams..0 step 137) assertTrue(roundDown(gear, g.toLong())!! <= g)
            val series = LiftSeries(ex.id, gear.id, ex.loadType)
            fun best(load: Int, attempts: List<SessionSummary>): Int? {
                val goal = Goal(GoalDirection.GAIN, null, null, null, null, mapOf(ex.id to Span(-40000, load)), origin)
                return goalReport(goal, emptyList(), attempts, listOf(series), time(5), zone, true).lifts.single().current
            }
            val mixed = listOf(attempt(0, 0), attempt(1, -15000), attempt(2, -30000))
            assertEquals(0, best(0, mixed))
            assertNull(best(0, history))
            assertEquals(-15000, best(-10000, mixed))
            val again = engine(history = history, at = time(4)).select(full, picks)
            if (ex.careful != null) assertNull(again) else assertEquals(-20000, requireNotNull(again)
                .muscles.single().suggestions.single { it.exerciseId == ex.id }.lastLoadGrams)
        }
    }

    private fun resting(slot: PlannedSlot, day: Int = 0, index: Int = 0, next: PlannedSlot = slot): ActiveSession {
        val record = session(day, listOf(slot)).records[index]
        val at = record.loggedAt
        val preview = SessionPreview(SessionType.UPPER_A, full, listOf(slot, next).distinct(), emptyList(), emptyList(), 55..70)
        return ActiveSession(record.position.sessionId, at, preview, record.position.copy(slotOrder = next.order),
            null, listOf(record), emptyList(), emptyList(), null, false,
            timer = TimerState.Running(TimerKind.REST, at.plusSeconds(slot.restSeconds.toLong()), at))
    }

    @Test fun postureChecksBothNeighboursTimeAndPerVisitBudgets() {
        val policy = Extras(data.moves, data.healthRules, base, emptyList(), emptyList(), emptySet(), origin, zone)
        val arm = engine().select(full, listOf(DayPick(BodyMuscle.TRICEPS, listOf("rope_triceps_pushdown"))))!!.slots.single()
        val eligible = arm.copy(order = 2, restSeconds = 60)
        val active = resting(eligible)
        fun rest(a: ActiveSession) = policy.rest(a, emptyList(), catalog)
        assertNull(rest(resting(arm)))
        assertNull(rest(resting(arm.copy(order = 1))))
        assertNull(rest(resting(eligible.copy(restSeconds = 59))))
        assertNull(rest(active.copy(position = null)))
        assertNull(rest(active.copy(records = listOf(active.records.single().let { it.copy(position = it.position.copy(isWarmup = true)) }))))
        val late = Extras(data.moves, data.healthRules, base, emptyList(), emptyList(), emptySet(), origin.plusSeconds(40), zone)
        assertNull(late.rest(active, emptyList(), catalog))
        val underway = requireNotNull(rest(active))
        assertNull(late.rest(active, listOf(underway), catalog))
        assertEquals(underway, late.rest(active, listOf(underway), catalog, completing = true))
        assertNull(late.rest(active, emptyList(), catalog, completing = true))
        val relogged = active.copy(records = listOf(active.records.single().copy(id = 999)))
        assertNull(late.rest(relogged, listOf(underway), catalog, completing = true))
        val over = Extras(data.moves, data.healthRules, base, emptyList(), emptyList(), emptySet(),
            (active.timer as TimerState.Running).endsAt, zone)
        assertNull(over.rest(active, listOf(underway), catalog, completing = true))
        val expired = Extras(data.moves, data.healthRules, base, emptyList(), emptyList(), emptySet(), origin.plusSeconds(56), zone)
        assertNull(expired.rest(active, listOf(underway), catalog))
        val done = mutableListOf<Extra>()
        for (order in 2..6) for (index in 0..2) {
            val visit = resting(arm.copy(order = order), index = index)
            val block = policy.rest(visit, done, catalog) ?: continue
            done += block.copy(state = ExtraState.DONE)
            assertNull(policy.rest(visit, done, catalog))
        }
        assertEquals(6, done.size)
        assertTrue(done.groupingBy { it.moveId }.eachCount().values.all { it == 2 })
        for (move in data.moves.filter { it.kind == ExtraKind.POSTURE || it.id == "post_chest_stretch" }) {
            val only = Extras(listOf(move), data.healthRules, base, emptyList(), emptyList(), emptySet(), origin, zone)
            val id = if (move.id == "chin_tuck") "cable_shrug" else "machine_chest_press"
            val conflict = arm.copy(order = 3, exercise = catalog.getValue(id))
            assertNull(only.rest(resting(eligible, next = conflict), emptyList(), catalog))
            assertNull(only.rest(resting(conflict, next = eligible), emptyList(), catalog))
        }
    }

    @Test fun homeLevelsRequireTwoSeparateEasyDays() {
        val moves = data.moves.filter { it.id == "plank" }
        fun plank(vararg easy: Int) = Extras(moves, data.healthRules, base, emptyList(), easy.map {
            ExtraResult(Extra("old-$it", ExtraKind.HOME, "plank", 2, state = ExtraState.DONE), true, time(it))
        }, emptySet(), origin, zone).home()!!.moves.single()
        assertEquals(1, plank(-1,-1).step)
        assertEquals(2, plank(-1,-2).step)
        assertEquals(3, plank(-1,-2,-3,-4).step)
        assertEquals(40, plank(-1,-2,-3,-4).seconds)
    }

    @Test fun everyExtraRespectsAllLimitsPainAndEquipmentEvenOnReload() {
        assertEquals(36, data.moves.map { it.id }.distinct().size)
        assertEquals(5, data.moves.count { it.kind == ExtraKind.BALANCE })
        assertTrue(BioTag.AXIAL in data.moves.single { it.id == "side_neck_stretch" }.tags)
        val unknown = base.copy(screening = base.screening.copy(answers = base.screening.answers.copy(currentPain = HealthAnswer.UNKNOWN),
            specialistAssessmentCurrent = true, limits = listOf(MovementLimits(emptySet(), true, null))))
        val closed = base.copy(screening = HealthScreening(HealthAnswers()))
        for (move in data.moves) {
            val ex = catalog.values.first { move.muscles.isEmpty() || it.muscle in move.muscles }
            val slot = PlannedSlot(0, ex, ex.equipmentType, 3, null, 60, null, Reason(ReasonCode.PLANNED), ex.muscle)
            val plan = SessionPreview(SessionType.UPPER_A, full, listOf(slot), emptyList(), emptyList(), 55..70)
            fun policy(input: PlanInputs) = Extras(listOf(move), data.healthRules, input, emptyList(), emptyList(), emptySet(), origin, zone)
            val saved = policy(base).plan(plan).singleOrNull() ?: Extra(move.id, move.kind, move.id, 2)
            fun check(input: PlanInputs, allowed: Boolean) {
                val policy = policy(input)
                val expected = allowed && move.careful == null &&
                    (move.kind != ExtraKind.HOME || BioTag.FLOOR_CONTACT !in input.screening.limits.flatMap { it.tags })
                assertEquals(move.id, expected, policy.allowed(move))
                if (move.kind == ExtraKind.HOME || move.id in listOf("chin_tuck","wall_slide")) {
                    assertEquals(move.id, expected && BioTag.FLOOR_CONTACT !in input.screening.limits.flatMap { it.tags },
                        policy.home() != null)
                }
                if (move.kind == ExtraKind.POSTURE || move.id == "post_chest_stretch") {
                    val arm = slot.copy(order = 2, exercise = catalog.getValue("rope_triceps_pushdown"))
                    assertEquals(move.id, expected && input.equipment.isNotEmpty(), policy.rest(resting(arm), emptyList(), catalog) != null)
                }
                val gym = expected && move.kind in listOf(ExtraKind.BALANCE, ExtraKind.STRETCH)
                assertEquals(move.id, gym, policy.visible(saved, plan))
                assertEquals(move.id, gym, policy.plan(plan).isNotEmpty())
            }
            for (tag in BioTag.entries) check(limited(setOf(tag)), tag !in move.tags)
            check(unknown, false)
            check(closed, false)
            check(base.copy(equipment = emptyList()), move.equipment.isEmpty())
            for (pain in PainStatus.entries) check(base.copy(pain = mapOf(move.id to PainState(pain))),
                pain !in listOf(PainStatus.SUSPENDED, PainStatus.NEEDS_CHECK))
            if (move.kind == ExtraKind.BALANCE && move.careful == null) {
                for (easy in listOf(true, false)) {
                    val done = ExtraResult(saved.copy(state = ExtraState.DONE), easy, time(-1))
                    val again = Extras(listOf(move), data.healthRules, base, emptyList(), listOf(done), emptySet(), origin, zone)
                    assertEquals(if (easy) 2 else 1, again.plan(plan).single().step)
                }
            }
        }
    }

    private fun rampFor(slot: PlannedSlot) = WarmupPlan(slot, emptyList(), 5,
        listOf(SetTarget(null, 8, null, Reason(ReasonCode.WARMUP))))

    @Test fun stretchAndBalanceDoseCountsBothSidesOnlyForSeparateHolds() {
        val together = setOf("standing_hug_stretch", "seated_back_round", "heel_to_toe_walk")
        val gym = data.moves.filter { it.kind == ExtraKind.STRETCH || it.kind == ExtraKind.BALANCE }
        assertEquals(20, gym.size)
        for (move in gym) {
            val lift = catalog.values.first { move.muscles.isEmpty() || it.muscle in move.muscles }
            val slot = PlannedSlot(0, lift, lift.equipmentType, 3, null, 60, null, Reason(ReasonCode.PLANNED), lift.muscle)
            val preview = SessionPreview(SessionType.UPPER_A, full, listOf(slot), emptyList(), emptyList(), 55..70)
            val policy = Extras(listOf(move), data.healthRules, base, emptyList(), emptyList(), emptySet(), origin, zone)
            if (move.careful != null) {
                assertTrue(policy.plan(preview).isEmpty())
                continue
            }
            val block = policy.plan(preview).single()
            assertEquals(move.id, move.id !in together, block.perSide)
            assertEquals(2, block.sets)
            assertEquals(30, block.seconds)
            val once = preview.estimatedMinutes(listOf(block.copy(perSide = false)))
            val actual = preview.estimatedMinutes(listOf(block))
            val extra = if (move.id in together) 0 else 1
            assertEquals(move.id, once.first + extra, actual.first)
            assertEquals(move.id, once.last + extra, actual.last)
        }
    }

    @Test fun speedUsesEarlierCleanDaysAndOnlyAnAvailableHalfLoad() {
        val eligible = catalog.values.filter { it.speed }
        assertEquals(7, eligible.size)
        for (ex in eligible + catalog.values.filter { it.equipmentType == ASSISTED_STATION }) {
            val slot = PlannedSlot(0, ex, ex.equipmentType, 3, null, 60, null, Reason(ReasonCode.PLANNED), ex.muscle)
            val plan = SessionPreview(SessionType.UPPER_A, full, listOf(slot), emptyList(), emptyList(), 55..70, warmup = rampFor(slot))
            val past = listOf(0, 2).map { day ->
                val old = session(day, listOf(slot))
                old.copy(records = old.records.map { it.copy(loadGrams = if (ex.speed) 35000 else -20000) })
            }
            fun speed(input: PlanInputs = base, history: List<SessionSummary> = past, at: Int = 4,
                previous: List<ExtraResult> = emptyList(), preview: SessionPreview = plan) =
                Extras(data.moves, data.healthRules, input, history, previous, emptySet(), time(at), zone)
                    .plan(preview).singleOrNull { it.kind == ExtraKind.SPEED }
            if (!ex.speed) { assertNull(speed()); continue }
            assertNull(speed(preview = plan.copy(warmup = null)))
            assertNull(speed(preview = plan.copy(warmup = rampFor(slot).copy(ramp = emptyList()))))
            val block = requireNotNull(speed())
            val policy = Extras(data.moves, data.healthRules, base, past, emptyList(), emptySet(), time(4), zone)
            val different = slot.copy(order = 1, exercise = catalog.getValue("rope_triceps_pushdown"))
            val active = resting(slot, 4, next = different).copy(preview = plan.copy(slots = listOf(slot, different)))
            val work = active.records.single()
            val ramp = work.copy(position = work.position.copy(isWarmup = true))
            fun visible(vararg records: SetRecord) = policy.visible(block, active.copy(records = records.toList()), catalog)
            assertFalse(visible())
            assertFalse(visible(ramp.copy(exerciseId = different.exercise.id)))
            assertFalse(visible(ramp)) // Cursor is on another lift.
            val first = active.copy(position = work.position)
            assertFalse(policy.visible(block, first.copy(position = ramp.position, records = listOf(ramp)), catalog))
            assertTrue(policy.visible(block, first.copy(records = listOf(ramp)), catalog))
            assertFalse(policy.visible(block, first.copy(position = work.position.copy(setIndex = 1)), catalog))
            assertFalse(visible(ramp, work))
            assertFalse(visible(ramp, work.copy(status = SetStatus.SKIPPED)))
            assertEquals(15000, block.loadGrams)
            assertEquals(16000, speed(base.copy(equipment = fullGym.map { it.copy(stepGrams = 4000) }))?.loadGrams)
            assertEquals(3, block.sets)
            assertEquals(5, block.reps)
            assertEquals(90, block.restSeconds)
            for (tag in BioTag.entries) assertEquals(tag !in ex.tags && tag != BioTag.HIGH_BRACING,
                speed(limited(setOf(tag))) != null)
            assertNull(speed(base.copy(equipment = fullGym.map { it.copy(minGrams = 20000) })))
            assertNull(speed(history = listOf(past.first(), past.first())))
            assertNull(speed(at = 2))
            assertNull(speed(at = 16))
            assertNull(speed(history = past.map { h -> h.copy(records = h.records.map { it.copy(rating = SetRating.HARD) }) }))
            assertNull(speed(preview = plan.copy(variant = SessionVariant.SHORT)))
            assertNull(speed(preview = plan.copy(deload = DeloadCause.TRAINING_WEEKS)))
            val done = block.copy(state = ExtraState.DONE)
            assertNull(speed(previous = listOf(ExtraResult(done, false, time(3)))))
            assertNull(speed(previous = listOf(ExtraResult(done, false, time(0)), ExtraResult(done, false, time(2)))))
        }
    }

    @Test fun deloadNeedsFourVisitsAndAWeekOnlyOnWeb() {
        val cause = DeloadCause.TRAINING_WEEKS
        val decision = DeloadDecision(DeloadOffer(1, cause), true)
        val history = (1..4).map { session(it, emptyList()).copy(deload = cause) }
        assertEquals(cause, deloadState(history, decision, time(6), zone, true).active)
        assertEquals(cause, deloadState(history.take(3), decision, time(9), zone, true).active)
        assertNull(deloadState(history, decision, time(8), zone, true).active)
        assertNull(deloadState(history, decision, time(6), zone).active)
    }

    @Test fun upperChestPreferenceCannotBypassFiltersOrChangeTheMovementPattern() {
        val upper = BodyMuscle.UPPER_CHEST
        val press = "incline_dumbbell_press"
        val fly = "incline_dumbbell_fly"
        val smith = "smith_incline_press"
        val cable = "low_to_high_cable_fly"
        fun pair(today: MuscleDay) = today.select(full, null, DayFocus.PUSH, capacity = 8)!!.slots
            .filter { it.targetMuscle == upper }.map { it.exercise.id }
        fun painful(vararg ids: String) = base.copy(pain = ids.associateWith { PainState(PainStatus.SUSPENDED) })
        val missing = base.copy(equipment = fullGym.filterNot { it.type == "dumbbell" })
        assertEquals(Careful.SHOULDER_STRETCH, catalog.getValue(fly).careful)
        assertEquals(listOf(press, cable), pair(engine()))
        for (inputs in listOf(missing, painful(press), painful(press, fly))) {
            val today = engine(inputs)
            assertEquals(listOf(smith, cable), pair(today))
            assertFalse(today.statuses[upper.ordinal].exerciseIds.any { it == press || it == fly })
        }
        val closed = engine(base.copy(screening = HealthScreening(HealthAnswers())))
        assertNull(closed.select(full, null))
        assertTrue(closed.statuses[upper.ordinal].exerciseIds.isEmpty())

        // Synthetic eligible isolation to exercise the equipment rule without
        // removing the real fly's hard safety filter. The actual press has no tags.
        val isolation = catalog.getValue(cable).copy(id = "test_isolation", equipmentType = "dumbbell",
            requiredEquipmentTypes = setOf("dumbbell", "bench"), loadType = LoadType.PER_HAND,
            tags = setOf(BioTag.SHOULDER_EXTENSION))
        val exercises = data.exercises.map { if (it.id == press) it.copy(tags = isolation.tags) else it } + isolation
        fun day(inputs: PlanInputs, kept: String) = MuscleDay(exercises, data.healthRules, inputs, emptyList(),
            emptyMap(), origin, zone, mapOf(MusclePart.UPPER_CHEST to kept))
        assertEquals(listOf(smith, isolation.id), pair(day(base, smith)))
        assertEquals(listOf(press, cable), pair(day(base, cable)))
        assertEquals(listOf(press, isolation.id), pair(day(painful(smith), smith)))
        assertEquals(listOf(smith, cable), pair(day(limited(isolation.tags), press)))
    }

    @Test fun shoulderToolsFollowThePlaceAndNeverReopenAnExcludedLift() {
        val front = BodyMuscle.FRONT_DELT
        val side = BodyMuscle.SIDE_DELT
        val press = "seated_dumbbell_shoulder_press"
        val machinePress = "machine_shoulder_press"
        val lateral = "dumbbell_lateral_raise"
        val machineSide = "machine_lateral_raise"
        val cableSide = "cable_lateral_raise"
        val cableFront = "cable_front_raise"
        val dbFront = "dumbbell_front_raise"
        fun without(vararg tools: String) = base.copy(equipment = fullGym.filterNot { it.type in tools })
        fun painful(vararg ids: String) = base.copy(pain = ids.associateWith { PainState(PainStatus.SUSPENDED) })
        fun check(inputs: PlanInputs, expectedFront: String?, expectedSide: String?) {
            val today = engine(inputs)
            val slots = today.select(full, null)!!.slots
            for ((muscle, expected) in listOf(front to expectedFront, side to expectedSide)) {
                val options = today.statuses[muscle.ordinal].exerciseIds.filter { catalog.getValue(it).muscle == muscle }
                assertTrue(options.none { it in inputs.pain || catalog.getValue(it).careful != null })
                if (expected == null) assertTrue(options.isEmpty())
                assertEquals(muscle.name, expected, slots.singleOrNull { it.targetMuscle == muscle }?.exercise?.id)
            }
        }
        check(base, press, lateral)
        check(without("dumbbell"), machinePress, cableSide)
        check(without("cable"), press, lateral)
        check(without("cable", "dumbbell"), machinePress, machineSide)
        check(painful(press), machinePress, lateral)
        check(painful(lateral), press, cableSide)
        check(painful(lateral, cableSide), press, machineSide)
        check(painful(press, machinePress, "plate_loaded_shoulder_press"), cableFront, lateral)
        check(painful(press, machinePress, "plate_loaded_shoulder_press", cableFront), dbFront, lateral)
        check(painful(press, machinePress, "plate_loaded_shoulder_press", cableFront, dbFront,
            lateral, cableSide, machineSide), null, null)
        check(limited(setOf(BioTag.AXIAL)), machinePress, lateral)
        val noPress = limited(setOf(BioTag.OVERHEAD))
        check(noPress, cableFront, lateral)
        check(noPress.copy(equipment = without("cable").equipment), dbFront, lateral)
        val closed = engine(base.copy(screening = HealthScreening(HealthAnswers())))
        assertTrue(closed.statuses[front.ordinal].exerciseIds.isEmpty())
        assertTrue(closed.statuses[side.ordinal].exerciseIds.isEmpty())
    }

    @Test fun upperChestFourWeeksWithMondayFree() {
        for (gym in listOf(oldGym, fullGym, withoutSix)) {
            val inputs = base.copy(equipment = gym)
            val priorPress = if (gym == withoutSix) "plate_incline_chest_press" else "smith_incline_press"
            val history = mutableListOf<SessionSummary>()
            val extras = mutableListOf<ExtraResult>()
            val halfSets = BodyMuscle.entries.associateWith { 0 }.toMutableMap()
            val minutes = mutableListOf<IntRange>()
            val upper = mutableListOf<String>()
            val front = mutableListOf<String>()
            val side = mutableListOf<String>()
            for (day in 0 until 28) {
                if (day % 7 == 2) continue // Saturday origin, Monday off
                val today = engine(inputs, history, time(day))
                val selected = today.select(full, null)!!
                val preview = SessionPreview(SessionType.UPPER_A, full, selected.slots, emptyList(),
                    emptyList(), 0..0, warmup = rampFor(selected.slots.first()))
                val blocks = Extras(data.moves, data.healthRules, inputs, history, extras, emptySet(), time(day), zone).plan(preview)
                val plan = preview.fitVisit(blocks, today.statuses)
                // With identical history and extra blocks, changing the press alone
                // must preserve every other place and the allocation of third sets.
                val kept = MuscleDay(data.exercises, data.healthRules, inputs, history, emptyMap(), time(day), zone,
                    mapOf(MusclePart.UPPER_CHEST to priorPress)).select(full, null)!!.slots
                val control = preview.copy(slots = kept, warmup = rampFor(kept.first())).fitVisit(blocks, today.statuses)
                assertEquals(control.durationMinutes, plan.durationMinutes)
                assertEquals(control.slots.map { it.exercise.id to it.plannedSets }, plan.slots.map {
                    (if (it.exercise.id == "incline_dumbbell_press") priorPress else it.exercise.id) to it.plannedSets
                })
                minutes += plan.durationMinutes
                val week = today.statuses.associate { it.muscle to it.weekHalfSets }.toMutableMap()
                for (slot in plan.slots) {
                    val ex = slot.exercise
                    val direct = requireNotNull(ex.muscle)
                    assertTrue(ex.id, today.statuses[direct.ordinal].ready)
                    assertNull(ex.careful)
                    if (direct == BodyMuscle.UPPER_CHEST) upper += ex.id
                    if (direct == BodyMuscle.FRONT_DELT) front += ex.id
                    if (direct == BodyMuscle.SIDE_DELT) side += ex.id
                    for (m in ex.helpers + direct) {
                        val credit = slot.plannedSets * (if (m == direct) 2 else 1)
                        halfSets[m] = halfSets.getValue(m) + credit
                        week[m] = week.getValue(m) + credit
                        assertTrue("$day $m", week.getValue(m) <= 32)
                    }
                }
                extras += blocks.map { ExtraResult(it.copy(state = ExtraState.DONE), true, time(day)) }
                history += session(day, plan.slots)
                assertTrue(history.filter { it.endedAt > time(day-7) }.sumOf { it.doneWorkSets } <= 110)
            }
            // Four weeks on fe156c6 gave 12 presses and 36 direct sets.
            assertEquals(24, history.size)
            assertEquals(List(12) { "incline_dumbbell_press" }, upper)
            assertEquals(72, halfSets.getValue(BodyMuscle.UPPER_CHEST))
            assertEquals(9, front.size)
            assertEquals(7, front.count { it == "seated_dumbbell_shoulder_press" })
            assertEquals(2, front.count { it == "cable_front_raise" })
            assertEquals(List(12) { "dumbbell_lateral_raise" }, side)
            // Preserve the default gym's lowest weekly coverage in each priority tier.
            fun minWeekly(level: Int) = halfSets.filterKeys { it.defaultLevel == level }.values.min() / (4.0 * 2)
            assertTrue(minWeekly(1) >= 9.0)
            assertTrue(minWeekly(2) >= 6.875)
            assertTrue(minutes.all { it.last <= 69 })
            // 64.1875 minutes per visit in the default gym, before the change.
            assertTrue(minutes.sumOf { it.first + it.last } <= 3081)
        }
    }

    @Test fun defaultPrioritiesForEightWeeks() {
        assertEquals(98, catalog.size)
        assertEquals(79, data.exercises.count { ex -> oldGym.map { it.type }.containsAll(ex.requiredEquipmentTypes) })
        assertEquals(17, fullGym.size - oldGym.size)
        assertEquals(6, fullGym.size - withoutSix.size)
        val cases = buildList {
            for (gym in listOf(oldGym, fullGym, withoutSix)) {
                for (count in 1..7) for (packed in if (count in 3..6) listOf(false, true) else listOf(false)) {
                    val tags = if (count in listOf(3,4,6)) listOf(null) + BioTag.entries else listOf(null)
                    for (tag in tags) {
                        add(Case(gym, List(8) { count }, packed, tag))
                        add(Case(gym, List(8) { count }, packed, tag, compact = true))
                    }
                }
                add(Case(gym, List(8) { 6 }, false, null, compact = true, mondayFree = true))
                for (compact in listOf(false, true)) add(Case(gym, listOf(3,6,2,5,1,4,6,3), false, null, compact))
            }
        }
        // Parallel only on the JVM. JS executes the identical cases in order.
        cases.parallelStream().map { simulate(it) }.forEachOrdered { println(it) }
    }

    private data class Case(val gym: List<Equipment>, val counts: List<Int>, val packed: Boolean, val tag: BioTag?,
        val compact: Boolean = false, val mondayFree: Boolean = false)

    private fun simulate(case: Case): String {
        val (gym, counts, packed, tag, compact, mondayFree) = case
        val sizes = mutableListOf<Int>()
        val durations = mutableListOf<IntRange>()
        val mixed = counts.distinct().size > 1
        val inputs = limited(setOfNotNull(tag)).copy(equipment = gym)
        val types = gym.map { it.type }
        val label = "compact=$compact mondayFree=$mondayFree gym=${gym.size} visits=${if (mixed) 0 else counts.first()} packed=$packed limit=$tag"
        val history = mutableListOf<SessionSummary>()
        val extras = mutableListOf<ExtraResult>()
        val permitted = data.exercises.filter { it.careful == null && types.containsAll(it.requiredEquipmentTypes) && (tag == null || tag !in it.tags) }
        val trainable = permitted.flatMap { it.parts }.toSet()
        val totals = mutableListOf<Map<BodyMuscle, Int>>()
        val work = trainable.associateWith { mutableListOf<Int>() }
        val visits = mutableListOf<Int>()
        val typesPerWeek = mutableListOf<List<DayFocus>>()
        var missingPostureLift = 0
        var missingNeck = 0
        var missingBack = 0
        val knees = mutableListOf<Int>()
        val speed = mutableSetOf<Int>()
        val example = mutableListOf<String>()
        val goals = mutableListOf<String>()
        val home = Extras(data.moves, data.healthRules, inputs, history, extras, emptySet(), origin, zone).home()
        if (tag == null) {
            assertEquals(6, home!!.moves.size)
            assertTrue(home.moves.all { it.kind == ExtraKind.HOME && it.loadGrams == null })
            example += "home=" + home.moves.joinToString { it.moveId }
        }
        var minPriority = Int.MAX_VALUE
        var priorityMisses = 0
        var tested = 0
        var empty = 0
        var stretches = 0
        for ((week, count) in counts.withIndex()) {
            if (mixed && week in listOf(2, 5)) repeat(if (week == 2) 10 else 21) { totals.add(emptyMap()) }
            val start = totals.size
            val kinds = mutableListOf<DayFocus>()
            val days = if (mondayFree) (0..6).filter { it != 2 } else (0 until count).map { if (packed) it else if (count == 3) it * 2 else (it * 7.0 / count).roundToInt() }
            repeat(7) { weekday ->
                val d = totals.size
                val tally = BodyMuscle.entries.associateWith { 0 }.toMutableMap()
                totals.add(tally)
                if (weekday !in days) return@repeat
                val today = engine(inputs, history, time(d))
                // Keep the original high-volume simulation as a separate stress
                // test with all its target and rolling-window assertions.
                val selection = if (compact) today.select(full, null)!! else
                    today.select(full, null, capacity = if (today.daysInRow >= 3) 5 else 8)!!
                val preview = SessionPreview(SessionType.UPPER_A, full, selection.slots, emptyList(), emptyList(), 55..70,
                    warmup = selection.slots.firstOrNull()?.let(::rampFor))
                val policy = Extras(data.moves, data.healthRules, inputs, history, extras, emptySet(), time(d), zone)
                val blocks = policy.plan(preview)
                val fitted = if (compact) preview.fitVisit(blocks, today.statuses) else preview
                val plan = selection.copy(slots = fitted.slots)
                if (compact) {
                    sizes += plan.slots.size
                    durations += fitted.durationMinutes
                    assertTrue(label, plan.slots.size <= 5 && fitted.durationMinutes.last <= 70)
                    assertTrue(label, fitted.durationMinutes.first + fitted.durationMinutes.last <= 130)
                    assertEquals(today.daysInRow >= 6, plan.advice == DayAdvice.REST_ADVISED)
                    assertFalse(plan.advice == DayAdvice.SMALLER_DAY)
                }
                checkOrder(plan)
                for ((i, slot) in plan.slots.withIndex()) {
                    val ex = slot.exercise
                    if (ex.muscle == BodyMuscle.UPPER_BACK) assertTrue(ex.id, ex.compound && "row" in ex.id)
                    if ("fly" in ex.id && i != 1)
                        assertTrue(ex.id, ex.id == "high_to_low_cable_fly" &&
                            plan.slots.take(i).any { it.exercise.muscle == BodyMuscle.UPPER_CHEST && it.exercise.compound })
                }
                // Independently check the entire eligible pool, including lifts the planner omitted.
                val leaders = when (plan.focus) {
                    DayFocus.FULL_UPPER -> setOf(BodyMuscle.UPPER_CHEST, BodyMuscle.LATS, BodyMuscle.UPPER_BACK, BodyMuscle.FRONT_DELT)
                    DayFocus.PULL -> setOf(BodyMuscle.LATS, BodyMuscle.UPPER_BACK)
                    DayFocus.PUSH, DayFocus.SHOULDERS_ARMS -> setOf(BodyMuscle.UPPER_CHEST, BodyMuscle.CHEST, BodyMuscle.FRONT_DELT)
                    else -> emptySet()
                }
                val first = plan.slots.firstOrNull()?.exercise
                if (first != null && !first.compound) {
                    val allowed = permitted.firstOrNull { ex ->
                        ex.compound && ex.muscle in leaders &&
                            today.statuses.single { it.muscle == ex.muscle }.let { it.ready && it.weekHalfSets + 6 <= 32 } &&
                            ex.helpers.all { h -> today.statuses.single { it.muscle == h }.weekHalfSets + 3 <= 32 }
                    }
                    assertNull("$label day $d ${plan.focus} starts ${first.id} despite ${allowed?.id}", allowed)
                }
                kinds += plan.focus
                if (plan.focus in listOf(DayFocus.PULL, DayFocus.SHOULDERS_ARMS) &&
                    plan.slots.none { it.exercise.id in setOf("face_pull", "incline_bench_y_raise", "cable_external_rotation") })
                    missingPostureLift++
                val knee = plan.focus == DayFocus.KNEE_AND_BACK
                val limit = when { today.daysInRow >= 6 && !knee -> 3; today.daysInRow >= 3 -> 5; else -> 8 }
                assertTrue(label, plan.slots.size <= limit)
                if (knee) {
                    assertTrue(label, plan.slots.count { it.exercise.muscle in legs } >= 2)
                    assertTrue(label, limit > 3)
                    if (count <= 2 && !mixed) assertFalse(label, visits.lastOrNull() in knees)
                    if (tag == null) assertTrue("$label day $d", plan.slots.size >= 5)
                    knees += d
                }
                visits += d
                for (s in plan.muscles.flatMap { it.suggestions }) assertTrue(catalog.getValue(s.exerciseId) in permitted)
                for (slot in plan.slots) {
                    val ex = slot.exercise
                    assertTrue(label, permitted.any { it.id == ex.id })
                    if (compact) assertTrue(slot.plannedSets in 2..3) else assertEquals(3, slot.plannedSets)
                    val m = requireNotNull(ex.muscle)
                    assertTrue(label, today.statuses.single { it.muscle == m }.ready)
                    assertFalse(label, m == BodyMuscle.GLUTES)
                    assertTrue("$label ${ex.id}", knee || m !in legs)
                    tally[m] = tally.getValue(m) + slot.plannedSets * 2
                    for (h in ex.helpers) tally[h] = tally.getValue(h) + slot.plannedSets
                    for (part in ex.parts) work.getValue(part).add(d)
                }
                val recent = totals.takeLast(7)
                for (m in BodyMuscle.entries) assertTrue("$label $m over cap", recent.sumOf { it[m] ?: 0 } <= 32)
                assertTrue(label, history.filter { it.endedAt > time(d-7) }.sumOf { it.doneWorkSets } + plan.slots.size * 3 <= 110)
                if (plan.slots.isEmpty()) {
                    if (today.statuses.any { it.level > 0 && it.ready && it.blocked == null && it.weekHalfSets < it.targetHalfSets }) {
                        empty++
                    }
                    return@repeat
                }
                assertTrue(blocks.none { it.kind == ExtraKind.HOME || it.moveId == "single_leg_reach" })
                val posture = mutableListOf<Extra>()
                for (slot in plan.slots.drop(2)) for (index in 0 until slot.plannedSets) {
                    val next = if (index + 1 == slot.plannedSets) plan.slots.getOrNull(slot.order + 1) ?: continue else slot
                    val block = policy.rest(resting(slot, d, index, next), posture, catalog) ?: continue
                    assertTrue(slot.order >= 2 && block.kind == ExtraKind.POSTURE)
                    assertFalse(tag in data.moves.single { it.id == block.moveId }.tags)
                    posture += block.copy(state = ExtraState.DONE)
                }
                assertTrue(posture.map { it.moveId }.distinct().size <= 3)
                assertTrue(posture.groupingBy { it.moveId }.eachCount().values.all { it <= 2 })
                if (tag != BioTag.AXIAL && posture.none { it.moveId == "chin_tuck" }) missingNeck++
                if (posture.none { it.moveId in setOf("scapular_squeeze", "wall_slide", "seated_thoracic_extension") }) missingBack++
                extras += posture.map { ExtraResult(it, false, time(d)) }
                assertTrue(label, blocks.any { it.kind == ExtraKind.BALANCE })
                if (blocks.any { it.kind == ExtraKind.SPEED }) {
                    assertFalse(label, d - 1 in speed)
                    speed += d
                    assertTrue(label, speed.count { it > d-7 } <= 2)
                }
                val stretch = blocks.filter { it.kind == ExtraKind.STRETCH }.map { block -> data.moves.single { it.id == block.moveId } }
                val trained = plan.slots.map { it.exercise.muscle }.toSet()
                stretches += trained.count { m -> stretch.none { m in it.muscles } &&
                    data.moves.any { it.kind == ExtraKind.STRETCH && m in it.muscles && tag !in it.tags } }
                extras += blocks.map { ExtraResult(it.copy(state = ExtraState.DONE), true, time(d)) }
                if (week == 3 && gym == withoutSix && count in listOf(4, 6)) example += "day=$d ${plan.focus} " + plan.slots.joinToString { "${it.targetMuscle}/${it.exercise.parts}/${it.exercise.id}" } +
                    " extras=" + blocks.joinToString { it.moveId } + " posture=" + posture.joinToString { it.moveId }
                history += session(d, plan.slots)
            }
            typesPerWeek += kinds
            if (count == 4 && !mixed) assertEquals(label, 1, kinds.count { it == DayFocus.KNEE_AND_BACK })
            if (week >= 2 && count >= 3) for (m in BodyMuscle.entries.filter { it.defaultLevel == 1 && it in permitted.map { it.muscle } }) {
                val weekSets = totals.drop(start).sumOf { it[m] ?: 0 }
                tested++
                if (weekSets < 18) priorityMisses++
                minPriority = minOf(minPriority, weekSets)
            }
        }
        fun levels(skip: Int, blocked: Boolean): List<Double> = (1..4).map { level ->
            BodyMuscle.entries.filter { it !in legs && it.defaultLevel == level && (blocked || trainable.any { p -> p.parent == it }) }
                .map { m -> totals.drop(skip*7).sumOf { it[m] ?: 0 } / (2.0 * (8-skip)) }.average()
        }
        val inversion = listOf(0,2).flatMap { skip -> listOf(false,true).map { levels(skip,it) } }
            .maxOf { it.zipWithNext().maxOf { (x,y) -> y-x } }.coerceAtLeast(0.0)
        val gaps = work.mapValues { (_,days) -> ((listOf(days.lastOrNull { it < 14 } ?: 13) +
            days.filter { it >= 14 } + totals.size).zipWithNext().maxOf { it.second-it.first }) }
        val visitsPerWeek = counts.first()
        val consecutive = packed || visitsPerWeek == 7
        val priority = BodyMuscle.entries.filter { it.defaultLevel == 1 }
        val average = priority.associateWith { m -> totals.drop(14).sumOf { it[m] ?: 0 } / 12.0 }
        val rolling = priority.associateWith { m ->
            (14..totals.size-14).minOf { start -> (start until start+14).sumOf { totals[it][m] ?: 0 } } / 4.0
        }
        if (compact) {
            assertEquals(label, 0, empty)
            if (!mixed && tag == null && visitsPerWeek <= 3) for (m in priority)
                assertTrue("$label $m", average.getValue(m) > 0.0)
            val byLevel = (1..4).map { level ->
                BodyMuscle.entries.filter { it.defaultLevel == level }.map { m ->
                    totals.sumOf { it[m] ?: 0 } / 16.0
                }.average()
            }
            val waits = work.filterKeys { it.parent.defaultLevel > 0 }.mapValues { (_, days) ->
                (listOf(0) + days + totals.size).zipWithNext().maxOf { it.second - it.first }
            }
            val wait = waits.maxBy { it.value }
            val important = BodyMuscle.entries.filter { it.defaultLevel in 1..2 }
            val perMuscle = important.associateWith { m -> totals.drop(14).sumOf { it[m] ?: 0 } / 12.0 }
            val overall = important.associateWith { m -> totals.sumOf { it[m] ?: 0 } / 16.0 }
            val longest = waits.filterKeys { it.parent in important }.maxBy { it.value }
            if (!mixed && tag == null && visitsPerWeek in 3..6) {
                assertTrue("$label $byLevel", byLevel.zipWithNext().all { (higher, lower) -> higher >= lower })
                if (visitsPerWeek >= 4) assertTrue("$label $longest", longest.value <= 14)
                if (visitsPerWeek >= 5) assertTrue("$label $average", average.values.min() >= 8.5)
            }
            if (!mixed && tag == null && visitsPerWeek == 6) {
                // Use unrounded effective sets per muscle, both with and without
                // the opening fortnight. No averaging across strong and weak muscles.
                for (m in important) {
                    val goal = if (m.defaultLevel == 1) 8.5 else 6.0
                    assertTrue("$label $m $perMuscle", perMuscle.getValue(m) >= goal)
                    assertTrue("$label $m $overall", overall.getValue(m) >= goal)
                }
                assertTrue("$label $rolling", rolling.values.min() >= 8.5)
            }
            return "$label lifts=${sizes.average()} range=${sizes.min()}..${sizes.max()} minutes=${durations.minOf { it.first }}..${durations.maxOf { it.last }} " +
                "mean=${durations.map { it.first + it.last }.average()/2} levels=$byLevel lowest=${average.values.min()*10}% " +
                "rolling=${rolling.values.min()*10}% wait=$wait priorityWait=$longest perMuscle=$perMuscle overall=$overall"
        }
        val late = gaps.filter { (p,v) ->
            when (p.parent.defaultLevel) {
                0 -> false
                4 -> !consecutive && v > if (visitsPerWeek == 3) 35 else 28
                else -> v > when { consecutive -> 21; visitsPerWeek == 3 -> 14; else -> 10 }
            }
        }
        if (!mixed && gym == withoutSix && tag == null && visitsPerWeek >= 3) {
            // Bound the specific conflicts measured with fixed places. No allowance applies
            // to another muscle, another frequency, packed layouts or a safety assertion.
            val target = if (visitsPerWeek == 3) 7.5 else 9.0
            val shortfall = when (visitsPerWeek) {
                3 -> mapOf(BodyMuscle.FRONT_DELT to 0.75, BodyMuscle.SIDE_DELT to 3.0,
                    BodyMuscle.REAR_DELT to 0.75, BodyMuscle.UPPER_CHEST to 3.0)
                5 -> mapOf(BodyMuscle.SIDE_DELT to 2.25, BodyMuscle.REAR_DELT to 1.5)
                else -> emptyMap()
            }
            if (!consecutive) for ((m, v) in rolling) {
                if (v < target) goals += "$m $v < $target"
                assertTrue("$label $m $v < $target", target - v <= (shortfall[m] ?: 0.0))
            }
            val excessDays = when (visitsPerWeek) {
                5 -> mapOf(MusclePart.TRICEPS_LATERAL to 4, MusclePart.TRICEPS_LONG to 4, MusclePart.TRICEPS_MEDIAL to 3,
                    MusclePart.BICEPS to 1, MusclePart.BICEPS_SHORT to 1)
                6 -> mapOf(MusclePart.TRICEPS_LATERAL to 4, MusclePart.TRICEPS_LONG to 2, MusclePart.TRICEPS_MEDIAL to 2,
                    MusclePart.BRACHIALIS to 4, MusclePart.BICEPS_SHORT to 3)
                else -> emptyMap()
            }
            if (late.isNotEmpty()) goals += "gaps $late"
            for ((p, days) in late) assertTrue("$label $p $days days",
                !consecutive && p in excessDays && days <= 10 + excessDays.getValue(p))
        }
        val highest = BodyMuscle.entries.maxBy { m -> totals.sumOf { it[m] ?: 0 } }
        val high = totals.sumOf { it[highest] ?: 0 } / 16.0
        val expected = setOf(DayFocus.PUSH, DayFocus.PULL, DayFocus.SHOULDERS_ARMS, DayFocus.KNEE_AND_BACK)
        val different = typesPerWeek.count { it.size == 4 && it.toSet() != expected }
        val minimum = if (tested == 0) 0.0 else minPriority / 2.0
        assertEquals(label, 0, empty)
        if (!mixed && !packed && tag == null) {
            // FULL_UPPER has no upper abs slot. Its fixed pulls and knee-day back work
            // give level 3 more credit than level 2 on sparse weeks.
            val excess = when (visitsPerWeek) { 1 -> 0.5; 2 -> 1.0; else -> 0.0 }
            assertTrue("$label inversion $inversion", inversion <= excess)
        }
        if (!mixed && !packed && visitsPerWeek in 3..6)
            assertTrue(label, gaps.none { (p,v) -> p.parent in legs && p.parent.defaultLevel in 1..3 && v > 14 })
        assertTrue(label, high <= 16)
        if (!mixed && !packed && visitsPerWeek == 4) {
            assertTrue(label, typesPerWeek.drop(1).all { it.toSet() == expected })
            assertEquals(label, 0, missingPostureLift)
            assertEquals(label, 0, missingNeck + missingBack)
            assertTrue(label, minimum >= 6.0)
        }
        val inactive = work.filterValues { it.none { day -> day >= 14 } }.keys
        return "$label misses=$goals average=$average rolling=$rolling levels=${levels(0,true)} high=$high highest=$highest min=$minimum knees=${knees.size} empty=$empty " +
            "inversion=$inversion stretch=$stretches priority=$priorityMisses/$tested types=$different " +
            "strength=$missingPostureLift neck=$missingNeck back=$missingBack inactive=$inactive late=$late gaps=$gaps" +
            if (!mixed && !packed && gym == withoutSix && tag == null && visitsPerWeek in listOf(4, 6)) "\n" + example.joinToString("\n") else ""
    }

    @Test fun bigMusclesLeadAndHelpersCannotReplaceRows() {
        for (gym in listOf(oldGym, fullGym, withoutSix)) {
            val today = engine(base.copy(equipment = gym))
            for (focus in DayFocus.entries - DayFocus.CUSTOM) {
                val selected = today.select(full, null, focus, capacity = 8)!!
                assertEquals(focus.name, 8, selected.slots.size)
                val lifts = selected.slots.map { it.exercise }
                if (focus != DayFocus.KNEE_AND_BACK) assertTrue(focus.name, lifts.first().compound)
                for (m in listOf(BodyMuscle.UPPER_CHEST, BodyMuscle.LATS, BodyMuscle.UPPER_BACK, BodyMuscle.FRONT_DELT))
                    lifts.firstOrNull { it.muscle == m }?.let { assertTrue(it.id, it.compound) }
                if (focus == DayFocus.PUSH) {
                    assertTrue(lifts.take(2).all { it.muscle == BodyMuscle.UPPER_CHEST })
                    assertNotEquals(lifts[0].id, lifts[1].id)
                }
                if (focus == DayFocus.PULL) {
                    assertEquals(BodyMuscle.UPPER_BACK, lifts[1].muscle)
                    assertTrue(lifts[1].id.contains("row"))
                }
            }
        }
        val lifts = listOf("low_to_high_cable_fly", "straight_arm_pulldown", "incline_bench_y_raise", "cable_front_raise")
        val prior = session(-3, lifts.mapIndexed { index, id ->
            val lift = catalog.getValue(id)
            PlannedSlot(index, lift, lift.equipmentType, 3, null, 75, null, Reason(ReasonCode.PLANNED), lift.muscle)
        })
        for (focus in DayFocus.entries - setOf(DayFocus.CUSTOM, DayFocus.KNEE_AND_BACK)) {
            val plan = engine(history = listOf(prior)).select(full, null, focus)!!
            assertTrue(plan.slots.first().exercise.compound)
        }
    }

    @Test fun seededWebCeilingsUseTheEasiestApplicableSetting() {
        val rng = kotlin.random.Random(11011)
        val steps = listOf(100, 3700, 4000, 5000, 10000)
        val web = StartProfile(null, null, null, base.screening)
        for (id in listOf("lat_pulldown", "assisted_pull_up", "pull_up")) {
            val slot = engine().select(full, listOf(DayPick(BodyMuscle.LATS, listOf(id))))!!.slots.single()
            val station = fullGym.single { it.id == slot.equipmentId }
            val signed = slot.exercise.loadType == LoadType.BODYWEIGHT
            repeat(150) { trial ->
                val step = steps[trial % steps.size]
                val gear = station.copy(stepGrams = step, extraLoadsGrams = emptyList(),
                    minGrams = if (signed) -step * 20 else 0,
                    maxGrams = if (id == "assisted_pull_up") 0 else 120000)
                val grams = when (id) {
                    "assisted_pull_up" -> -rng.nextInt(0, 14) * step
                    "pull_up" -> rng.nextInt(0, 7) * step
                    else -> rng.nextInt(1, 90) * 1000
                }
                val days = listOf(3, 14, 28, 60).random(rng)
                val pain = if (rng.nextBoolean()) PainState(PainStatus.RETURNING, time(-1)) else null
                val cycle = if (rng.nextBoolean()) DeloadCause.TRAINING_WEEKS else null
                val limit = if (signed) -step * rng.nextInt(0, 9) else rng.nextInt(1, 90) * 1000
                val past = session(-days, listOf(slot))
                val history = listOf(past.copy(records = past.records.map { it.copy(loadGrams = grams) }))
                val target = progressionTarget(slot, 0, null, history, gear, origin, rng.nextBoolean(),
                    pain, cycle, start = web, visitCeiling = limit)!!
                val percent = maxOf(if (pain != null || cycle != null) 10 else 0,
                    when (days) { 60 -> 30; 28 -> 20; 14 -> 10; else -> 0 })
                val ceiling = minOf(limit, if (signed) grams - step * (percent / 5) else grams * (100 - percent) / 100)
                val expected = (ceiling / step * step).takeUnless { !signed && it == 0 }
                assertEquals("$id $trial $grams $days $step $limit", expected, target.loadGrams)
                if (percent > 0) assertEquals(ceiling, target.visitLimitGrams)

                // Keep the raw signed limit across heavier entries, corrections and
                // a rewind past the absence boundary. Each set gets a different grid.
                var saved = target.visitLimitGrams ?: limit
                val work = mutableListOf<SetRecord>()
                val today = session(0, listOf(slot))
                for (index in 1 until slot.plannedSets) {
                    val nextStep = steps[(trial + index) % steps.size]
                    val changed = gear.copy(stepGrams = nextStep, minGrams = if (signed) -120000 / nextStep * nextStep else 0)
                    val heavy = if (id == "assisted_pull_up") 0 else saved + nextStep
                    val set = today.records[index-1].copy(loadGrams = heavy, suggestedLoadGrams = expected,
                        reasonCode = target.reason.code)
                    work += set
                    for (edit in listOf(heavy, heavy - 1)) {
                        work[work.lastIndex] = set.copy(loadGrams = edit)
                        val next = progressionTarget(slot, index, null, history, changed, time(-1), true,
                            pain, cycle, activeRecords = work, start = web, visitCeiling = saved)!!
                        val cap = minOf(saved, edit)
                        next.loadGrams?.let { assertTrue("$id $trial $index $it > $cap", it <= cap) }
                        saved = minOf(cap, next.visitLimitGrams ?: cap)
                    }
                }
            }
        }
    }

    @Test fun swapsIncludeOtherSlotsAndTheWholeBodyBudget() {
        fun slot(id: String, n: Int, order: Int = 0): PlannedSlot {
            val lift = catalog.getValue(id)
            return PlannedSlot(order, lift, lift.equipmentType, n, null, 90, null, Reason(ReasonCode.PLANNED), lift.muscle)
        }
        val original = slot("cable_front_raise", 3)
        val press = slot("machine_shoulder_press", 3)
        val arms = slot("rope_triceps_pushdown", 15)
        val today = engine(history = listOf(session(-2, listOf(arms))))
        assertEquals(2, today.fitSwap(listOf(original), press)?.plannedSets)
        assertNull(today.fitSwap(listOf(original, slot("smith_incline_press", 2, 1)), press))

        // Seven muscles with no helper credit, plus one more direct lift.
        val week = listOf("cable_lateral_raise", "rope_triceps_pushdown", "seated_leg_curl",
            "standing_calf_raise", "seated_dumbbell_wrist_curl", "cable_terminal_knee_extension",
            "cable_external_rotation").mapIndexed { i, id -> slot(id, 15, i) }
        fun remaining(n: Int) = engine(history = listOf(session(-3, week + slot("dumbbell_front_raise", n, 7))))
        val raise = slot("dumbbell_front_raise", 3)
        assertEquals(2, remaining(3).fitSwap(listOf(original), raise)?.plannedSets)
        assertNull(remaining(4).fitSwap(listOf(original), raise))
    }

    @Test fun thirdSetFollowsRemainingNeedAfterTwoSets() {
        val today = engine()
        val picks = listOf("smith_incline_press", "machine_lateral_raise", "face_pull",
            "hammer_curl", "standing_cable_crunch").map { id ->
            DayPick(requireNotNull(catalog.getValue(id).muscle), listOf(id))
        }
        val slots = today.select(full, picks)!!.slots
        val preview = SessionPreview(SessionType.UPPER_A, full, slots, emptyList(), emptyList(), 0..0,
            warmup = rampFor(slots.first()))
        val extras = List(5) { Extra("s$it", ExtraKind.STRETCH, "s$it", 2, seconds = 30) } +
            Extra("speed", ExtraKind.SPEED, "speed", 3, reps = 5, perSide = false, restSeconds = 90)
        fun third(rear: Int, side: Int): BodyMuscle? {
            val status = today.statuses.map { s -> s.copy(weekHalfSets = when (s.muscle) {
                BodyMuscle.UPPER_CHEST -> 18
                BodyMuscle.SIDE_DELT -> side
                BodyMuscle.REAR_DELT -> rear
                BodyMuscle.UPPER_ABS -> 6
                else -> 0
            }) }
            val plan = preview.fitVisit(extras, status)
            assertTrue(plan.durationMinutes.last <= 70)
            assertTrue(plan.slots.all { it.plannedSets in 2..3 })
            return plan.slots.single { it.plannedSets == 3 }.exercise.muscle
        }
        assertEquals(BodyMuscle.REAR_DELT, third(12, 14))
        assertEquals(BodyMuscle.SIDE_DELT, third(14, 12))
        assertEquals(BodyMuscle.INNER_ARM, third(16, 16))
    }

    @Test fun estimatesIncludeStrengthRestsRampAndExtraBlocks() {
        val slot = engine().select(full, null)!!.slots.first()
        fun plan(s: PlannedSlot) = SessionPreview(SessionType.UPPER_A, full, listOf(s), emptyList(), emptyList(), 0..0)
        val base = plan(slot).estimatedMinutes(emptyList())
        assertEquals(base.first + 2, plan(slot.copy(restSeconds = slot.restSeconds + 60)).estimatedMinutes(emptyList()).first)
        val speed = Extra("a", ExtraKind.SPEED, "b", 3, reps = 5, restSeconds = 90)
        assertTrue(plan(slot).estimatedMinutes(listOf(speed)).first >= base.first + 3)
        val warm = WarmupPlan(slot, emptyList(), 5, listOf(SetTarget(null, 8, null, Reason(ReasonCode.WARMUP))))
        assertTrue(plan(slot).copy(warmup = warm).estimatedMinutes(emptyList()).first >= base.first + 6)
    }

    @Test fun orderAppliesToManualPicksAndEverySwitch() {
        val today = MuscleDay(data.exercises, data.healthRules, base, emptyList(), mapOf(BodyMuscle.GLUTES to 4), origin, zone)
        for (type in DayFocus.entries - DayFocus.CUSTOM) {
            val chosen = today.select(full, null, type)!!
            assertEquals(type, chosen.focus)
            checkOrder(chosen)
            if (type == DayFocus.PULL || type == DayFocus.SHOULDERS_ARMS)
                assertTrue(chosen.slots.any { it.exercise.id in setOf("face_pull","cable_external_rotation","incline_bench_y_raise") })
        }
        val seed = kotlin.random.Random(20261224)
        repeat(250) {
            val chosen = catalog.values.filter { it.careful == null }.shuffled(seed).distinctBy { it.muscle }
                .take(10).map { DayPick(requireNotNull(it.muscle), listOf(it.id)) }
            val day = today.select(full, chosen)!!
            assertEquals(DayFocus.CUSTOM, day.focus)
            checkOrder(day)
        }
        for (ex in catalog.values.filter { it.careful == null }) {
            val lift = today.select(full, listOf(DayPick(requireNotNull(ex.muscle), listOf(ex.id))))!!.slots.single()
            assertTrue(lift.exercise.repMin >= 8)
            assertEquals(90, lift.restSeconds)
        }
    }

    private fun checkOrder(day: DaySelection) {
        val lifts = day.slots.map { it.exercise }
        val muscles = lifts.map { it.muscle }
        for (i in lifts.indices) {
            val before = muscles.take(i)
            when (muscles[i]) {
                BodyMuscle.FRONT_DELT, BodyMuscle.CHEST, BodyMuscle.UPPER_CHEST -> assertFalse(BodyMuscle.TRICEPS in before)
                BodyMuscle.UPPER_BACK, BodyMuscle.LATS -> assertTrue(before.none { it in listOf(BodyMuscle.INNER_ARM, BodyMuscle.BICEPS, BodyMuscle.FOREARMS) })
                BodyMuscle.LOWER_BACK -> assertEquals(muscles.lastIndex, i)
                else -> Unit
            }
            if (lifts[i].compound) assertFalse(lifts.take(i).any { it.muscle == muscles[i] && !it.compound })
            if (muscles[i] in before) assertEquals(muscles[i], before.last())
        }
        if ("leg_press" in lifts.map { it.id }) assertEquals("leg_press", lifts.first().id)
    }

    @Test fun safeCoverageInSavedGym() {
        val labels = catalog.values.map { it.id to it.careful } + data.moves.map { it.id to it.careful }
        fun checkLabel(reason: Careful, vararg ids: String) {
            assertEquals(ids.toSet(), labels.filter { it.second == reason }.map { it.first }.toSet())
        }
        checkLabel(Careful.LOADED_BACK,
            "barbell_deadlift", "romanian_deadlift", "dumbbell_romanian_deadlift",
            "dumbbell_good_morning", "cable_pull_through", "barbell_back_squat",
            "v_squat", "barbell_shrug", "dumbbell_side_bend",
            "standing_cable_woodchop", "machine_hip_thrust")
        checkLabel(Careful.BAR_OVER_BODY,
            "barbell_bench_press", "incline_barbell_press", "seated_barbell_shoulder_press",
            "bench_dumbbell_skull_crusher", "ez_bar_skull_crusher", "dumbbell_overhead_triceps_extension")
        checkLabel(Careful.KNEE_LOAD,
            "hack_squat", "goblet_squat", "bulgarian_split_squat",
            "dumbbell_step_up")
        checkLabel(Careful.SHOULDER_STRETCH,
            "dip", "assisted_dip", "incline_dumbbell_fly")
        checkLabel(Careful.SLIP_OR_SWING,
            "leg_press_calf_raise", "hanging_leg_raise", "barbell_curl",
            "barbell_reverse_curl", "decline_bench_crunch", "single_leg_reach")
        assertEquals(29, catalog.values.count { it.careful != null })
        val today = engine(base.copy(equipment = withoutSix))
        for (s in today.statuses.filter { it.level in 1..3 }) {
            assertNull(s.muscle.name, s.blocked)
            for (part in s.parts) {
                assertNull(part.part.name, part.blocked)
                assertTrue(part.part.name, s.exerciseIds.any { part.part in catalog.getValue(it).parts })
            }
        }
        for (ex in catalog.values.filter { it.careful != null }) {
            assertFalse(ex.speed)
            val only = MuscleDay(listOf(ex), data.healthRules, base, emptyList(), emptyMap(), origin, zone)
            assertEquals(listOf(ReasonArg.Caution(requireNotNull(ex.careful))),
                only.statuses.single { it.muscle == ex.muscle }.blocked!!.args)
        }
    }

    @Test fun everyPickAndReplacementRechecksAllLimitsEquipmentAndPain() {
        val scenarios = buildList {
            add(base)
            for (tag in BioTag.entries) {
                add(limited(setOf(tag)))
                for (other in BioTag.entries.drop(tag.ordinal + 1)) add(limited(setOf(tag, other)))
            }
            for (gear in base.equipment) add(base.copy(equipment = base.equipment - gear))
            add(base.copy(equipment = emptyList()))
            add(base.copy(bodyweight = false))
            add(base.copy(screening = HealthScreening(HealthAnswers())))
            add(base.copy(screening = HealthScreening(base.screening.answers.copy(currentPain = HealthAnswer.UNKNOWN))))
            // Force each target to draw on helpers, even where two direct lifts usually exist.
            for (target in BodyMuscle.entries) add(base.copy(pain = catalog.filterValues { it.muscle == target }
                .mapValues { PainState(PainStatus.SUSPENDED) }))
            for (status in PainStatus.entries) {
                add(base.copy(pain = catalog.keys.associateWith { PainState(status) }))
                add(base.copy(pain = catalog.keys.filterIndexed { i, _ -> i % 2 == 0 }.associateWith { PainState(status) }))
            }
        }
        // A stale manifest that acquires a floor tag must also become unusable.
        val exercises = data.exercises.map { if (it.id == "face_pull") it.copy(tags = it.tags + BioTag.FLOOR_CONTACT) else it }
        val planner = Planner(exercises, data.healthRules)
        for (inputs in scenarios) {
            val closed = inputs.screening.answers != base.screening.answers
            val forbidden = inputs.screening.limits.flatMap { it.tags } + BioTag.FLOOR_CONTACT
            val gear = inputs.equipment.filter { it.available }.map { it.type }
            val allowed = exercises.filter { ex ->
                !closed && ex.careful == null && ex.tags.none { it in forbidden } && gear.containsAll(ex.requiredEquipmentTypes) &&
                    (inputs.bodyweight || ex.loadType != LoadType.BODYWEIGHT) &&
                    inputs.pain[ex.id]?.status !in listOf(PainStatus.NEEDS_CHECK, PainStatus.SUSPENDED)
            }.map { it.id }.toSet()
            val today = MuscleDay(exercises, data.healthRules, inputs, emptyList(), mapOf(BodyMuscle.GLUTES to 4), origin, zone)
            fun verify(selection: DaySelection) {
                val shown = selection.muscles.flatMap { it.suggestions }.map { it.exerciseId }
                assertEquals(shown.distinct(), shown)
                assertTrue(allowed.containsAll(shown))
                assertTrue(selection.slots.all { it.exercise.id in allowed && planner.canPerform(it, inputs) })
                assertTrue(selection.muscles.flatMap { it.picked }.all { it in shown })
            }
            for (variant in SessionVariant.entries) {
                val plan = today.select(variant, null)
                if (closed) assertNull(plan) else verify(requireNotNull(plan))
            }
            for (s in today.statuses) {
                val direct = exercises.filter { it.muscle == s.muscle }
                val all = direct + exercises.filter { s.muscle in it.helpers }
                val eligible = all.filter { it in direct || direct.count { it.id in allowed } < 2 || it.parts.any { p -> p.parent == s.muscle } }.map { it.id }.filter { it in allowed }
                assertEquals(eligible.toSet(), s.exerciseIds.toSet())
                assertEquals(eligible.isEmpty(), s.blocked != null)
                val original = direct.first()
                val slot = PlannedSlot(0, original, original.equipmentType, 3, null, 60, null,
                    Reason(ReasonCode.PLANNED), s.muscle)
                val stale = SessionPreview(SessionType.UPPER_A, full, listOf(slot), emptyList(), emptyList(), 55..70)
                val options = planner.substitutes(stale, 0, inputs)
                assertEquals(eligible.toSet() - original.id, options.map { it.id }.toSet())
                for (ex in all) {
                    val single = DayPick(s.muscle, listOf(ex.id))
                    val selection = today.select(full, listOf(single))
                    if (ex.id in eligible) verify(requireNotNull(selection)) else assertNull(selection)
                    val pair = listOfNotNull(eligible.firstOrNull { it != ex.id }, ex.id)
                    val two = today.select(SessionVariant.SHORT, listOf(single.copy(exerciseIds = pair)))
                    val parts = pair.map { id -> catalog.getValue(id).parts.filter { it.parent == s.muscle }.toSet() }
                    val secondPress = pair.size == 2 && s.muscle == BodyMuscle.UPPER_CHEST &&
                        pair.all { catalog.getValue(it).muscle == s.muscle } && pair.any { catalog.getValue(it).compound }
                    if (ex.id in eligible && (pair.size == 1 || secondPress || (parts.all { it.isNotEmpty() } && parts.first() != parts.last())))
                        verify(requireNotNull(two)) else assertNull(two)
                    val swap = planner.replacement(stale, 0, ex.id, inputs)
                    assertEquals(ex.id in eligible && ex.id != original.id, swap != null)
                    if (swap != null) assertTrue(planner.canPerform(swap, inputs))
                }
            }
        }
    }
}
