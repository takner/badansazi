package tech.levian.body.data

import java.time.Duration
import java.time.Instant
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
class CatalogPlannerTest {
    // Captured with the released catalog and planner at 2ae90e3. Keep the projection
    // independent of new metadata embedded in the serialized exercise.
    @Test fun releasedSplitGolden() {
        val day = java.time.LocalDate.parse("2026-03-25")
        val schedule = OnboardingAnswer.Schedule(java.time.DayOfWeek.entries.take(4).toSet(), java.time.LocalTime.of(12, 0), true)
        val projection = buildString {
            for (inputs in listOf(base, base.copy(bodyweight = false), base.copy(focus = setOf(Muscle.CHEST, Muscle.BACK))) +
                BioTag.entries.map { base.withLimit(it) } + releasedGear.map { base.copy(equipment = gear - it) }) {
                for (type in splitCycle) {
                    for (variant in SessionVariant.entries) {
                        val plan = planner.preview(type, variant, inputs)!!
                        for (slot in plan.slots) {
                            appendLine(listOf(type, variant, slot.order, slot.exercise.id, slot.equipmentId, slot.plannedSets,
                                slot.restSeconds, slot.clusterPattern, slot.intraClusterSeconds, slot.reason))
                            appendLine(planner.substitutes(plan, slot.order, inputs).map { it.id })
                        }
                        appendLine(plan.removed)
                        appendLine(plan.warmup?.activities)
                        appendLine(plan.warmup?.ramp)
                        appendLine(plan.durationMinutes)
                    }
                    appendLine(missedWeekProgress(day, day.minusDays(12), schedule, listOf(day.minusDays(2)),
                        listOf(SessionType.UPPER_A), type, { _, session ->
                            planner.preview(session, SessionVariant.FULL, inputs)!!.slots.setsByMuscle()
                        }, mapOf(Muscle.CHEST to 2), 4))
                }
            }
        }
        assertEquals("0e176e07c0575a8721446e58e1bf103d17d9d9e4edb407ba625556671ba628f3", sha256().digest(projection.toByteArray()).hex())
    }
    private val data = TrainingData.load(RuntimeEnvironment.getApplication().assets)
    private val planner = Planner(data.exercises, data.healthRules)
    private val answers = HealthAnswers(HealthTag.entries.associateWith { HealthAnswer.NO },
        RedFlag.entries.associateWith { HealthAnswer.NO }, HealthAnswer.NO, HealthAnswer.NO)
    private val gear = (data.exercises.flatMap { it.requiredEquipmentTypes } + listOf("treadmill", "bike"))
        .distinct().map { Equipment("gym-$it", it, it, true, 2500, 0, 100000) }
    private val releasedGear = gear.filter { item ->
        item.type in setOf("treadmill", "bike") || data.exercises.any { !it.dayOnly && item.type in it.requiredEquipmentTypes }
    }
    private val base = PlanInputs(HealthScreening(answers), gear)
    private fun PlanInputs.withLimit(vararg tags: BioTag) = copy(screening = screening.copy(
        limits = listOf(MovementLimits(tags.toSet(), false, null))))
    private fun HealthAnswers.condition(tag: HealthTag, answer: HealthAnswer) =
        copy(conditions = conditions + (tag to answer))

    @Test fun machineMovementsRetainTheirMinimumLimits() {
        fun tagged(tag: BioTag, vararg ids: String) {
            for (id in ids) assertTrue(id, tag in data.exercises.single { it.id == id }.tags)
        }
        tagged(BioTag.AXIAL, "seated_barbell_shoulder_press", "v_squat")
        tagged(BioTag.HIGH_BRACING, "incline_barbell_press", "seated_barbell_shoulder_press", "v_squat",
            "machine_hip_thrust", "decline_bench_crunch")
        tagged(BioTag.OVERHEAD, "plate_loaded_lat_pulldown", "assisted_pull_up",
            "seated_barbell_shoulder_press", "plate_loaded_shoulder_press")
        tagged(BioTag.GRIP, "chest_supported_t_bar_row", "assisted_pull_up", "machine_preacher_curl",
            "ez_bar_preacher_curl", "ez_bar_curl", "ez_bar_skull_crusher", "ez_bar_reverse_curl")
        tagged(BioTag.SHOULDER_EXTENSION, "assisted_dip")
        tagged(BioTag.DEEP_KNEE, "v_squat")
        tagged(BioTag.HIP_HINGE, "machine_hip_thrust", "machine_hip_abduction")
        tagged(BioTag.SPINAL_FLEXION, "decline_bench_crunch")
    }

