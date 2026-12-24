package java.time

internal val joda: dynamic = js("require('@js-joda/core')")
private val zones: dynamic = js("require('@js-joda/timezone')")

// Use value equality even when the underlying JS objects have different identities.
abstract class Temporal<T : Temporal<T>>(internal val value: dynamic) : Comparable<T> {
    override fun compareTo(other: T): Int = value.compareTo(other.value)
    override fun toString(): String = value.toString()
    override fun equals(other: Any?): Boolean = other is Temporal<*> && value.equals(other.value)
    override fun hashCode() = toString().hashCode()
}

class Instant(value: dynamic) : Temporal<Instant>(value) {
    fun plus(duration: Duration) = Instant(value.plus(duration.value))
    fun minus(duration: Duration) = Instant(value.minus(duration.value))
    fun plusSeconds(n: Long) = Instant(value.plusSeconds(n.toDouble()))
    fun minusSeconds(n: Long) = plusSeconds(-n)
    fun plusMillis(n: Long) = Instant(value.plusMillis(n.toDouble()))
    fun minusMillis(n: Long) = plusMillis(-n)
    fun plusNanos(n: Long) = Instant(value.plusNanos(n.toDouble()))
    fun atZone(zone: ZoneId) = ZonedDateTime(value.atZone(zone.raw), zone)
    fun toEpochMilli() = (value.toEpochMilli() as Double).toLong()
    companion object {
        fun parse(text: String?) = Instant(joda.Instant.parse(requireNotNull(text)))
        fun now() = Instant(joda.Instant.now())
        val EPOCH get() = Instant(joda.Instant.EPOCH)
    }
}

class Duration(value: dynamic) : Temporal<Duration>(value) {
    val seconds get() = (value.seconds() as Double).toLong()
    fun toMillis() = (value.toMillis() as Double).toLong()
    fun toDays() = seconds / 86400
    companion object {
        fun between(start: Instant, end: Instant) = Duration(joda.Duration.between(start.value, end.value))
        fun ofHours(n: Long) = Duration(joda.Duration.ofHours(n.toDouble()))
        fun ofDays(n: Long) = Duration(joda.Duration.ofDays(n.toDouble()))
        fun ofMinutes(n: Long) = Duration(joda.Duration.ofMinutes(n.toDouble()))
        fun ofSeconds(n: Long) = Duration(joda.Duration.ofSeconds(n.toDouble()))
    }
}

enum class DayOfWeek { MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY, SATURDAY, SUNDAY }

class LocalDate(value: dynamic) : Temporal<LocalDate>(value) {
    val dayOfWeek get() = DayOfWeek.entries[(value.dayOfWeek().value() as Int) - 1]
    fun with(adjuster: dynamic) = LocalDate(value.with(adjuster))
    fun toEpochDay() = (value.toEpochDay() as Double).toLong()
    fun plusDays(days: Long) = LocalDate(value.plusDays(days.toDouble()))
    fun minusDays(days: Long) = plusDays(-days)
    fun plusWeeks(weeks: Long) = LocalDate(value.plusWeeks(weeks.toDouble()))
    fun minusWeeks(weeks: Long) = plusWeeks(-weeks)
    fun atTime(time: LocalTime) = LocalDateTime(value.atTime(time.value))
    fun atTime(hour: Int, minute: Int) = atTime(LocalTime.of(hour, minute))
    fun atStartOfDay(zone: ZoneId) = ZonedDateTime(value.atStartOfDay(zone.raw), zone)
    companion object {
        fun parse(text: String) = LocalDate(joda.LocalDate.parse(text))
        val EPOCH get() = of(1970,1,1)
        fun of(y: Int, m: Int, d: Int) = LocalDate(joda.LocalDate.of(y, m, d))
        fun now(clock: Clock) = clock.instant().atZone(clock.zone).toLocalDate()
    }
}

class LocalTime(value: dynamic) : Temporal<LocalTime>(value) {
    fun toSecondOfDay(): Int = value.toSecondOfDay()
    fun plusHours(hours: Long) = LocalTime(value.plusHours(hours.toDouble()))
    fun minusHours(hours: Long) = plusHours(-hours)
    fun plusMinutes(minutes: Long) = LocalTime(value.plusMinutes(minutes.toDouble()))
    fun minusMinutes(minutes: Long) = plusMinutes(-minutes)
    companion object {
        fun of(h: Int, m: Int) = LocalTime(joda.LocalTime.of(h,m))
        fun parse(text: String) = LocalTime(joda.LocalTime.parse(text))
        fun now(clock: Clock) = clock.instant().atZone(clock.zone).toLocalTime()
        val NOON get() = of(12,0)
        val MIDNIGHT get() = of(0,0)
    }
}

class LocalDateTime(value: dynamic) : Temporal<LocalDateTime>(value) {
    fun atZone(zone: ZoneId) = ZonedDateTime(value.atZone(zone.raw), zone)
    fun toInstant(zone: ZoneId) = atZone(zone).toInstant()
    companion object { fun parse(text: String) = LocalDateTime(joda.LocalDateTime.parse(text)) }
}

class ZonedDateTime(value: dynamic, val zone: ZoneId) : Temporal<ZonedDateTime>(value) {
    companion object { fun now(clock: Clock) = clock.instant().atZone(clock.zone) }
    fun toInstant() = Instant(value.toInstant())
    fun toLocalDate() = LocalDate(value.toLocalDate())
    fun toLocalTime() = LocalTime(value.toLocalTime())
    fun toLocalDateTime() = LocalDateTime(value.toLocalDateTime())
    fun plus(duration: Duration) = ZonedDateTime(value.plus(duration.value), zone)
}

class ZoneId(val raw: dynamic) {
    companion object {
        fun of(id: String): ZoneId {
            zones
            return ZoneId(joda.ZoneId.of(id))
        }
        fun systemDefault() = of(js("Intl.DateTimeFormat().resolvedOptions().timeZone"))
    }
}
object ZoneOffset { val UTC get() = ZoneId.of("UTC") }

abstract class Clock {
    abstract fun instant(): Instant
    abstract fun getZone(): ZoneId
    abstract fun withZone(zone: ZoneId): Clock
    val zone get() = getZone()
    companion object {
        private fun clock(z: ZoneId, read: () -> Instant): Clock = object : Clock() {
            override fun instant() = read()
            override fun getZone() = z
            override fun withZone(zone: ZoneId) = clock(zone, read)
        }
        fun fixed(at: Instant, zone: ZoneId) = clock(zone) { at }
        fun system(zone: ZoneId) = clock(zone) { Instant.now() }
        fun offset(base: Clock, duration: Duration) = clock(base.zone) { base.instant().plus(duration) }
    }
}
