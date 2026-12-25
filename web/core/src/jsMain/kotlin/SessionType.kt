package tech.levian.body.model

import kotlinx.serialization.Serializable

/** The web database can also contain muscle days. Preserve the split wire names and order. */
@Serializable
enum class SessionType { UPPER_A, LOWER_A, UPPER_B, LOWER_B, MUSCLE_DAY }

enum class WarmupActivity { TREADMILL_WALK, STATIONARY_BIKE, ELLIPTICAL, STANDING_MARCH }