    @Test fun restoredSlotsUseCurrentTagsAndCurrentHealthEvenForAnOldCluster() {
        val plan = planner.preview(SessionType.UPPER_A, SessionVariant.SHORT, base)!!
        val slot = plan.slots.first()
        val old = slot.copy(exercise = slot.exercise.copy(tags = setOf(BioTag.OVERHEAD)))
        assertTrue(planner.recognizesSlot(plan.type, old))
        assertTrue(planner.canPerform(old, base.withLimit(BioTag.OVERHEAD)))
        assertFalse(planner.canPerform(old, base.withLimit(BioTag.HIGH_BRACING)))
        assertFalse(planner.canPerform(old.copy(exercise = old.exercise.copy(implementCount = 9)), base))
        val legacy = old.copy(clusterPattern = listOf(2, 2, 2), intraClusterSeconds = 20)
        val restored = plan.copy(slots = listOf(legacy))
        assertTrue(planner.canPerform(legacy, base))
        assertNotNull(planner.warmup(restored, base, emptyList()))
        val reviewed = Planner(data.exercises, data.healthRules.copy(reviewStatus = ReviewStatus.REVIEWED))
        val pending = base.copy(screening = HealthScreening(answers.condition(HealthTag.KIDNEY, HealthAnswer.UNKNOWN)))
        assertTrue(reviewed.canPerform(old, pending))
        assertFalse(reviewed.canPerform(legacy, pending))
        assertNull(reviewed.warmup(restored, pending, emptyList()))
    }

    @Test fun newExercisesRespectPeerLimitsInEveryPlanAndSwap() {
        val id = "dumbbell_romanian_deadlift"
        val reviewed = Planner(data.exercises, data.healthRules.copy(reviewStatus = ReviewStatus.REVIEWED))
        for (condition in listOf(HealthTag.HIGH_BP, HealthTag.HERNIA)) {
            val inputs = base.copy(screening = HealthScreening(answers.condition(condition, HealthAnswer.YES)))
            for (type in splitCycle) for (variant in SessionVariant.entries) {
                val plan = reviewed.preview(type, variant, inputs)!!
                for (slot in plan.slots) {
                    assertNotEquals(id, slot.exercise.id)
                    assertFalse(reviewed.substitutes(plan, slot.order, inputs).any { it.id == id })
                    assertNull(reviewed.replacement(plan, slot.order, id, inputs))
                }
            }
        }
        fun tags(name: String) = data.exercises.single { it.id == name }.tags
        assertEquals(tags("romanian_deadlift"), tags(id))
        assertEquals(tags("lat_pulldown") + BioTag.HIP_HINGE, tags("straight_arm_pulldown"))
        assertTrue(tags("cable_glute_kickback").containsAll(tags("cable_pull_through")))
        assertTrue(BioTag.HIGH_BRACING in tags("leg_press_calf_raise"))
        assertTrue(BioTag.AXIAL in tags("dumbbell_overhead_triceps_extension"))
    }

