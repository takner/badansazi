package tech.levian.body.model

import kotlinx.serialization.Serializable

@Serializable
enum class DropChoice { KEEP, LIGHTER }
@Serializable
data class DropOption(val loadGrams: Int?, val reps: Int, val sets: Int)
@Serializable
data class DropQuestion(val keep: DropOption, val lighter: DropOption)

/** The session retains the answer even if the owner later swaps this exercise. */
@Serializable
data class DropAnswer(val at: SetPosition, val exerciseId: String, val question: DropQuestion, val choice: DropChoice)

enum class DeloadCause { HARD_SETS_AND_REGRESSIONS, TRAINING_WEEKS }
@Serializable
data class DeloadOffer(val afterSessionId: Long, val cause: DeloadCause)
