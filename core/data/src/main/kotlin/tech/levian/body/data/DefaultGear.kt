package tech.levian.body.data

import android.content.Context
import tech.levian.body.engine.EngineConfig
import tech.levian.body.model.Equipment

/** Start with the bar or the first increment. The owner supplies the station's actual range. */
internal fun defaultGear(context: Context, data: TrainingData): List<Equipment> {
    val names = context.resources.getStringArray(R.array.equipment_names).associate {
        it.substringBefore('|') to it.substringAfter('|')
    }
    val loaded = data.exercises.map { it.equipmentType }.toSet()
    return names.map { (type, name) ->
        val step = when (type) {
            "barbell", "dumbbell" -> EngineConfig.freeWeightStepGrams
            in loaded -> EngineConfig.machineStepGrams
            else -> 0
        }
        val bar = EngineConfig.barGrams.takeIf { type == "barbell" }
        val min = bar ?: if (type == "dumbbell") step else 0
        Equipment(type, type, name, true, step, min, min + step, bar)
    }
}