    @Test fun exampleHAllocatesAcrossFilteredCycleAndHonorsBothCaps() {
        val focused = base.copy(focus = setOf(Muscle.BACK, Muscle.CHEST))
        fun cycle(inputs: PlanInputs) = splitCycle.map { planner.preview(it, SessionVariant.FULL, inputs)!! }
        val plans = cycle(focused)
        val slots = plans.flatMap { it.slots }
        fun sets(id: String) = slots.single { it.exercise.id == id }.plannedSets
        assertEquals(14, slots.filter { it.exercise.primaryMuscle == Muscle.BACK }.sumOf { it.plannedSets })
        assertEquals(11, slots.filter { it.exercise.primaryMuscle == Muscle.CHEST }.sumOf { it.plannedSets })
        for (id in listOf("barbell_bench_press", "incline_dumbbell_press", "chest_supported_row", "pull_up")) assertEquals(4, sets(id))
        assertEquals(3, sets("hanging_leg_raise"))
        val upperB = plans.single { it.type == SessionType.UPPER_B }
        val donor = upperB.slots.single { it.exercise.id == "hanging_leg_raise" }
        val candidates = planner.substitutes(upperB, donor.order, focused)
        assertTrue(candidates.isNotEmpty())
        for (candidate in candidates) {
            val replacement = planner.replacement(upperB, donor.order, candidate.id, focused)!!
            assertTrue(replacement.plannedSets <= donor.plannedSets)
        }
        assertEquals(23, plans.single { it.type == SessionType.UPPER_A }.slots.sumOf { it.plannedSets })
        assertEquals(23, plans.single { it.type == SessionType.UPPER_B }.slots.sumOf { it.plannedSets })
        val crowded = Planner(data.exercises.map {
            if (it.primaryMuscle == Muscle.BICEPS) it.copy(primaryMuscle = Muscle.BACK) else it
        }, data.healthRules)
        val weekly = splitCycle.flatMap { crowded.preview(it, SessionVariant.FULL, focused)!!.slots }
        assertEquals(16, weekly.filter { it.exercise.primaryMuscle == Muscle.BACK }.sumOf { it.plannedSets })
        val pending = focused.copy(screening = HealthScreening(answers.condition(HealthTag.KIDNEY, HealthAnswer.UNKNOWN)))
        val reviewed = Planner(data.exercises, data.healthRules.copy(reviewStatus = ReviewStatus.REVIEWED))
        for (type in splitCycle) {
            assertEquals(reviewed.preview(type, SessionVariant.FULL, pending.copy(focus = emptySet())),
                reviewed.preview(type, SessionVariant.FULL, pending))
            assertEquals(planner.preview(type, SessionVariant.SHORT, base), planner.preview(type, SessionVariant.SHORT, focused))
        }
        val limited = focused.withLimit(BioTag.OVERHEAD).copy(equipment = gear.filter { it.type != "cable" },
            pain = mapOf("dip" to PainState(PainStatus.SUSPENDED)))
        val safe = cycle(limited).flatMap { it.slots }
        assertTrue(safe.all { planner.canPerform(it, limited) && it.exercise.id != "dip" &&
            BioTag.FLOOR_CONTACT !in it.exercise.tags })
    }

    @Test fun onlyAllowedKeyStationsSurviveEquipmentAndHealthChanges() {
        val before = planner.keyLifts(base)
        assertEquals(4, before.size)
        val noBar = base.copy(equipment = gear.filter { it.type != "barbell" })
        val after = planner.keyLifts(noBar)
        assertFalse(after.any { it.exerciseId == "barbell_bench_press" })
        assertTrue(after.any { it.exerciseId != "pull_up" && it !in before })
        assertTrue(planner.keyLifts(base.copy(equipment = emptyList())).isEmpty())
        assertFalse(planner.keyLifts(base.withLimit(BioTag.AXIAL)).any { it.exerciseId == "barbell_back_squat" })
    }

    @Test fun exampleJAfterReviewAndBeforeSpecialistAssessment() {
        val inputs = base.copy(screening = HealthScreening(answers.condition(HealthTag.SHOULDER, HealthAnswer.YES)))
        assertNull(planner.preview(SessionType.UPPER_A, SessionVariant.FULL, inputs))
        val reviewed = Planner(data.exercises, data.healthRules.copy(reviewStatus = ReviewStatus.REVIEWED))
        val preview = reviewed.preview(SessionType.UPPER_A, SessionVariant.FULL, inputs)!!
        assertEquals("dumbbell_lateral_raise", preview.slots.single { it.order == 2 }.exercise.id)
        assertEquals("seated_cable_row", preview.slots.single { it.order == 3 }.exercise.id)
        assertEquals("captains_chair_knee_raise", preview.slots.single { it.order == 6 }.exercise.id)
        assertTrue(preview.slots.all { it.clusterPattern == null })
    }

    @Test fun ownerExampleWithoutCableOrOverheadMovement() {
        val inputs = base.withLimit(BioTag.OVERHEAD).copy(equipment = gear.filter { it.type != "cable" })
        checkPlans(planner, inputs, forbidden = setOf(BioTag.OVERHEAD), missing = setOf("cable"))
    }

