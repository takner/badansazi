@file:kotlinx.serialization.UseSerializers(InstantText::class)

package tech.levian.body.model

import java.time.Instant

enum class GoalDirection { CUT, MAINTAIN, GAIN }
enum class MeasureKind { WEIGHT, WAIST, ARM }
enum class PhotoPose { FRONT, SIDE, BACK }

/** Measurements and spans use grams for weight and loads, millimetres for circumference. */
data class Measurement(val id: Long, val kind: MeasureKind, val value: Int, val at: Instant)
@kotlinx.serialization.Serializable
data class Span(val start: Int, val target: Int)
data class GoalDraft(
    val direction: GoalDirection,
    val weight: Span? = null, val maintainToleranceGrams: Int? = null,
    val waist: Span? = null, val arm: Span? = null, val keyLifts: Map<String, Span> = emptyMap(),
)
@kotlinx.serialization.Serializable
data class Goal(
    val direction: GoalDirection, val weight: Span?, val maintainToleranceGrams: Int?,
    val waist: Span?, val arm: Span?, val keyLifts: Map<String, Span>, val createdAt: Instant,
    val liftStations: Map<String, LiftSeries> = emptyMap(),
)

enum class IndicatorKind { WEIGHT, WAIST, ARM, STRENGTH }
enum class IndicatorState { OK, NOT_ENOUGH_DATA, STALE, OPPOSITE_DIRECTION, PASSED_TARGET, IN_RANGE, OUT_OF_RANGE }
/** Identifies comparable records behind each individual strength indicator. */
@kotlinx.serialization.Serializable
data class LiftSeries(val exerciseId: String, val equipmentId: String?, val loadType: LoadType?)
data class Indicator(
    val kind: IndicatorKind, val current: Int?, val span: Span?, val progress: Double?,
    val state: IndicatorState, val samples: Int, val measuredAt: Instant?, val lift: LiftSeries? = null,
)
data class GoalReport(
    val indicators: List<Indicator>, val lifts: List<Indicator>, val overallPercent: Int?,
    val weights: Map<IndicatorKind, Double>, val numbersHidden: Boolean,
)

data class PhotoInfo(val id: Long, val pose: PhotoPose, val takenAt: Instant, val sessionId: Long?)
data class PhotoComparison(val earlier: PhotoInfo, val later: PhotoInfo)
enum class SaveResult { SAVED, INVALID_INPUT, NOT_FOUND, UNAVAILABLE }
