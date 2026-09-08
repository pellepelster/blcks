package de.solidblocks.syft.spdx

import de.solidblocks.syft.TolerantEnumSerializer
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/**
 * The hash algorithm of a checksum.
 *
 * The list is the closed list of SPDX 2.3. A file must carry at least a [SHA1] checksum.
 */
@Serializable(with = SpdxChecksumAlgorithmSerializer::class)
enum class SpdxChecksumAlgorithm(
    val raw: String,
) {
    SHA1("SHA1"),
    SHA224("SHA224"),
    SHA256("SHA256"),
    SHA384("SHA384"),
    SHA512("SHA512"),
    SHA3_256("SHA3-256"),
    SHA3_384("SHA3-384"),
    SHA3_512("SHA3-512"),
    MD2("MD2"),
    MD4("MD4"),
    MD5("MD5"),
    MD6("MD6"),
    BLAKE2B_256("BLAKE2b-256"),
    BLAKE2B_384("BLAKE2b-384"),
    BLAKE2B_512("BLAKE2b-512"),
    BLAKE3("BLAKE3"),
    ADLER32("ADLER32"),
}

internal object SpdxChecksumAlgorithmSerializer : TolerantEnumSerializer<SpdxChecksumAlgorithm>(
    "SpdxChecksumAlgorithm",
    SpdxChecksumAlgorithm.entries,
    { it.raw },
)

/** The kind of content of a file. A file can carry more than one of these. */
@Serializable(with = SpdxFileTypeSerializer::class)
enum class SpdxFileType(
    val raw: String,
) {
    SOURCE("SOURCE"),
    BINARY("BINARY"),
    ARCHIVE("ARCHIVE"),
    APPLICATION("APPLICATION"),
    AUDIO("AUDIO"),
    IMAGE("IMAGE"),
    TEXT("TEXT"),
    VIDEO("VIDEO"),
    DOCUMENTATION("DOCUMENTATION"),
    SPDX("SPDX"),
    OTHER("OTHER"),
}

internal object SpdxFileTypeSerializer : TolerantEnumSerializer<SpdxFileType>(
    "SpdxFileType",
    SpdxFileType.entries,
    { it.raw },
)

/**
 * What a package is used for.
 *
 * SPDX 2.3 added the field. Older documents do not have it, thus the field is optional.
 */
@Serializable(with = SpdxPackagePurposeSerializer::class)
enum class SpdxPackagePurpose(
    val raw: String,
) {
    APPLICATION("APPLICATION"),
    FRAMEWORK("FRAMEWORK"),
    LIBRARY("LIBRARY"),
    CONTAINER("CONTAINER"),
    OPERATING_SYSTEM("OPERATING_SYSTEM"),
    DEVICE("DEVICE"),
    FIRMWARE("FIRMWARE"),
    SOURCE("SOURCE"),
    ARCHIVE("ARCHIVE"),
    FILE("FILE"),
    INSTALL("INSTALL"),
    OTHER("OTHER"),
}

internal object SpdxPackagePurposeSerializer : TolerantEnumSerializer<SpdxPackagePurpose>(
    "SpdxPackagePurpose",
    SpdxPackagePurpose.entries,
    { it.raw },
)

/** Why an annotation was written. */
@Serializable(with = SpdxAnnotationTypeSerializer::class)
enum class SpdxAnnotationType(
    val raw: String,
) {
    REVIEW("REVIEW"),
    OTHER("OTHER"),
}

internal object SpdxAnnotationTypeSerializer : TolerantEnumSerializer<SpdxAnnotationType>(
    "SpdxAnnotationType",
    SpdxAnnotationType.entries,
    { it.raw },
)

/**
 * The group that an external reference belongs to.
 *
 * The group decides which [SpdxReferenceType] values are permitted. SPDX 2.2 wrote the two long
 * names with `_`, SPDX 2.3 writes them with `-`, and this module reads both.
 */
@Serializable(with = SpdxReferenceCategorySerializer::class)
enum class SpdxReferenceCategory(
    val raw: String,
) {
    /** Points to a vulnerability database, for example a CPE name. */
    SECURITY("SECURITY"),

    /** Points to a package manager, for example a purl or a Maven coordinate. */
    PACKAGE_MANAGER("PACKAGE-MANAGER"),

    /** Points to an identifier that stays valid, for example a Software Heritage identifier. */
    PERSISTENT_ID("PERSISTENT-ID"),

    /** Any other reference. The type is then free text. */
    OTHER("OTHER"),
}

internal object SpdxReferenceCategorySerializer : TolerantEnumSerializer<SpdxReferenceCategory>(
    "SpdxReferenceCategory",
    SpdxReferenceCategory.entries,
    { it.raw },
)

/**
 * The type of an external reference, for example `cpe23Type` or `purl`.
 *
 * The specification gives a list for each category, but it also permits free text for the `OTHER`
 * category. The known types are objects, and every other value becomes [Other], thus a document with
 * a type that this module does not know still parses.
 */
@Serializable(with = SpdxReferenceTypeSerializer::class)
sealed interface SpdxReferenceType {
    /** The value as the document holds it. */
    val raw: String

    /** A CPE name in the 2.2 URI binding. */
    data object Cpe22 : SpdxReferenceType {
        override val raw = "cpe22Type"
    }

    /** A CPE name in the 2.3 formatted string binding. This is what Syft writes. */
    data object Cpe23 : SpdxReferenceType {
        override val raw = "cpe23Type"
    }

    /** A link to a security advisory. */
    data object Advisory : SpdxReferenceType {
        override val raw = "advisory"
    }

    /** A link to a patch that fixes a vulnerability. */
    data object Fix : SpdxReferenceType {
        override val raw = "fix"
    }