    @Test fun exampleIRepeatedPainSuspendsDipUntilManualReactivation() {
        val start = Instant.EPOCH
        val state = PainState().report(start).report(start.plus(Duration.ofDays(10)))
        assertEquals(PainStatus.SUSPENDED, state.status)
        val inputs = base.copy(pain = mapOf("dip" to state))
        val preview = planner.preview(SessionType.UPPER_B, SessionVariant.FULL, inputs)!!
        assertEquals("machine_chest_press", preview.slots.single { it.order == 2 }.exercise.id)
        assertEquals(listOf(PainFollowUp(2, "dip", PainFollowUpKind.DISCUSS_REPEATED_PAIN_WITH_CLINICIAN)), preview.painFollowUps)
        val pending = inputs.copy(pain = mapOf("dip" to PainState().report(start)))
        assertEquals(PainFollowUpKind.ASK_IF_STILL_IN_PAIN,
            planner.preview(SessionType.UPPER_B, SessionVariant.FULL, pending)!!.painFollowUps.single().kind)
        checkPlans(planner, inputs, bannedIds = setOf("dip"))
    }

    // Independent transcription of PRD 9.7. Deriving this oracle from health_rules.json
    // would let a mistaken mapping pass both the preview and substitute tests.
    private val precaution = mapOf(
        HealthTag.LOWER_BACK to setOf(BioTag.AXIAL, BioTag.HIP_HINGE, BioTag.HIGH_BRACING, BioTag.SPINAL_FLEXION),
        HealthTag.NECK to setOf(BioTag.AXIAL, BioTag.OVERHEAD),
        HealthTag.SHOULDER to setOf(BioTag.OVERHEAD, BioTag.SHOULDER_EXTENSION),
        HealthTag.KNEE to setOf(BioTag.DEEP_KNEE),
        HealthTag.WRIST_ELBOW to setOf(BioTag.GRIP),
        HealthTag.HIGH_BP to setOf(BioTag.HIGH_BRACING),
        HealthTag.HERNIA to setOf(BioTag.HIGH_BRACING, BioTag.AXIAL, BioTag.SPINAL_FLEXION),
    )

    @Test fun everyConditionAndPairInEveryAnswerStateAcrossBothReviewStates() {
        assertEquals(ReviewStatus.UNREVIEWED, data.healthRules.reviewStatus)
        for (review in ReviewStatus.entries) {
            val rules = data.healthRules.copy(reviewStatus = review)
            val engine = Planner(data.exercises, rules)
            fun verify(activeAnswers: Map<HealthTag, HealthAnswer>) {
                val active = activeAnswers.filterValues { it != HealthAnswer.NO }.keys
                val forbidden = active.flatMap { precaution[it].orEmpty() }.toSet()
                val inputs = base.copy(screening = HealthScreening(answers.copy(conditions = answers.conditions + activeAnswers),
                    clearanceDate = java.time.LocalDate.EPOCH, rulesReviewed = true))
                val assessment = rules.assess(inputs.screening)
                val closed = review == ReviewStatus.UNREVIEWED && active.isNotEmpty()
                assertEquals(if (closed) TrainingGate.NeedsSpecialistLimits(active) else TrainingGate.Open, assessment.gate)
                assertEquals(active, assessment.needsAssessment)
                assertEquals(forbidden, assessment.forbidden)
                assertEquals(active.isEmpty(), assessment.allowClustersAndLoadIncrease)
                assertEquals(review == ReviewStatus.UNREVIEWED, HealthNotice.UNREVIEWED_RULES in assessment.notices)
                assertEquals(active.any { it == HealthTag.DIABETES || it == HealthTag.GLUCOSE_LOWERING_MED },
                    HealthNotice.DISCUSS_FASTING_WITH_CLINICIAN in assessment.notices)
                checkPlans(engine, inputs, forbidden, closed = closed, clustersAllowed = active.isEmpty())
                // A self-entered restriction, or a stale specialist record, cannot open HLT-10.
                val limits = listOf(MovementLimits(setOf(BioTag.GRIP), false, null),
                    MovementLimits(setOf(BioTag.DEEP_KNEE), true, null))
                assertEquals(assessment.gate, rules.assess(inputs.screening.copy(limits = limits)).gate)
                val cleared = inputs.copy(screening = inputs.screening.copy(limits = limits, specialistAssessmentCurrent = true))
                val assessed = rules.assess(cleared.screening)
                assertEquals(TrainingGate.Open, assessed.gate)
                assertTrue(assessed.needsAssessment.isEmpty())
                assertEquals(setOf(BioTag.GRIP, BioTag.DEEP_KNEE), assessed.forbidden)
                checkPlans(engine, cleared, assessed.forbidden)
            }
            for (tag in HealthTag.entries) for (answer in HealthAnswer.entries) {
                verify(mapOf(tag to answer))
                for (other in HealthTag.entries.drop(tag.ordinal + 1)) for (otherAnswer in HealthAnswer.entries) {
                    verify(mapOf(tag to answer, other to otherAnswer))
                }
            }
        }
    }

