package tech.levian.body.model

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.*
import kotlinx.serialization.encoding.*

internal abstract class TextSerializer<T>(name: String, private val parse: (String) -> T) : KSerializer<T> {
    override val descriptor = PrimitiveSerialDescriptor(name, PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: T) = encoder.encodeString(value.toString())
    override fun deserialize(decoder: Decoder): T = parse(decoder.decodeString())
}

internal object InstantText : TextSerializer<Instant>("Instant", Instant::parse)
internal object DateText : TextSerializer<LocalDate>("LocalDate", LocalDate::parse)
internal object TimeText : TextSerializer<LocalTime>("LocalTime", LocalTime::parse)
internal object RangeText : TextSerializer<IntRange>("IntRange", {
    it.substringBefore("..").toInt()..it.substringAfter("..").toInt()
})
