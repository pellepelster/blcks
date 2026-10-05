package de.solidblocks.syft.spdx

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

@Serializable(with = SpdxActorSerializer::class)
sealed interface SpdxActor {
    val raw: String

    val displayName: String?
        get() =
            when (this) {
                is NoAssertion -> null
                is Person -> if (email == null) name else "$name <$email>"
                is Organization -> if (email == null) name else "$name <$email>"
                is Tool -> identifier
            }

    data object NoAssertion : SpdxActor {
        override val raw = SPDX_NO_ASSERTION
    }

    data class Person(
        val name: String,
        val email: String? = null,
    ) : SpdxActor {
        override val raw get() = format("Person", name, email)
    }

    data class Organization(
        val name: String,
        val email: String? = null,
    ) : SpdxActor {
        override val raw get() = format("Organization", name, email)
    }

    data class Tool(
        val identifier: String,
    ) : SpdxActor {
        override val raw get() = "Tool: $identifier"
    }

    companion object {
        internal fun format(
            prefix: String,
            name: String,
            email: String?,
        ) = if (email == null) "$prefix: $name" else "$prefix: $name ($email)"
    }
}

internal object SpdxActorSerializer : KSerializer<SpdxActor> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("SpdxActor", PrimitiveKind.STRING)

    private val prefixed = Regex("""^(Person|Organization|Tool):\s*(.*)$""", RegexOption.DOT_MATCHES_ALL)
    private val withEmail = Regex("""^(.*?)\s*\(([^()]*)\)$""", RegexOption.DOT_MATCHES_ALL)

    override fun serialize(
        encoder: Encoder,
        value: SpdxActor,
    ) = encoder.encodeString(value.raw)

    override fun deserialize(decoder: Decoder): SpdxActor {
        val raw = decoder.decodeString()
        if (raw == SPDX_NO_ASSERTION) return SpdxActor.NoAssertion

        val match =
            prefixed.matchEntire(raw.trim())
                ?: throw SerializationException(
                    "not an SPDX actor, it must be '$SPDX_NO_ASSERTION' or start with " +
                        "'Person:', 'Organization:' or 'Tool:': '$raw'",
                )

        val (prefix, rest) = match.destructured
        if (prefix == "Tool") return SpdxActor.Tool(rest.trim())

        val email = withEmail.matchEntire(rest.trim())
        val name = email?.groupValues?.get(1)?.trim() ?: rest.trim()
        val address =
            email
                ?.groupValues
                ?.get(2)
                ?.trim()
                ?.ifEmpty { null }

        return if (prefix == "Person") SpdxActor.Person(name, address) else SpdxActor.Organization(name, address)
    }
}