    @Test fun everyRedFlagAndPregnancyRequireDatedClearanceEvenAfterSpecialistLimits() {
        val rules = data.healthRules
        val assessed = base.screening.copy(limits = listOf(MovementLimits(emptySet(), true, null)), specialistAssessmentCurrent = true)
        for (answer in HealthAnswer.entries) {
            val active = answer != HealthAnswer.NO
            for (flag in RedFlag.entries) {
                val state = assessed.copy(answers = answers.copy(redFlags = answers.redFlags + (flag to answer)))
                assertEquals(if (active) TrainingGate.Blocked(setOf(flag)) else TrainingGate.Open, rules.assess(state).gate)
                checkPlans(planner, base.copy(screening = state), closed = active)
                assertEquals(TrainingGate.Open, rules.assess(state.copy(clearanceDate = java.time.LocalDate.EPOCH)).gate)
            }
            val pregnant = assessed.copy(answers = answers.condition(HealthTag.PREGNANCY, answer))
            assertEquals(if (active) TrainingGate.Blocked(emptySet(), true) else TrainingGate.Open, rules.assess(pregnant).gate)
        }
        for (tag in HealthTag.entries) assertEquals(TrainingGate.NeedsScreening,
            rules.assess(assessed.copy(answers = answers.copy(conditions = answers.conditions - tag))).gate)
        for (flag in RedFlag.entries) assertEquals(TrainingGate.NeedsScreening,
            rules.assess(assessed.copy(answers = answers.copy(redFlags = answers.redFlags - flag))).gate)
        for (answer in listOf(null, HealthAnswer.YES, HealthAnswer.UNKNOWN)) {
            for (partial in listOf(answers.copy(relatedSurgery = answer), answers.copy(currentPain = answer))) {
                val expected = if (answer == null) TrainingGate.NeedsScreening else TrainingGate.NeedsSpecialistLimits(
                    emptySet(), partial.currentPain != HealthAnswer.NO, partial.relatedSurgery != HealthAnswer.NO)
                assertEquals(expected, rules.assess(HealthScreening(partial)).gate)
            }
        }
        val changed = assessed.copy(clearanceDate = java.time.LocalDate.EPOCH)
            .withAnswers(answers.condition(HealthTag.KNEE, HealthAnswer.UNKNOWN))
        assertNull(changed.clearanceDate)
        assertEquals(assessed.limits, changed.limits)
        assertEquals(TrainingGate.NeedsSpecialistLimits(setOf(HealthTag.KNEE)), rules.assess(changed).gate)
        assertEquals(TrainingGate.NeedsSpecialistLimits(setOf(HealthTag.KNEE)), rules.assess(changed.copy(
            specialistAssessmentCurrent = true, limits = listOf(MovementLimits(emptySet(), false, null)))).gate)
    }

    @Test fun allSubsetsOfDirectLimitsAndEveryUnavailableApparatus() {
        for (mask in 0 until (1 shl BioTag.entries.size)) {
            val limits = BioTag.entries.filter { mask and (1 shl it.ordinal) != 0 }.toSet()
            checkPlans(planner, base.withLimit(*limits.toTypedArray()), forbidden = limits)
        }
        for (item in gear) {
            checkPlans(planner, base.copy(equipment = gear.map { it.copy(available = it != item) }), missing = setOf(item.type))
        }
        for (type in splitCycle) for (variant in SessionVariant.entries) {
            val unavailable = base.copy(equipment = emptyList())
            val empty = planner.preview(type, variant, unavailable)!!
            assertTrue(empty.slots.isEmpty())
            assertEquals(planner.preview(type, variant, base)!!.slots.map { it.order }, empty.removed.map { it.order })
            assertTrue(empty.removed.all { it.reason.code == ReasonCode.MISSING_EQUIPMENT })
            assertNull(planner.warmup(empty, unavailable, emptyList()))
        }
    }

