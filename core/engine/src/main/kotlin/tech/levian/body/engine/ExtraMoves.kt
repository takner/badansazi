package tech.levian.body.engine

import tech.levian.body.model.*
import tech.levian.body.model.BodyMuscle.*
import tech.levian.body.engine.EngineConfig as Config

internal val homeGroups = listOf(
    listOf("chin_tuck", "wall_slide"), listOf("cat_cow"),
    listOf("plank", "side_plank", "dead_bug", "curl_up"),
    listOf("bird_dog", "prone_y_lift"), listOf("quad_set", "straight_leg_raise"),
    listOf("lying_hamstring_stretch", "childs_pose", "lying_chest_opener"),
)

// With both amounts present seconds means the hold per repetition.
internal fun drill(id: String, move: String, kind: ExtraKind, step: Int = 1): Extra {
    val block = Extra(id, kind, move, Config.extraSets, perSide = false, step = step)
    return when (move) {
        "plank" -> block.copy(seconds = Config.plankSeconds[step - 1])
        "side_plank" -> block.copy(seconds = Config.sidePlankSeconds[step - 1], perSide = true)
        "dead_bug", "bird_dog", "curl_up" -> block.copy(reps = Config.coreReps[step - 1], perSide = move != "curl_up")
        "prone_y_lift", "straight_leg_raise" -> block.copy(reps = Config.raisedLimbReps[step - 1], perSide = move == "straight_leg_raise")
        "quad_set" -> block.copy(reps = Config.quadReps, seconds = Config.quadHold, perSide = true)
        "lying_hamstring_stretch", "lying_chest_opener", "childs_pose" ->
            block.copy(seconds = Config.extraSeconds, perSide = move != "childs_pose")
        "post_chest_stretch" -> block.copy(sets = 1, seconds = Config.postureStretch, perSide = true)
        "chin_tuck", "scapular_squeeze" -> block.copy(sets = 1, reps = Config.postureReps, seconds = Config.postureHold)
        "wall_slide", "cat_cow" -> block.copy(sets = 1, reps = Config.postureReps)
        "seated_thoracic_extension" -> block.copy(sets = 1, reps = Config.thoracicReps)
        else -> error("Unknown drill")
    }
}

internal fun conflicts(move: String, ex: Exercise): Boolean {
    val upper = ex.muscle in setOf(CHEST, UPPER_CHEST, FRONT_DELT, LATS, UPPER_BACK, REAR_DELT)
    val pressOrPull = upper || ex.id.contains("press") || ex.id.contains("pull")
    return when (move) {
        "chin_tuck" -> ex.muscle == TRAPS || TRAPS in ex.helpers
        "scapular_squeeze", "wall_slide" -> pressOrPull || ex.muscle == SIDE_DELT || ex.muscle == TRAPS
        "seated_thoracic_extension" -> pressOrPull || ex.muscle in setOf(UPPER_ABS, LOWER_ABS, OBLIQUES, LOWER_BACK)
        "post_chest_stretch" -> ex.id.contains("press") || ex.muscle in setOf(CHEST, UPPER_CHEST, FRONT_DELT)
        else -> true
    }
}
