package de.solidblocks.syft.cyclonedx

import de.solidblocks.syft.TolerantEnumSerializer
import kotlinx.serialization.Serializable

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

@Serializable(with = CycloneDxComponentScopeSerializer::class)
enum class CycloneDxComponentScope(
    val raw: String,
) {
    REQUIRED("required"),

    OPTIONAL("optional"),

    EXCLUDED("excluded"),
}

internal object CycloneDxComponentScopeSerializer : TolerantEnumSerializer<CycloneDxComponentScope>(
    "CycloneDxComponentScope",
    CycloneDxComponentScope.entries,
    { it.raw },
)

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

@Serializable(with = CycloneDxLicenseAcknowledgementSerializer::class)
enum class CycloneDxLicenseAcknowledgement(
    val raw: String,
) {
    DECLARED("declared"),

    CONCLUDED("concluded"),
}

internal object CycloneDxLicenseAcknowledgementSerializer : TolerantEnumSerializer<CycloneDxLicenseAcknowledgement>(
    "CycloneDxLicenseAcknowledgement",
    CycloneDxLicenseAcknowledgement.entries,
    { it.raw },
)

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
        val VCS = CycloneDxExternalReferenceType("vcs")

        val ISSUE_TRACKER = CycloneDxExternalReferenceType("issue-tracker")

        val WEBSITE = CycloneDxExternalReferenceType("website")

        val ADVISORIES = CycloneDxExternalReferenceType("advisories")

        val BOM = CycloneDxExternalReferenceType("bom")

        val DOCUMENTATION = CycloneDxExternalReferenceType("documentation")

        val DISTRIBUTION = CycloneDxExternalReferenceType("distribution")

        val SOURCE_DISTRIBUTION = CycloneDxExternalReferenceType("source-distribution")

        val LICENSE = CycloneDxExternalReferenceType("license")

        val BUILD_SYSTEM = CycloneDxExternalReferenceType("build-system")

        val BUILD_META = CycloneDxExternalReferenceType("build-meta")

        val RELEASE_NOTES = CycloneDxExternalReferenceType("release-notes")

        val SECURITY_CONTACT = CycloneDxExternalReferenceType("security-contact")

        val OTHER = CycloneDxExternalReferenceType("other")
    }
}
