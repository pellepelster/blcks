package de.solidblocks.syft.spdx

import de.solidblocks.syft.TolerantEnumSerializer
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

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

@Serializable(with = SpdxReferenceCategorySerializer::class)
enum class SpdxReferenceCategory(
    val raw: String,
) {
    SECURITY("SECURITY"),

    PACKAGE_MANAGER("PACKAGE-MANAGER"),

    PERSISTENT_ID("PERSISTENT-ID"),

    OTHER("OTHER"),
}

internal object SpdxReferenceCategorySerializer : TolerantEnumSerializer<SpdxReferenceCategory>(
    "SpdxReferenceCategory",
    SpdxReferenceCategory.entries,
    { it.raw },
)

@Serializable(with = SpdxReferenceTypeSerializer::class)
sealed interface SpdxReferenceType {
    val raw: String

    data object Cpe22 : SpdxReferenceType {
        override val raw = "cpe22Type"
    }

    data object Cpe23 : SpdxReferenceType {
        override val raw = "cpe23Type"
    }

    data object Advisory : SpdxReferenceType {
        override val raw = "advisory"
    }

    data object Fix : SpdxReferenceType {
        override val raw = "fix"
    }

    data object Url : SpdxReferenceType {
        override val raw = "url"
    }

    data object Swid : SpdxReferenceType {
        override val raw = "swid"
    }

    data object Purl : SpdxReferenceType {
        override val raw = "purl"
    }

    data object MavenCentral : SpdxReferenceType {
        override val raw = "maven-central"
    }

    data object Npm : SpdxReferenceType {
        override val raw = "npm"
    }

    data object NuGet : SpdxReferenceType {
        override val raw = "nuget"
    }

    data object Bower : SpdxReferenceType {
        override val raw = "bower"
    }

    data object SoftwareHeritage : SpdxReferenceType {
        override val raw = "swh"
    }

    data object GitOid : SpdxReferenceType {
        override val raw = "gitoid"
    }

    @JvmInline
    value class Other(
        override val raw: String,
    ) : SpdxReferenceType

    companion object {
        val known: List<SpdxReferenceType> =
            listOf(Cpe22, Cpe23, Advisory, Fix, Url, Swid, Purl, MavenCentral, Npm, NuGet, Bower, SoftwareHeritage, GitOid)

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
