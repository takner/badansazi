package tech.levian.body.engine

import java.time.Duration
import tech.levian.body.model.*

/** Initial P1 prescription values. Rep ranges specific to an exercise live with its catalog row. */
object EngineConfig {
    const val fallbackWeightGrams = 55_000
    const val startWeightCapGrams = 90_000
    const val startIntermediatePercent = 110
    const val startAdvancedPercent = 120
    const val startAgeThreshold = 50
    const val startCautionPercent = 80
    const val startMinimumTolerancePercent = 20
    const val startEasyStepPercent = 10

    // These web movements have no loaded variant on their prescribed equipment.
    val repsOnly = setOf("back_extension_45", "high_bench_stand", "supported_squat",
        "supported_calf_raise", "supported_hip_abduction", "supported_toe_tap", "bench_push_up")

    // Percent in the catalog's logging unit. Negative entries mean minimum assistance.
    val startPercent = mapOf(
        "machine_chest_press" to 30,
        "plate_loaded_chest_press" to 20,
        "plate_incline_chest_press" to 20,
        "split_smith_incline_press" to 20,
        "barbell_bench_press" to 25,
        "incline_barbell_press" to 25,
        "smith_incline_press" to 25,
        "dumbbell_bench_press" to 10,
        "incline_dumbbell_press" to 10,
        "pec_deck_fly" to 20,
        "incline_dumbbell_fly" to 6,
        "low_to_high_cable_fly" to 6,
        "high_to_low_cable_fly" to 6,
        "machine_shoulder_press" to 17,
        "plate_loaded_shoulder_press" to 12,
        "seated_barbell_shoulder_press" to 12,
        "seated_dumbbell_shoulder_press" to 8,
        "dumbbell_lateral_raise" to 4,
        "dumbbell_front_raise" to 4,
        "chest_supported_rear_delt_raise" to 4,
        "cable_lateral_raise" to 3,
        "cable_front_raise" to 3,
        "incline_bench_y_raise" to 3,
        "machine_lateral_raise" to 10,
        "reverse_pec_deck" to 13,
        "face_pull" to 12,
        "lat_pulldown" to 35,
        "plate_loaded_lat_pulldown" to 25,
        "straight_arm_pulldown" to 12,
        "seated_cable_row" to 33,
        "one_arm_dumbbell_row" to 13,
        "chest_supported_row" to 13,
        "dumbbell_shrug" to 13,
        "chest_supported_t_bar_row" to 15,
        "barbell_shrug" to 15,
        "cable_shrug" to 15,
        "cable_triceps_pushdown" to 17,
        "rope_triceps_pushdown" to 17,
        "overhead_cable_triceps_extension" to 13,
        "horizontal_cable_triceps_extension" to 13,
        "ez_bar_skull_crusher" to 13,
        "dumbbell_overhead_triceps_extension" to 6,
        "bench_dumbbell_skull_crusher" to 6,
        "barbell_curl" to 15,
        "ez_bar_curl" to 15,
        "ez_bar_preacher_curl" to 13,
        "machine_preacher_curl" to 13,
        "barbell_reverse_curl" to 10,
        "ez_bar_reverse_curl" to 10,
        "cable_curl" to 10,
        "high_cable_curl" to 10,
        "dumbbell_curl" to 7,
        "incline_dumbbell_curl" to 7,
        "seated_concentration_curl" to 7,
        "incline_bench_preacher_curl" to 7,
        "hammer_curl" to 8,
        "seated_dumbbell_wrist_curl" to 5,
        "seated_dumbbell_reverse_wrist_curl" to 3,
        "leg_press" to 60,
        "leg_extension" to 25,
        "lying_leg_curl" to 20,
        "seated_leg_curl" to 20,
        "seated_calf_raise" to 25,
        "standing_calf_raise" to 25,
        "smith_standing_calf_raise" to 25,
        "leg_press_calf_raise" to 25,
        "supported_dumbbell_calf_raise" to 8,
        "hack_squat" to 15,
        "v_squat" to 15,
        "goblet_squat" to 15,
        "barbell_back_squat" to 15,
        "romanian_deadlift" to 15,
        "barbell_deadlift" to 15,
        "machine_hip_thrust" to 15,
        "machine_hip_abduction" to 15,
        "dumbbell_romanian_deadlift" to 7,
        "dumbbell_good_morning" to 7,
        "bulgarian_split_squat" to 5,
        "dumbbell_step_up" to 5,
        "cable_terminal_knee_extension" to 5,
        "cable_glute_kickback" to 5,
        "standing_cable_hip_abduction" to 5,
        "cable_pull_through" to 10,
        "standing_cable_crunch" to 25,
        "seated_cable_crunch" to 25,
        "pallof_press" to 8,
        "standing_cable_woodchop" to 8,
        "dumbbell_side_bend" to 8,
        "cable_external_rotation" to 3,
        "assisted_pull_up" to -60,
        "assisted_dip" to -60,
        "dip" to 0,
        "pull_up" to 0,
        "hanging_knee_raise" to 0,
        "hanging_leg_raise" to 0,
        "captains_chair_knee_raise" to 0,
        "decline_bench_crunch" to 0,
        "back_extension_45" to 0,
    )

