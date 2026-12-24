package tech.levian.body.engine

import java.time.Duration
import tech.levian.body.model.SetRating

/** Initial P1 prescription values. Rep ranges specific to an exercise live with its catalog row. */
object EngineConfig {
    val weeklyTargets = listOf(10, 8, 6, 4)
    val needWeights = listOf(15, 3, 2, 1)
    const val coverageDays = 7
    const val coverageBonus = 10
    const val volumeDays = 7
    const val recoverySets = 2
    const val recoveryDays = 2
    const val quickRecoveryDays = 1
    const val dayMuscles = 7
    const val maxDayExercises = 8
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
