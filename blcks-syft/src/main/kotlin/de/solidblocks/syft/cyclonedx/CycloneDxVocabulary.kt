package de.solidblocks.syft.cyclonedx

import de.solidblocks.syft.TolerantEnumSerializer
import kotlinx.serialization.Serializable

/**
 * What kind of thing a component is.
 *
 * Syft writes [LIBRARY] for a package and [FILE] for a file that it hashed.
 */
@Serializable(with = CycloneDxComponentTypeSerializer::class)
enum class CycloneDxComponentType(
    val raw: String,
) {
    APPLICATION("application"),
    FRAMEWORK("framework"),
    LIBRARY("library"),
    CONTAINER("container"),
    PLATFORM("platform"),
    OPERATING_SYSTEM("operating-system"),
    DEVICE("device"),
    DEVICE_DRIVER("device-driver"),
    FIRMWARE("firmware"),
    FILE("file"),
    MACHINE_LEARNING_MODEL("machine-learning-model"),
    DATA("data"),
    CRYPTOGRAPHIC_ASSET("cryptographic-asset"),
}

internal object CycloneDxComponentTypeSerializer : TolerantEnumSerializer<CycloneDxComponentType>(
    "CycloneDxComponentType",
    CycloneDxComponentType.entries,
    { it.raw },
)

/** How a component is used by the thing that the BOM is about. */
@Serializable(with = CycloneDxComponentScopeSerializer::class)
enum class CycloneDxComponentScope(
    val raw: String,
) {
    /** The component is needed. This is the default when the field is missing. */
    REQUIRED("required"),

    /** The component is not needed for the normal function. */
    OPTIONAL("optional"),

    /** The component is present but is not used, for example a test dependency. */
    EXCLUDED("excluded"),
}

internal object CycloneDxComponentScopeSerializer : TolerantEnumSerializer<CycloneDxComponentScope>(
    "CycloneDxComponentScope",
    CycloneDxComponentScope.entries,
    { it.raw },
)

/**
 * The hash algorithm of a [CycloneDxHash].
 *
 * CycloneDX writes the names with a `-`, thus `SHA-256`, where SPDX writes `SHA256`.
 */
@Serializable(with = CycloneDxHashAlgorithmSerializer::class)
enum class CycloneDxHashAlgorithm(
    val raw: String,
) {
    MD5("MD5"),
    SHA_1("SHA-1"),
    SHA_256("SHA-256"),
    SHA_384("SHA-384"),
    SHA_512("SHA-512"),
    SHA3_256("SHA3-256"),
    SHA3_384("SHA3-384"),
    SHA3_512("SHA3-512"),
    BLAKE2B_256("BLAKE2b-256"),
    BLAKE2B_384("BLAKE2b-384"),
    BLAKE2B_512("BLAKE2b-512"),
    BLAKE3("BLAKE3"),
}

internal object CycloneDxHashAlgorithmSerializer : TolerantEnumSerializer<CycloneDxHashAlgorithm>(
    "CycloneDxHashAlgorithm",
    CycloneDxHashAlgorithm.entries,
    { it.raw },
)

/** Whether a license was declared by the supplier, or concluded by the producer of the BOM. */
@Serializable(with = CycloneDxLicenseAcknowledgementSerializer::class)
enum class CycloneDxLicenseAcknowledgement(
    val raw: String,
) {
    /** The supplier of the component named this license. */
    DECLARED("declared"),

    /** The producer of the BOM decided on this license. */
    CONCLUDED("concluded"),
}

internal object CycloneDxLicenseAcknowledgementSerializer : TolerantEnumSerializer<CycloneDxLicenseAcknowledgement>(
    "CycloneDxLicenseAcknowledgement",
    CycloneDxLicenseAcknowledgement.entries,
    { it.raw },
)

/** How complete a [CycloneDxComposition] is. */
@Serializable(with = CycloneDxAggregateSerializer::class)
enum class CycloneDxAggregate(
    val raw: String,
) {
    COMPLETE("complete"),
    INCOMPLETE("incomplete"),
    INCOMPLETE_FIRST_PARTY_ONLY("incomplete_first_party_only"),
    INCOMPLETE_FIRST_PARTY_PROPRIETARY_ONLY("incomplete_first_party_proprietary_only"),
    INCOMPLETE_FIRST_PARTY_OPENSOURCE_ONLY("incomplete_first_party_opensource_only"),
    INCOMPLETE_THIRD_PARTY_ONLY("incomplete_third_party_only"),
    INCOMPLETE_THIRD_PARTY_PROPRIETARY_ONLY("incomplete_third_party_proprietary_only"),
    INCOMPLETE_THIRD_PARTY_OPENSOURCE_ONLY("incomplete_third_party_opensource_only"),
    UNKNOWN("unknown"),
    NOT_SPECIFIED("not_specified"),
}

internal object CycloneDxAggregateSerializer : TolerantEnumSerializer<CycloneDxAggregate>(
    "CycloneDxAggregate",
    CycloneDxAggregate.entries,
    { it.raw },
)

/** How bad a vulnerability is. */
@Serializable(with = CycloneDxSeveritySerializer::class)
enum class CycloneDxSeverity(
    val raw: String,
) {
    CRITICAL("critical"),
    HIGH("high"),
    MEDIUM("medium"),
    LOW("low"),
    INFO("info"),
    NONE("none"),
    UNKNOWN("unknown"),
}

internal object CycloneDxSeveritySerializer : TolerantEnumSerializer<CycloneDxSeverity>(
    "CycloneDxSeverity",
    CycloneDxSeverity.entries,
    { it.raw },
)