    val weeklyTargets = listOf(10, 8, 6, 4)
    const val lowerBackRecoveryDays = 3
    const val firstPlaces = 2
    const val sparseVisits = 1
    val pressReps = 8..12
    val armReps = 10..15
    val isolationReps = 12..15

    fun workRestSeconds(rating: SetRating?) = when (rating) {
        SetRating.EASY -> shortRestSeconds
        SetRating.HARD -> longRestSeconds
        SetRating.OK, null -> mediumRestSeconds
    }

    fun dayReps(ex: Exercise) = when (ex.muscle) {
        BodyMuscle.QUADS, BodyMuscle.KNEE_QUADS, BodyMuscle.HAMSTRINGS, BodyMuscle.GLUTES,
        BodyMuscle.LOWER_BACK, BodyMuscle.TRICEPS, BodyMuscle.BICEPS, BodyMuscle.INNER_ARM -> armReps
        BodyMuscle.UPPER_ABS, BodyMuscle.LOWER_ABS, BodyMuscle.OBLIQUES, BodyMuscle.FOREARMS,
        BodyMuscle.CALVES -> isolationReps
        else -> if (ex.compound) pressReps else isolationReps
    }

    // Web visit preferences. An unspecified pattern applies to both kinds of place.
    internal class Tool(val type: String, val compound: Boolean? = null)
    internal val preferredEquipmentByPart = mapOf(
        MusclePart.UPPER_CHEST to listOf(Tool("dumbbell")),
        MusclePart.FRONT_DELT to listOf(
            Tool("dumbbell", compound = true),
            Tool("cable", compound = false),
            Tool("dumbbell", compound = false),
        ),
        MusclePart.SIDE_DELT to listOf(Tool("dumbbell"), Tool("cable")),
    )

