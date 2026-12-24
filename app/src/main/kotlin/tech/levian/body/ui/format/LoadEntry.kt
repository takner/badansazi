package tech.levian.body.ui.format

import kotlin.math.roundToInt
import tech.levian.body.model.*

/**
 * Converts stored grams into displayed grams according to DumbbellEntryMode (ONB-03).
 * Single-dumbbell lifts (implementCount == 1) always display one dumbbell in both modes.
 */
fun displayGramsForMode(
    storedGrams: Int,
    loadType: LoadType,
    implementCount: Int,
    dumbbellMode: DumbbellEntryMode,
): Int {
    return if (loadType == LoadType.PER_HAND && implementCount >= 2 && dumbbellMode == DumbbellEntryMode.BOTH_HANDS) {
        storedGrams * 2
    } else {
        storedGrams
    }
}

/** Converts user-entered display grams back into storage grams (always per hand for dumbbells). */
fun storageGramsFromDisplay(
    displayGrams: Int,
    loadType: LoadType,
    implementCount: Int,
    dumbbellMode: DumbbellEntryMode,
): Int {
    return if (loadType == LoadType.PER_HAND && implementCount >= 2 && dumbbellMode == DumbbellEntryMode.BOTH_HANDS) {
        (displayGrams / 2.0).roundToInt()
    } else {
        displayGrams
    }
}
