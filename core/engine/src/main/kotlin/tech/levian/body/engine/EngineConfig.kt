package tech.levian.body.engine

import java.time.Duration
import tech.levian.body.model.*

/** Initial P1 prescription values. Rep ranges specific to an exercise live with its catalog row. */
object EngineConfig {
    val weeklyTargets = listOf(10, 8, 6, 4)
    const val lowerBackRecoveryDays = 3
    const val isolationRestSeconds = 75
    const val firstPlaces = 2
    const val sparseVisits = 1
    val pressReps = 8..12
    val armReps = 10..15
    val isolationReps = 12..15

    fun prescription(ex: Exercise): Pair<IntRange, Int> = when (ex.muscle) {
        BodyMuscle.QUADS, BodyMuscle.KNEE_QUADS, BodyMuscle.HAMSTRINGS, BodyMuscle.GLUTES ->
            armReps to if (ex.id == "leg_press") longRestSeconds else mediumRestSeconds
        BodyMuscle.LOWER_BACK -> armReps to mediumRestSeconds
        BodyMuscle.TRICEPS, BodyMuscle.BICEPS, BodyMuscle.INNER_ARM -> armReps to isolationRestSeconds
        BodyMuscle.UPPER_ABS, BodyMuscle.LOWER_ABS, BodyMuscle.OBLIQUES, BodyMuscle.FOREARMS, BodyMuscle.CALVES ->
            isolationReps to shortRestSeconds
        else -> if (ex.compound) pressReps to longRestSeconds else isolationReps to isolationRestSeconds
    }
    val needWeights = listOf(4, 3, 2, 1)
    const val coverageDays = 7
    const val partDays = 14
    const val helperRecoverySets = 6
    const val shrinkAfter = 3
    const val restAfter = 6
    const val smallerSlots = 5
    const val kneeExercises = 2
    const val upperVisits = 3
    const val minUpperVisits = 2
    const val rotationDays = 8
    val secondsPerRep = 3..5
    val stationChangeSeconds = 30..60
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
