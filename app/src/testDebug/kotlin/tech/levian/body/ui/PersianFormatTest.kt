package tech.levian.body.ui

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tech.levian.body.model.DumbbellEntryMode
import tech.levian.body.model.LoadType
import tech.levian.body.ui.format.*

class PersianFormatTest {
    @Test fun convertsLatinAndArabicDigitsToPersian() {
        assertEquals("۲۲٫۵", toPersianDigits("22.5"))
        assertEquals("۰۱۲۳۴۵۶۷۸۹", toPersianDigits("0123456789"))
        assertEquals("۵۰", toPersianDigits("٥٠"))
    }

    @Test fun formatsWeightsWithoutTrailingZerosAndSignedForBodyweight() {
        assertEquals("۷۰", formatWeightKg(70_000))
        assertEquals("۲۲٫۵", formatWeightKg(22_500))
        assertEquals("۱۲٫۲۵", formatWeightKg(12_250))
        assertEquals("\u2066+۵\u2069", formatWeightKg(5_000, showPlusSign = true))
        assertEquals("\u2066−۲۰\u2069", formatWeightKg(-20_000, showPlusSign = true))
        assertEquals("۰", formatWeightKg(0, showPlusSign = true))
    }

    @Test fun parsesPersianAndLatinNumericInputs() {
        assertEquals(52_500, parseWeightInputToGrams("۵۲٫۵"))
        assertEquals(52_500, parseWeightInputToGrams("52.5"))
        assertEquals(52_500, parseWeightInputToGrams("۵۲/۵"))
        assertEquals(52_500, parseWeightInputToGrams("52,5"))
        assertEquals(-20_000, parseWeightInputToGrams("-20", allowNegative = true))
        assertEquals(-20_000, parseWeightInputToGrams("−۲۰", allowNegative = true))
        assertEquals(-20_000, parseWeightInputToGrams(formatWeightKg(-20_000), allowNegative = true))
        assertNull(parseWeightInputToGrams("-20", allowNegative = false))
        assertNull(parseWeightInputToGrams(""))
        assertNull(parseWeightInputToGrams("abc"))
    }

    @Test fun dumbbellEntryModeRespectsSingleImplement() {
        assertEquals(
            25_000,
            displayGramsForMode(12_500, LoadType.PER_HAND, implementCount = 2, DumbbellEntryMode.BOTH_HANDS),
        )
        assertEquals(
            12_500,
            displayGramsForMode(12_500, LoadType.PER_HAND, implementCount = 1, DumbbellEntryMode.BOTH_HANDS),
        )
        assertEquals(
            12_500,
            storageGramsFromDisplay(25_000, LoadType.PER_HAND, implementCount = 2, DumbbellEntryMode.BOTH_HANDS),
        )
        assertEquals(
            25_000,
            storageGramsFromDisplay(25_000, LoadType.PER_HAND, implementCount = 1, DumbbellEntryMode.BOTH_HANDS),
        )
    }

    @Test fun formatsDurationAndClusterPatternInLtrIsolation() {
        assertEquals("\u2066۰۱:۳۰\u2069", formatDurationMmSs(90))
        assertEquals("\u2066۰۰:۲۰\u2069", formatDurationMmSs(20))
        assertEquals("\u2066۰۰:۰۰\u2069", formatDurationMmSs(-5))
        assertEquals("\u2066۲+۲+۱\u2069", formatClusterReps(listOf(2, 2, 1)))
    }

    @Test fun convertsGregorianDatesToPersianJalaliAccurately() {
        assertEquals("۱۹ آذر ۱۴۰۵", formatJalaliDate(LocalDate.of(2026, 12, 10)))
        assertEquals("۳۰ اسفند ۱۴۰۳", formatJalaliDate(LocalDate.of(2025, 3, 20)))
        assertEquals("۱ فروردین ۱۴۰۴", formatJalaliDate(LocalDate.of(2025, 3, 21)))
        assertEquals("۱۹ آذر ۱۴۰۵ · ۱۸:۰۰", formatJalaliDateTime(Instant.parse("2026-12-10T18:00:00Z"), ZoneOffset.UTC))
    }

    @Test fun formatsFileSizesInPersian() {
        assertEquals("۵۱۲ کیلوبایت", formatFileSize(512 * 1024L))
        assertEquals("۱۸٫۵ مگابایت", formatFileSize((18.5 * 1024 * 1024).toLong()))
        assertEquals("۱۰ مگابایت", formatFileSize(10L * 1024 * 1024))
    }
}
