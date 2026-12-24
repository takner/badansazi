package java.time.temporal

import java.time.*

object TemporalAdjusters {
    fun previousOrSame(day: DayOfWeek): dynamic =
        joda.TemporalAdjusters.previousOrSame(joda.DayOfWeek.of(day.ordinal + 1))
}
enum class ChronoUnit {
    DAYS;
    fun between(from: LocalDate, to: LocalDate) = to.toEpochDay() - from.toEpochDay()
}
