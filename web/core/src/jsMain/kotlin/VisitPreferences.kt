package tech.levian.body.data

import java.time.DayOfWeek
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import tech.levian.body.model.*

/** Optional web fields inside the existing synced and backed-up style JSON.
 * Merely opening an older profile never writes it or changes its schedule. */
@Serializable
internal data class VisitPreferences(
    val freeDay: DayOfWeek? = null,
    val automatic: Boolean = false,
    val preferredLifts: Map<MusclePart, String> = emptyMap(),
    // Earlier clients deleted the priority on Off. Absence alone cannot opt in.
    val programDefaults: Boolean = false,
)

internal fun GymStore.visitPreferences(): VisitPreferences {
    val style = profile().trainingStyle ?: return VisitPreferences()
    val saved = storage.parseToJsonElement(style).jsonObject["visitPreferences"] as? JsonObject
        ?: return VisitPreferences()
    val day = DayOfWeek.values().firstOrNull { saved["freeDay"] == JsonPrimitive(it.name) }
    val lifts = saved["preferredLifts"] as? JsonObject
    val known = buildMap {
        for (part in MusclePart.entries) {
            val value = lifts?.get(part.name) as? JsonPrimitive ?: continue
            if (value.isString && data.exercises.any { it.id == value.content &&
                    it.muscle == part.parent && part in it.parts }) put(part, value.content)
        }
    }
    return VisitPreferences(day, saved["automatic"] == JsonPrimitive(true), known,
        saved["programDefaults"] == JsonPrimitive(true))
}

internal fun GymStore.savePreferences(value: VisitPreferences) {
    val current = profile()
    val style = storage.parseToJsonElement(requireNotNull(current.trainingStyle)).jsonObject
    val updated = JsonObject(style + ("visitPreferences" to storage.encodeToJsonElement(value)))
    dao.put(current.copy(trainingStyle = updated.toString()))
}

internal fun ActiveSession.swapParts(store: GymStore): Set<MusclePart> {
    val slot = currentSlot ?: return emptySet()
    if (slot.reason.code != ReasonCode.SUBSTITUTED || target == null || awaitingPainDecision) return emptySet()
    val lift = slot.exercise
    val day = store.swapDay(store.inputs()) ?: return emptySet()
    if (day.fitSwap(preview.slots, slot, records, position)?.plannedSets != slot.plannedSets) return emptySet()
    return lift.parts.filterTo(mutableSetOf()) { it.parent == lift.muscle }
}
