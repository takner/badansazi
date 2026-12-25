package tech.levian.body.model

import kotlinx.serialization.Serializable

/** Android exposes only the original four split types to its exhaustive UI. */
@Serializable
enum class SessionType { UPPER_A, LOWER_A, UPPER_B, LOWER_B }

enum class WarmupActivity { TREADMILL_WALK, STATIONARY_BIKE, STANDING_MARCH }
