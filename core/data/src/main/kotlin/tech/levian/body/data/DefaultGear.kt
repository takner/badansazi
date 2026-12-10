package tech.levian.body.data

import android.content.Context
import tech.levian.body.engine.EngineConfig
import tech.levian.body.model.Equipment
import tech.levian.body.model.LoadType

/** Start with the bar or the first increment. The owner supplies the station's actual range. */
internal fun defaultGear(context: Context, data: TrainingData): List<Equipment> {
    val names = context.resources.getStringArray(R.array.equipment_names).associate {
        it.substringBefore('|') to it.substringAfter('|')
    }
    val loaded = data.exercises.associate { it.equipmentType to it.loadType }
    return names.map { (type, name) ->
        val step = when (type) {
            "barbell", "dumbbell" -> EngineConfig.freeWeightStepGrams
            in loaded -> EngineConfig.machineStepGrams
            else -> 0
        }
        val bar = EngineConfig.barGrams.takeIf { type == "barbell" }
        val min = bar ?: if (type == "dumbbell") step else 0
        val max = when {
            type == "dumbbell" -> EngineConfig.dumbbellMaxGrams
            type == "barbell" || type == "smith" -> EngineConfig.barbellMaxGrams
            loaded[type] == LoadType.PLATES_ADDED -> EngineConfig.plateMaxGrams
            loaded[type] == LoadType.BODYWEIGHT -> EngineConfig.addedBodyweightMaxGrams
            type in loaded -> EngineConfig.stackMaxGrams
            else -> 0
        }
        Equipment(type, type, name, true, step, min, max, bar)
    }
}
