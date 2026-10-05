package de.solidblocks.syft.spdx

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

internal const val SPDX_NONE = "NONE"

internal const val SPDX_NO_ASSERTION = "NOASSERTION"

internal abstract class SpdxSentinelSerializer<T : Any>(
    serialName: String,
    private val none: T,
    private val noAssertion: T,
    private val wrap: (String) -> T,
    private val rawOf: (T) -> String,
) : KSerializer<T> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor(serialName, PrimitiveKind.STRING)

    override fun serialize(
        encoder: Encoder,
        value: T,
    ) = encoder.encodeString(rawOf(value))

    override fun deserialize(decoder: Decoder): T =
        when (val raw = decoder.decodeString()) {
            SPDX_NONE -> none
            SPDX_NO_ASSERTION -> noAssertion
            else -> wrap(raw)
        }
}

@Serializable(with = SpdxLicenseExpressionSerializer::class)
sealed interface SpdxLicenseExpression {
    val raw: String

    data object None : SpdxLicenseExpression {
        override val raw = SPDX_NONE
    }

    data object NoAssertion : SpdxLicenseExpression {
        override val raw = SPDX_NO_ASSERTION
    }

    @JvmInline
    value class Expression(
        override val raw: String,
    ) : SpdxLicenseExpression {
        val singleLicenseId: SpdxLicenseId?
            get() = if (raw.none { it.isWhitespace() || it == '(' }) SpdxLicenseId(raw) else null
    }
}

internal object SpdxLicenseExpressionSerializer : SpdxSentinelSerializer<SpdxLicenseExpression>(
    "SpdxLicenseExpression",
    SpdxLicenseExpression.None,
    SpdxLicenseExpression.NoAssertion,
    { SpdxLicenseExpression.Expression(it) },
    { it.raw },
)

@Serializable(with = SpdxDownloadLocationSerializer::class)
sealed interface SpdxDownloadLocation {
    val raw: String

    data object None : SpdxDownloadLocation {
        override val raw = SPDX_NONE
    }

    data object NoAssertion : SpdxDownloadLocation {
        override val raw = SPDX_NO_ASSERTION
    }

    @JvmInline
    value class Location(
        override val raw: String,
    ) : SpdxDownloadLocation
}

internal object SpdxDownloadLocationSerializer : SpdxSentinelSerializer<SpdxDownloadLocation>(
    "SpdxDownloadLocation",
    SpdxDownloadLocation.None,
    SpdxDownloadLocation.NoAssertion,
    { SpdxDownloadLocation.Location(it) },
    { it.raw },
)

@Serializable(with = SpdxCopyrightTextSerializer::class)
sealed interface SpdxCopyrightText {
    val raw: String

    data object None : SpdxCopyrightText {
        override val raw = SPDX_NONE
    }

    data object NoAssertion : SpdxCopyrightText {
        override val raw = SPDX_NO_ASSERTION
    }

    @JvmInline
    value class Text(
        override val raw: String,
    ) : SpdxCopyrightText
}

internal object SpdxCopyrightTextSerializer : SpdxSentinelSerializer<SpdxCopyrightText>(
    "SpdxCopyrightText",
    SpdxCopyrightText.None,
    SpdxCopyrightText.NoAssertion,
    { SpdxCopyrightText.Text(it) },
    { it.raw },
)