    @Test fun everyExerciseAsFloorContactOrPainSuspension() {
        for (exercise in data.exercises) {
            val tagged = data.exercises.map { if (it == exercise) it.copy(tags = it.tags + BioTag.FLOOR_CONTACT) else it }
            checkPlans(Planner(tagged, data.healthRules), base, bannedIds = setOf(exercise.id))
            for (status in listOf(PainStatus.NEEDS_CHECK, PainStatus.SUSPENDED)) {
                checkPlans(planner, base.copy(pain = mapOf(exercise.id to PainState(status))), bannedIds = setOf(exercise.id))
            }
        }
        val floorOnly = Planner(data.exercises.map { it.copy(tags = setOf(BioTag.FLOOR_CONTACT)) }, data.healthRules)
        val empty = floorOnly.preview(SessionType.LOWER_B, SessionVariant.FULL, base)!!
        assertTrue(empty.slots.isEmpty())
        assertTrue(empty.removed.all { it.reason == Reason(ReasonCode.FLOOR_CONTACT) })
    }

    @Test fun teachingLinkIncludesOptionalDurationAndRequiresReview() {
        val text = RuntimeEnvironment.getApplication().assets.open("catalog.json").bufferedReader().use { it.readText() }
        val rows = org.json.JSONObject(text).getJSONArray("exercises")
        val row = (0 until rows.length()).map { rows.getJSONObject(it) }.first { !it.isNull("youtubeVideoId") }
        val id = row.getString("youtubeVideoId")
        val date = row.getString("youtubeVerifiedAt")
        val method = row.getString("youtubeVerifiedBy")
        fun video(seconds: String, by: String = method) = TrainingData.video(org.json.JSONObject(
            """{"youtubeVideoId":"$id","youtubeVerifiedAt":"$date","youtubeVerifiedBy":"$by","youtubeSeconds":$seconds}"""), "exercise")
        assertEquals(YoutubeLink.Verified(id, 45), video("45"))
        assertEquals(YoutubeLink.Verified(id), video("null"))
        assertTrue(runCatching { video("0") }.isFailure)
        assertTrue(runCatching { video("45", "") }.isFailure)
    }

