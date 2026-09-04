package de.solidblocks.syft.spdx

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/** The SPDX value for "this thing does not exist". */
internal const val SPDX_NONE = "NONE"

/** The SPDX value for "the producer makes no statement". */
internal const val SPDX_NO_ASSERTION = "NOASSERTION"

/**
 * Reads and writes a string field that also accepts the two SPDX sentinels `NONE` and `NOASSERTION`.
 *
 * SPDX puts the sentinels in the same field as the data, thus a plain `String` would let a caller
 * use `NOASSERTION` as if it were a license or a URL. The sealed types below keep the two apart.
 */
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

/**
 * A license field of a package, a file or a snippet.
 *
 * The value is an SPDX license expression such as `MIT` or `GPL-2.0-only OR MIT`, or one of the two
 * sentinels. Syft writes [NoAssertion] where it did not find a license.
 */
@Serializable(with = SpdxLicenseExpressionSerializer::class)
sealed interface SpdxLicenseExpression {
    /** The value as the document holds it. */
    val raw: String

    /** The thing has no license. */
    data object None : SpdxLicenseExpression {
        override val raw = SPDX_NONE
    }

    /** The producer makes no statement about the license. */
    data object NoAssertion : SpdxLicenseExpression {
        override val raw = SPDX_NO_ASSERTION
    }

    /** An SPDX license expression. */
    @JvmInline
    value class Expression(
        override val raw: String,
    ) : SpdxLicenseExpression {
        /**
         * The single license identifier of this expression, or `null` if the expression joins more
         * than one license with `AND`, `OR` or `WITH`.
         */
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

/**
 * The place a package was downloaded from.
 *
 * The value is a URL or a version control location as in the SPDX specification, or one of the two
 * sentinels. The field is mandatory in a package, thus the sentinels carry the missing value.
 */
@Serializable(with = SpdxDownloadLocationSerializer::class)
sealed interface SpdxDownloadLocation {
    /** The value as the document holds it. */
    val raw: String

    /** The package was not downloaded, for example because it was built in place. */
    data object None : SpdxDownloadLocation {
        override val raw = SPDX_NONE
    }

    /** The producer makes no statement about the download location. */
    data object NoAssertion : SpdxDownloadLocation {
        override val raw = SPDX_NO_ASSERTION
    }

    /** A URL or a version control location. */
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

/**
 * A copyright statement of a package, a file or a snippet.
 *
 * The value is free text, or one of the two sentinels.
 */
@Serializable(with = SpdxCopyrightTextSerializer::class)
sealed interface SpdxCopyrightText {
    /** The value as the document holds it. */
    val raw: String

    /** There is no copyright statement. */
    data object None : SpdxCopyrightText {
        override val raw = SPDX_NONE
    }

    /** The producer makes no statement about the copyright. */
    data object NoAssertion : SpdxCopyrightText {
        override val raw = SPDX_NO_ASSERTION
    }

    /** The copyright statement. */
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