    /** A link to a page about a vulnerability. */
    data object Url : SpdxReferenceType {
        override val raw = "url"
    }

    /** A SWID tag. */
    data object Swid : SpdxReferenceType {
        override val raw = "swid"
    }

    /** A package URL. */
    data object Purl : SpdxReferenceType {
        override val raw = "purl"
    }

    /** A Maven Central coordinate. */
    data object MavenCentral : SpdxReferenceType {
        override val raw = "maven-central"
    }

    /** An npm package name and version. */
    data object Npm : SpdxReferenceType {
        override val raw = "npm"
    }

    /** A NuGet package name and version. */
    data object NuGet : SpdxReferenceType {
        override val raw = "nuget"
    }

    /** A Bower package name and version. */
    data object Bower : SpdxReferenceType {
        override val raw = "bower"
    }

    /** A Software Heritage persistent identifier. */
    data object SoftwareHeritage : SpdxReferenceType {
        override val raw = "swh"
    }

    /** A Git object identifier. */
    data object GitOid : SpdxReferenceType {
        override val raw = "gitoid"
    }

    /** A type that this module does not know. */
    @JvmInline
    value class Other(
        override val raw: String,
    ) : SpdxReferenceType

    companion object {
        /** The types that this module knows by name. */
        val known: List<SpdxReferenceType> =
            listOf(Cpe22, Cpe23, Advisory, Fix, Url, Swid, Purl, MavenCentral, Npm, NuGet, Bower, SoftwareHeritage, GitOid)

        /** Returns the known type for [raw], or [Other]. */
        fun of(raw: String): SpdxReferenceType = known.firstOrNull { it.raw == raw } ?: Other(raw)
    }
}

internal object SpdxReferenceTypeSerializer : KSerializer<SpdxReferenceType> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("SpdxReferenceType", PrimitiveKind.STRING)

    override fun serialize(
        encoder: Encoder,
        value: SpdxReferenceType,
    ) = encoder.encodeString(value.raw)

    override fun deserialize(decoder: Decoder) = SpdxReferenceType.of(decoder.decodeString())
}

/**
 * How two SPDX elements relate to each other.
 *
 * The list is the closed list of SPDX 2.3. Syft writes [DESCRIBES] for the scanned thing,
 * [CONTAINS] for a package and its files, [DEPENDENCY_OF] for a dependency, and [OTHER] with a
 * comment for evidence.
 */
@Serializable(with = SpdxRelationshipTypeSerializer::class)
enum class SpdxRelationshipType(
    val raw: String,
) {
    DESCRIBES("DESCRIBES"),
    DESCRIBED_BY("DESCRIBED_BY"),
    CONTAINS("CONTAINS"),
    CONTAINED_BY("CONTAINED_BY"),
    DEPENDS_ON("DEPENDS_ON"),
    DEPENDENCY_OF("DEPENDENCY_OF"),
    DEPENDENCY_MANIFEST_OF("DEPENDENCY_MANIFEST_OF"),
    BUILD_DEPENDENCY_OF("BUILD_DEPENDENCY_OF"),
    DEV_DEPENDENCY_OF("DEV_DEPENDENCY_OF"),
    OPTIONAL_DEPENDENCY_OF("OPTIONAL_DEPENDENCY_OF"),
    PROVIDED_DEPENDENCY_OF("PROVIDED_DEPENDENCY_OF"),
    TEST_DEPENDENCY_OF("TEST_DEPENDENCY_OF"),
    RUNTIME_DEPENDENCY_OF("RUNTIME_DEPENDENCY_OF"),
    EXAMPLE_OF("EXAMPLE_OF"),
    GENERATES("GENERATES"),
    GENERATED_FROM("GENERATED_FROM"),
    ANCESTOR_OF("ANCESTOR_OF"),
    DESCENDANT_OF("DESCENDANT_OF"),
    VARIANT_OF("VARIANT_OF"),
    DISTRIBUTION_ARTIFACT("DISTRIBUTION_ARTIFACT"),
    PATCH_FOR("PATCH_FOR"),
    PATCH_APPLIED("PATCH_APPLIED"),
    COPY_OF("COPY_OF"),
    FILE_ADDED("FILE_ADDED"),
    FILE_DELETED("FILE_DELETED"),
    FILE_MODIFIED("FILE_MODIFIED"),
    EXPANDED_FROM_ARCHIVE("EXPANDED_FROM_ARCHIVE"),
    DYNAMIC_LINK("DYNAMIC_LINK"),
    STATIC_LINK("STATIC_LINK"),
    DATA_FILE_OF("DATA_FILE_OF"),
    TEST_CASE_OF("TEST_CASE_OF"),
    BUILD_TOOL_OF("BUILD_TOOL_OF"),
    DEV_TOOL_OF("DEV_TOOL_OF"),
    TEST_OF("TEST_OF"),
    TEST_TOOL_OF("TEST_TOOL_OF"),
    DOCUMENTATION_OF("DOCUMENTATION_OF"),
    OPTIONAL_COMPONENT_OF("OPTIONAL_COMPONENT_OF"),
    METAFILE_OF("METAFILE_OF"),
    PACKAGE_OF("PACKAGE_OF"),
    AMENDS("AMENDS"),
    PREREQUISITE_FOR("PREREQUISITE_FOR"),
    HAS_PREREQUISITE("HAS_PREREQUISITE"),
    REQUIREMENT_DESCRIPTION_FOR("REQUIREMENT_DESCRIPTION_FOR"),
    SPECIFICATION_FOR("SPECIFICATION_FOR"),
    OTHER("OTHER"),
}

internal object SpdxRelationshipTypeSerializer : TolerantEnumSerializer<SpdxRelationshipType>(
    "SpdxRelationshipType",
    SpdxRelationshipType.entries,
    { it.raw },
)
