package de.solidblocks.syft.spdx

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/**
 * A person, an organization or a tool that SPDX names in a creator, a supplier, an originator or an
 * annotator field.
 *
 * SPDX writes these fields as one string with a prefix, for example
 * `Person: Michael Murphy (michael@mmurphy.dev)` or `Tool: syft-1.51.1`. This type keeps the prefix,
 * the name and the optional email address apart, thus a caller does not parse the string again.
 *
 * A supplier and an originator also accept [NoAssertion]. A creator and an annotator do not, but
 * this module reads the value in all four fields, because the grammar is the same.
 */
@Serializable(with = SpdxActorSerializer::class)
sealed interface SpdxActor {
    /** The value as the document holds it. */
    val raw: String

    /**
     * The actor as one line, without the prefix: `name <email>`, or `name` where there is no email
     * address. [NoAssertion] gives `null`.
     *
     * CycloneDX writes a person as free text in the same form, thus this value can be compared with
     * a CycloneDX `publisher`.
     */
    val displayName: String?
        get() =
            when (this) {
                is NoAssertion -> null
                is Person -> if (email == null) name else "$name <$email>"
                is Organization -> if (email == null) name else "$name <$email>"
                is Tool -> identifier
            }

    /** The producer makes no statement about the person or the organization. */
    data object NoAssertion : SpdxActor {
        override val raw = SPDX_NO_ASSERTION
    }

    /** A named person, with an optional email address. */
    data class Person(
        val name: String,
        val email: String? = null,
    ) : SpdxActor {
        override val raw get() = format("Person", name, email)
    }

    /** A named organization, with an optional email address. */
    data class Organization(
        val name: String,
        val email: String? = null,
    ) : SpdxActor {
        override val raw get() = format("Organization", name, email)
    }

    /**
     * The tool that wrote the document, for example `syft-1.51.1`.
     *
     * SPDX asks for the tool name and its version joined by `-`, but it does not say where the name
     * ends, thus [identifier] keeps the whole string.
     */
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