/** The system that gave a [CycloneDxRating] its score. */
@Serializable(with = CycloneDxScoringMethodSerializer::class)
enum class CycloneDxScoringMethod(
    val raw: String,
) {
    CVSS_V2("CVSSv2"),
    CVSS_V3("CVSSv3"),
    CVSS_V31("CVSSv31"),
    CVSS_V4("CVSSv4"),
    OWASP("OWASP"),
    SSVC("SSVC"),
    OTHER("other"),
}

internal object CycloneDxScoringMethodSerializer : TolerantEnumSerializer<CycloneDxScoringMethod>(
    "CycloneDxScoringMethod",
    CycloneDxScoringMethod.entries,
    { it.raw },
)

/** Where the analysis of a vulnerability stands. */
@Serializable(with = CycloneDxAnalysisStateSerializer::class)
enum class CycloneDxAnalysisState(
    val raw: String,
) {
    RESOLVED("resolved"),
    RESOLVED_WITH_PEDIGREE("resolved_with_pedigree"),
    EXPLOITABLE("exploitable"),
    IN_TRIAGE("in_triage"),
    FALSE_POSITIVE("false_positive"),
    NOT_AFFECTED("not_affected"),
}

internal object CycloneDxAnalysisStateSerializer : TolerantEnumSerializer<CycloneDxAnalysisState>(
    "CycloneDxAnalysisState",
    CycloneDxAnalysisState.entries,
    { it.raw },
)

/** Why a component is not affected by a vulnerability. */
@Serializable(with = CycloneDxAnalysisJustificationSerializer::class)
enum class CycloneDxAnalysisJustification(
    val raw: String,
) {
    CODE_NOT_PRESENT("code_not_present"),
    CODE_NOT_REACHABLE("code_not_reachable"),
    REQUIRES_CONFIGURATION("requires_configuration"),
    REQUIRES_DEPENDENCY("requires_dependency"),
    REQUIRES_ENVIRONMENT("requires_environment"),
    PROTECTED_BY_COMPILER("protected_by_compiler"),
    PROTECTED_AT_RUNTIME("protected_at_runtime"),
    PROTECTED_AT_PERIMETER("protected_at_perimeter"),
    PROTECTED_BY_MITIGATING_CONTROL("protected_by_mitigating_control"),
}

internal object CycloneDxAnalysisJustificationSerializer : TolerantEnumSerializer<CycloneDxAnalysisJustification>(
    "CycloneDxAnalysisJustification",
    CycloneDxAnalysisJustification.entries,
    { it.raw },
)

/** What the supplier does about a vulnerability. */
@Serializable(with = CycloneDxAnalysisResponseSerializer::class)
enum class CycloneDxAnalysisResponse(
    val raw: String,
) {
    CAN_NOT_FIX("can_not_fix"),
    WILL_NOT_FIX("will_not_fix"),
    UPDATE("update"),
    ROLLBACK("rollback"),
    WORKAROUND_AVAILABLE("workaround_available"),
}

internal object CycloneDxAnalysisResponseSerializer : TolerantEnumSerializer<CycloneDxAnalysisResponse>(
    "CycloneDxAnalysisResponse",
    CycloneDxAnalysisResponse.entries,
    { it.raw },
)

/** Whether a version of a component is affected by a vulnerability. */
@Serializable(with = CycloneDxAffectedStatusSerializer::class)
enum class CycloneDxAffectedStatus(
    val raw: String,
) {
    AFFECTED("affected"),
    UNAFFECTED("unaffected"),
    UNKNOWN("unknown"),
}

internal object CycloneDxAffectedStatusSerializer : TolerantEnumSerializer<CycloneDxAffectedStatus>(
    "CycloneDxAffectedStatus",
    CycloneDxAffectedStatus.entries,
    { it.raw },
)

/**
 * What a [CycloneDxExternalReference] points to, for example `vcs` or `advisories`.
 *
 * CycloneDX adds types with every version, thus the type is a value class with constants and not an
 * enum: a BOM with a type that this module does not know still parses. Compare with the constants,
 * for example `reference.type == CycloneDxExternalReferenceType.VCS`.
 */
@JvmInline
@Serializable
value class CycloneDxExternalReferenceType(
    val value: String,
) {
    init {
        require(value.isNotBlank()) { "an external reference type must not be blank" }
    }

    override fun toString() = value

    companion object {
        /** The version control system of the component. */
        val VCS = CycloneDxExternalReferenceType("vcs")

        /** The issue tracker of the component. */
        val ISSUE_TRACKER = CycloneDxExternalReferenceType("issue-tracker")

        /** The home page of the component. */
        val WEBSITE = CycloneDxExternalReferenceType("website")

        /** Security advisories about the component. */
        val ADVISORIES = CycloneDxExternalReferenceType("advisories")

        /** Another BOM about the component. */
        val BOM = CycloneDxExternalReferenceType("bom")

        /** The documentation of the component. */
        val DOCUMENTATION = CycloneDxExternalReferenceType("documentation")

        /** The place the component is distributed from. */
        val DISTRIBUTION = CycloneDxExternalReferenceType("distribution")

        /** The place the source of the component is distributed from. */
        val SOURCE_DISTRIBUTION = CycloneDxExternalReferenceType("source-distribution")

        /** The license of the component. */
        val LICENSE = CycloneDxExternalReferenceType("license")

        /** The build system of the component. */
        val BUILD_SYSTEM = CycloneDxExternalReferenceType("build-system")

        /** The build metadata of the component. */
        val BUILD_META = CycloneDxExternalReferenceType("build-meta")

        /** The release notes of the component. */
        val RELEASE_NOTES = CycloneDxExternalReferenceType("release-notes")

        /** Who to write to about a security problem. */
        val SECURITY_CONTACT = CycloneDxExternalReferenceType("security-contact")

        /** Any other reference. */
        val OTHER = CycloneDxExternalReferenceType("other")
    }
}