    @Test fun catalogAndFullAndShortTemplates() {
        assertEquals(1, data.catalogVersion)
        assertEquals(52, data.exercises.count { !it.dayOnly })
        assertEquals(BodyMuscle.entries.toSet(), data.exercises.map { it.muscle }.toSet())
        assertEquals(98, data.exercises.map { it.id }.distinct().size)
        assertTrue(data.exercises.all { BioTag.FLOOR_CONTACT !in it.tags })
        assertEquals(setOf("hanging_leg_raise", "hanging_knee_raise", "captains_chair_knee_raise"),
            data.exercises.filterNot { it.autoLoad }.map { it.id }.toSet())
        for (exercise in data.exercises) {
            if (exercise.youtube is YoutubeLink.Search) {
                assertTrue(exercise.dayOnly || exercise.id in setOf("leg_press", "dumbbell_overhead_triceps_extension", "bench_dumbbell_skull_crusher"))
                val query = java.net.URLEncoder.encode(exercise.nameEn + " proper form", "UTF-8")
                assertEquals(YoutubeLink.Search("https://www.youtube.com/results?search_query=$query"), exercise.youtube)
                continue
            }
            val verified = exercise.youtube as YoutubeLink.Verified
            assertTrue(exercise.id, Regex("[a-zA-Z0-9_-]{11}").matches(verified.videoId))
        }
        val expectedRows = listOf(
            "barbell_bench_press chest_supported_row seated_dumbbell_shoulder_press lat_pulldown cable_triceps_pushdown dumbbell_curl hanging_knee_raise",
            "barbell_back_squat romanian_deadlift leg_press seated_leg_curl standing_calf_raise pallof_press",
            "pull_up incline_dumbbell_press dip seated_cable_row dumbbell_lateral_raise face_pull hanging_leg_raise",
            "barbell_deadlift bulgarian_split_squat leg_extension back_extension_45 seated_calf_raise captains_chair_knee_raise",
        )
        val rests = listOf(listOf(90, 90, 90, 90, 60, 60, 60), listOf(120, 120, 120, 60, 60, 60),
            listOf(90, 90, 120, 90, 60, 60, 60), listOf(120, 90, 60, 60, 60, 60))
        val volume = mutableMapOf<Muscle, Int>()
        for (type in splitCycle) {
            val full = planner.preview(type, SessionVariant.FULL, base)!!
            assertEquals(expectedRows[type.ordinal].split(" "), full.slots.map { it.exercise.id })
            assertEquals(rests[type.ordinal], full.slots.map { it.restSeconds })
            assertEquals(55..70, full.durationMinutes)
            for (slot in full.slots) {
                assertEquals(3, slot.plannedSets)
                assertNull(slot.intraClusterSeconds)
                assertNull(slot.clusterPattern)
                volume.merge(slot.exercise.primaryMuscle, slot.plannedSets, Int::plus)
            }
            val short = planner.preview(type, SessionVariant.SHORT, base)!!
            assertEquals(full.slots.take(3).map { it.exercise.id }, short.slots.map { it.exercise.id })
            assertEquals(listOf(3, 3, 3), short.slots.map { it.plannedSets })
            assertEquals(25..25, short.durationMinutes)
            for (bw in listOf(true, false)) {
                val inputs = base.copy(bodyweight = bw, clusters = false)
                val plan = planner.preview(type, SessionVariant.FULL, inputs)!!
                for (slot in plan.slots) {
                    if (!bw) assertTrue((planner.substitutes(plan, slot.order, inputs) + slot.exercise).none { it.loadType == LoadType.BODYWEIGHT })
                    assertNull(slot.clusterPattern)
                    assertEquals(3, slot.plannedSets)
                }
            }
        }
        assertEquals(listOf(9, 12, 9, 3, 3, 12, 6, 6, 6, 12), Muscle.entries.map(volume::get))
    }

    @Test fun replacementAndRampRecheckCurrentConstraints() {
        val plan = planner.preview(SessionType.LOWER_B, SessionVariant.FULL, base)!!
        assertEquals("romanian_deadlift", planner.substitutes(plan, 0, base).first().id)
        val swap = planner.replacement(plan, 0, "romanian_deadlift", base)!!
        assertEquals(3, swap.plannedSets)
        assertNull(swap.clusterPattern)
        assertEquals(Reason(ReasonCode.SUBSTITUTED, listOf(ReasonArg.ExerciseId("barbell_deadlift"))), swap.reason)
        val changed = base.withLimit(BioTag.HIP_HINGE).copy(equipment = gear.filter { it.type != "cable" })
        assertNull(planner.replacement(plan, 0, "romanian_deadlift", changed))
        assertNull(planner.warmup(plan, changed, emptyList()))
        val emptyHinge = planner.preview(SessionType.LOWER_B, SessionVariant.FULL, changed)!!
        assertTrue(emptyHinge.removed.any { it.order == 0 && it.reason.code == ReasonCode.MOVEMENT_LIMIT })
        assertTrue(emptyHinge.slots.none { BioTag.HIP_HINGE in it.exercise.tags })
        val warmup = planner.warmup(emptyHinge, changed, emptyList())!!
        assertEquals(emptyHinge.slots.first(), warmup.slot)
        assertEquals(5, warmup.cardioMinutes)
        assertEquals(listOf(ReasonCode.LIGHT_WARMUP), warmup.ramp.map { it.reason.code })
    }

