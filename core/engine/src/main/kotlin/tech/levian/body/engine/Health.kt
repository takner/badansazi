package tech.levian.body.engine

import tech.levian.body.model.*

enum class ReviewStatus { UNREVIEWED, REVIEWED }

data class HealthRules(
    val reviewStatus: ReviewStatus,
    val conditions: Map<HealthTag, Set<BioTag>>,
    val requiresClearance: Set<HealthTag>,
    val fastingNotice: Set<HealthTag>,
) {
    init {
        require(conditions.keys == HealthTag.entries.toSet())
    }

    /** Review status belongs to the bundled table. A profile cannot promote draft rules. */
    fun assess(screening: HealthScreening): Assessment {
        val answers = screening.answers
        val active = answers.conditions.filterValues { it != HealthAnswer.NO }.keys
        val specialist = screening.specialistAssessmentCurrent && screening.limits.any { it.fromSpecialist }
        val pending = if (specialist) emptySet() else active
        val flags = answers.redFlags.filterValues { it != HealthAnswer.NO }.keys
        val pregnancy = active.any { it in requiresClearance }
        val gate = when {
            screening.clearanceDate == null && (flags.isNotEmpty() || pregnancy) -> TrainingGate.Blocked(flags, pregnancy)
            !answers.complete -> TrainingGate.NeedsScreening
            !specialist && (answers.currentPain != HealthAnswer.NO || answers.relatedSurgery != HealthAnswer.NO) ->
                TrainingGate.NeedsSpecialistLimits(pending, answers.currentPain != HealthAnswer.NO,
                    answers.relatedSurgery != HealthAnswer.NO)
            reviewStatus == ReviewStatus.UNREVIEWED && pending.isNotEmpty() -> TrainingGate.NeedsSpecialistLimits(pending)
            else -> TrainingGate.Open
        }
        val limits = screening.limits.flatMap { it.tags }.toSet() + pending.flatMap { conditions.getValue(it) }
        val notices = buildList {
            if (reviewStatus == ReviewStatus.UNREVIEWED) add(HealthNotice.UNREVIEWED_RULES)
            if (active.any { it in fastingNotice }) add(HealthNotice.DISCUSS_FASTING_WITH_CLINICIAN)
        }
        return Assessment(gate, pending, limits, notices)
    }
}

data class Assessment(
    val gate: TrainingGate, val needsAssessment: Set<HealthTag>,
    val forbidden: Set<BioTag>, val notices: List<HealthNotice>,
) {
    val allowClustersAndLoadIncrease get() = gate == TrainingGate.Open && needsAssessment.isEmpty()
}

/** Editing any answer invalidates clearance and assessment, preserving previously recorded limits. */
fun HealthScreening.withAnswers(updated: HealthAnswers): HealthScreening =
    if (answers == updated) this else copy(answers = updated, specialistAssessmentCurrent = false, clearanceDate = null)