    const val programIntroDays = 14
    const val programIntroSets = 2
    const val programChoices = 5
    const val easyBikeSeconds = 600
    val needWeights = listOf(4, 3, 2, 1)
    const val coverageDays = 7
    const val partDays = 14
    const val helperRecoverySets = 6
    const val visitLifts = 5
    const val visitMinutes = 65
    const val maxVisitMinutes = 70
    const val preparationMinutes = 20
    val setSeconds = 60..100
    const val restAfter = 6
    const val smallerSlots = 5
    const val kneeExercises = 2
    const val upperVisits = 3
    const val minUpperVisits = 2
    const val rotationDays = 8
    val secondsPerRep = 3..5
    const val weekSets = 110
    const val fillSets = 14
    const val extraSeconds = 30
    const val extraSets = 2
    const val homeMinutes = 12
    const val homeEasyDays = 2
    const val maxExtraStep = 3
    val plankSeconds = listOf(20, 20, 40)
    val sidePlankSeconds = listOf(15, 15, 30)
    val coreReps = listOf(6, 8, 10)
    val raisedLimbReps = listOf(8, 10, 12)
    const val quadReps = 10
    const val quadHold = 5
    const val maxPostureMoves = 3
    const val postureRests = 2
    const val protectedLifts = 2
    const val minPostureRest = 60
    const val restBuffer = 20
    const val postureReps = 8
    const val thoracicReps = 6
    const val postureHold = 3
    const val postureStretch = 20
    const val slowMoveSeconds = 30
    const val stretchCount = 5
    const val shortStretchCount = 2
    const val speedSets = 3
    const val speedReps = 5
    const val speedRestSeconds = 90
    const val speedFrequency = 2
    const val speedGap = 2
    const val speedHistory = 2
    val speedRange = 8..12
    const val speedDivisor = 2
    const val volumeDays = 7
    const val recoverySets = 2
    const val recoveryDays = 2
    const val quickRecoveryDays = 1
    const val dayMuscles = 8
    const val maxDayExercises = 10
    const val maxDaySets = 30
    const val suggestions = 3
    const val minDirectOptions = 2
    const val maxPicksPerMuscle = 2
    const val directHalfSets = 2
    const val helperHalfSets = 1
    val preMealMinutes = 90..180
    const val postMealMinutes = 120
    const val fastingGoalMinutes = 720
    const val initialShields = 1
    const val maxShields = 2
    const val shieldEarnWeeks = 4
    const val remindersPerDay = 2
    val missedEvening: java.time.LocalTime = java.time.LocalTime.of(18, 0)
    const val backupSessionInterval = 7
    const val priorityExtraSets = 2
    const val maxPriorityMuscles = 2
    const val maxWeeklyMuscleSets = 16
    const val maxSessionSets = 24
    const val minWeighIns = 3
    const val weighInDays = 7L
    const val weightToleranceGrams = 1000
    const val circumferenceToleranceMm = 10
    const val weightShare = 0.4
    const val waistShare = 0.2
    const val strengthShare = 0.4
    const val comparisonDays = 28
    val comparisonDayRange = 14..42
    const val ezBarMinGrams = 10_000
    const val ezBarMaxGrams = 30_000
    const val ezBarStepGrams = 5_000
    const val barGrams = 20000
    const val freeWeightStepGrams = 2500
    const val machineStepGrams = 5000
    const val barbellMaxGrams = 250_000
    const val dumbbellMaxGrams = 50_000
    const val stackMaxGrams = 120_000
    const val plateMaxGrams = 400_000
    const val addedBodyweightMaxGrams = 60_000
    val fullMinutes = 55..70
    val shortMinutes = 25..25
    const val shortSlots = 3
    const val ordinarySets = 3
    const val shortAccessorySets = 2
    const val clusterSets = 4
    const val shortClusterSets = 3
    val clusterPattern = listOf(2, 2, 2)
    const val intraClusterSeconds = 20
    const val interClusterSeconds = 150
    const val shortRestSeconds = 60
    const val mediumRestSeconds = 90
    const val longRestSeconds = 120
    const val cardioMinutes = 5
    val ramp = listOf(RampStep(40, 8), RampStep(60, 5), RampStep(80, 3))
    const val warmupRestSeconds = 60
    const val firstLogRepsInReserve = 3
    val estimatedRir = mapOf(SetRating.EASY to 4, SetRating.OK to 2, SetRating.HARD to 1)
    val missedDayGrace: Duration = Duration.ofHours(3)
    val resumeConfirmationAfter: Duration = Duration.ofHours(12)
    const val progressSuccesses = 2
    const val maxJumpPercent = 15
    const val extendedReps = 2
    const val missSessions = 2
    const val missDropPercent = 10
    const val clusterMissCount = 2
    const val clusterTransitionDropPercent = 10
    const val clusterMissDropPercent = 5
    val absenceDrops = listOf(56 to 30, 28 to 20, 14 to 10)
    const val deloadDropPercent = 10
    const val deloadSetFactor = 0.6
    const val deloadMinSets = 2
    const val deloadSessions = 4
    const val fatigueWindow = 4
    const val fatigueHardPercent = 60
    const val fatigueRegressions = 3
    const val deloadWeeks = 6
    const val trainingWeekSessions = 3
    val painRepeatWindow: Duration = Duration.ofDays(14)
    const val painReturnDropPercent = 10
    const val bodyweightDropPercentPerStep = 5
}

data class RampStep(val percent: Int, val reps: Int)