    @Test fun previewUsesTheChosenMachineForRampAndCalibration() {
        val type = SessionType.UPPER_A
        val variant = SessionVariant.FULL
        val original = planner.preview(type, variant, base)!!.slots.first()
        val item = gear.single { it.id == original.equipmentId }
        val end = Instant.EPOCH
        val record = SetRecord(1, SetPosition(1, 0, false, 0, null), original.exercise.id, item.id,
            original.exercise.loadType, 50000, listOf(8), SetRating.OK, 2, SetStatus.DONE, end)
        val history = listOf(SessionSummary(1, type, variant, SessionStatus.COMPLETED, end, end, 1,
            listOf(record), emptyList()))
        val usual = planner.preview(type, variant, base, history)!!.warmup!!
        assertEquals(listOf(20000, 30000, 40000), usual.ramp.map { it.loadGrams })
        val other = item.copy(id = "second-bar")
        val changed = base.copy(equipment = gear + other, selectedEquipment = mapOf(original.exercise.id to other.id))
        val new = planner.preview(type, variant, changed, history)!!.warmup!!
        assertEquals(other.id, new.slot.equipmentId)
        assertEquals(ReasonCode.LIGHT_WARMUP, new.ramp.single().reason.code)
        assertNull(new.ramp.single().loadGrams)
    }

    @Test fun combinedFiltersExhaustPreferredAndSameMuscleFallbacks() {
        val tagged = data.exercises.map {
            if (it.id == "dumbbell_bench_press") it.copy(tags = it.tags + BioTag.FLOOR_CONTACT) else it
        }
        val engine = Planner(tagged, data.healthRules)
        val missing = setOf("smith", "chest_machine", "pec_deck")
        val limits = setOf(BioTag.HIGH_BRACING, BioTag.SHOULDER_EXTENSION)
        val inputs = base.withLimit(*limits.toTypedArray()).copy(equipment = gear.filter { it.type !in missing },
            pain = mapOf("incline_dumbbell_press" to PainState(PainStatus.SUSPENDED)))
        val preview = engine.preview(SessionType.UPPER_A, SessionVariant.FULL, inputs)!!
        assertEquals(Reason(ReasonCode.MOVEMENT_LIMIT, listOf(ReasonArg.Limit(BioTag.HIGH_BRACING))),
            preview.removed.single { it.order == 0 }.reason)
        assertEquals(1, preview.warmup!!.slot.order)
        checkPlans(engine, inputs, limits, missing, setOf("dumbbell_bench_press", "incline_dumbbell_press"))
    }

    private val baselinePlans = splitCycle.flatMap { type -> SessionVariant.entries.map { variant ->
        (type to variant) to planner.preview(type, variant, base)!!
    } }.toMap()

    private fun checkPlans(engine: Planner, inputs: PlanInputs, forbidden: Set<BioTag> = emptySet(),
        missing: Set<String> = emptySet(), bannedIds: Set<String> = emptySet(), closed: Boolean = false, clustersAllowed: Boolean = true) {
        fun check(exercise: Exercise) {
            assertFalse(exercise.id, exercise.dayOnly)
            assertTrue(exercise.id, exercise.tags.intersect(forbidden + BioTag.FLOOR_CONTACT).isEmpty())
            assertTrue(exercise.id, exercise.requiredEquipmentTypes.intersect(missing).isEmpty())
            assertFalse(exercise.id, exercise.id in bannedIds)
        }
        for (type in splitCycle) for (variant in SessionVariant.entries) {
            val plan = engine.preview(type, variant, inputs)
            if (closed) {
                val baseline = baselinePlans.getValue(type to variant)
                assertNull(plan)
                baseline.slots.forEach { assertTrue(engine.substitutes(baseline, it.order, inputs).isEmpty()) }
                assertNull(engine.warmup(baseline, inputs, emptyList()))
                continue
            }
            val slots = requireNotNull(plan).slots
            val occupied = slots.map { it.exercise.id }.toSet()
            assertEquals(slots.size, occupied.size)
            assertTrue(slots.count { it.clusterPattern != null } <= if (clustersAllowed) 1 else 0)
            for (slot in slots) {
                check(slot.exercise)
                val alternatives = engine.substitutes(plan, slot.order, inputs)
                assertEquals(alternatives.distinctBy { it.id }, alternatives)
                alternatives.forEach {
                    check(it)
                    assertFalse(it.id in occupied)
                }
            }
            engine.warmup(plan, inputs, emptyList())?.let { warmup ->
                check(warmup.slot.exercise)
                assertEquals(plan.warmup, warmup)
                if ("bike" in missing || BioTag.DEEP_KNEE in forbidden)
                    assertFalse(WarmupActivity.STATIONARY_BIKE in warmup.activities)
                if ("treadmill" in missing) assertFalse(WarmupActivity.TREADMILL_WALK in warmup.activities)
            }
        }
    }
}
