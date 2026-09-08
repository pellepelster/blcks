package de.solidblocks.syft

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException

/**
 * Reads and writes an [Instant] as an ISO-8601 timestamp.
 *
 * SPDX asks for UTC (`2026-09-04T18:03:33Z`). A timestamp with a different offset is also read, and
 * is moved to UTC, because tools write one.
 */
object InstantSerializer : KSerializer<Instant> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("java.time.Instant", PrimitiveKind.STRING)

    override fun serialize(
        encoder: Encoder,
        value: Instant,
    ) = encoder.encodeString(value.toString())

    override fun deserialize(decoder: Decoder): Instant {
        val raw = decoder.decodeString()
        return try {
            Instant.parse(raw)
        } catch (e: DateTimeParseException) {
            try {
                OffsetDateTime.parse(raw).toInstant()
            } catch (_: DateTimeParseException) {
                throw SerializationException("not an ISO-8601 timestamp: '$raw'", e)
            }
        }
    }
}

/**
 * Reads and writes an [OffsetDateTime] as an ISO-8601 timestamp.
 *
 * CycloneDX keeps the offset that the producer wrote (`2026-09-04T20:03:12+02:00`), thus the offset
 * is kept here too.
 */
object OffsetDateTimeSerializer : KSerializer<OffsetDateTime> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("java.time.OffsetDateTime", PrimitiveKind.STRING)

    override fun serialize(
        encoder: Encoder,
        value: OffsetDateTime,
    ) = encoder.encodeString(value.toString())

    override fun deserialize(decoder: Decoder): OffsetDateTime {
        val raw = decoder.decodeString()
        return try {
            OffsetDateTime.parse(raw)
        } catch (e: DateTimeParseException) {
            throw SerializationException("not an ISO-8601 timestamp with an offset: '$raw'", e)
        }
    }
}

/**
 * Reads and writes an enum whose wire values changed their spelling between specification versions.
 *
 * The comparison ignores letter case and makes no difference between `-` and `_`, thus
 * `PACKAGE-MANAGER` and `PACKAGE_MANAGER` both give the same constant. An unknown value is an error,
 * because the specification gives a closed list for these fields.
 */
internal abstract class TolerantEnumSerializer<E : Enum<E>>(
    serialName: String,
    private val entries: List<E>,
    private val rawOf: (E) -> String,
) : KSerializer<E> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor(serialName, PrimitiveKind.STRING)

    private val byKey = entries.associateBy { normalize(rawOf(it)) }

    override fun serialize(
        encoder: Encoder,
        value: E,
    ) = encoder.encodeString(rawOf(value))

    override fun deserialize(decoder: Decoder): E {
        val raw = decoder.decodeString()
        return byKey[normalize(raw)]
            ?: throw SerializationException(
                "${descriptor.serialName} has no value '$raw', it accepts ${entries.joinToString { rawOf(it) }}",
            )
    }

    private companion object {
        fun normalize(value: String) = value.uppercase().replace('_', '-')
    }
}
