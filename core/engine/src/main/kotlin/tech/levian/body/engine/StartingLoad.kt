package tech.levian.body.engine

import tech.levian.body.model.*

/** Supplied only on the web. A first suggestion is never progression evidence. */
data class StartProfile(val weightGrams: Int?, val ageYears: Int?, val experience: Experience?,
    val screening: HealthScreening, val unresolvedPain: Boolean = false) {
    private fun caution() = with(screening.answers) {
        unresolvedPain || screening.limits.any { it.tags.isNotEmpty() } || !complete ||
            currentPain != HealthAnswer.NO || relatedSurgery != HealthAnswer.NO ||
            conditions.values.any { it != HealthAnswer.NO } || redFlags.values.any { it != HealthAnswer.NO }
    }

    internal fun estimate(lift: Exercise, gear: Equipment): Int? {
        val percent = EngineConfig.startPercent[lift.id] ?: return null
        if (percent == 0) return 0
        val weight = weightGrams?.takeIf { it > 0 } ?: EngineConfig.fallbackWeightGrams
        val age = if (ageYears != null && ageYears >= EngineConfig.startAgeThreshold) EngineConfig.startCautionPercent else 100
        val health = if (caution()) EngineConfig.startCautionPercent else 100
        if (percent < 0) {
            // Reduce the fraction lifted, then round signed assistance towards more help.
            val help = weight.toLong() * (1_000_000L - (100 + percent) * age * health)
            return roundDown(gear, -((help + 999_999) / 1_000_000))
        }
        val experienceFactor = when (experience) {
            Experience.INTERMEDIATE -> EngineConfig.startIntermediatePercent
            Experience.ADVANCED -> EngineConfig.startAdvancedPercent
            else -> 100
        }
        // Keep the fraction until after the lightest-setting test, including its exact boundary.
        val scaled = minOf(weight, EngineConfig.startWeightCapGrams).toLong() * percent * experienceFactor * age * health
        val scale = 100_000_000L
        val floor = when (lift.loadType) {
            LoadType.TOTAL -> gear.barWeightGrams ?: 0
            LoadType.MACHINE_STACK -> 1 // Zero is the grid origin, not a selectable plate.
            else -> 0
        }
        roundDown(gear, scaled / scale)?.takeIf { it >= floor }?.let { return it }
        return nextUp(gear, floor - 1)?.takeIf {
            it.toLong() * scale * 100 <= scaled * (100 + EngineConfig.startMinimumTolerancePercent)
        }
    }
}

internal fun followingLoad(gear: Equipment, record: SetRecord, used: Int, allowIncrease: Boolean): Int {
    if (record.rating == SetRating.HARD) return roundDown(gear, used.toLong() - 1)
        ?.takeUnless { record.loadType == LoadType.MACHINE_STACK && it <= 0 } ?: used
    if (roundDown(gear, used.toLong()) != used) return used
    if (record.rating != SetRating.EASY || record.reasonCode != ReasonCode.START_ESTIMATE || !allowIncrease)
        return used
    val limit = maxOf(gear.stepGrams.toLong(), used.toLong() * EngineConfig.startEasyStepPercent / 100)
    return nextUp(gear, used)?.takeIf { it.toLong() - used <= limit } ?: used
}
