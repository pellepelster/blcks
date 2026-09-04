package de.solidblocks.syft.diff

import de.solidblocks.syft.cyclonedx.CycloneDxComponentType
import de.solidblocks.syft.cyclonedx.CycloneDxHashAlgorithm
import de.solidblocks.syft.spdx.SpdxChecksumAlgorithm
import de.solidblocks.syft.spdx.SpdxPackagePurpose

/**
 * What kind of thing a package is, with one name for both formats.
 *
 * SPDX writes the kind in `primaryPackagePurpose` (2.3 and later) and CycloneDX in `type`. The two
 * lists are not the same: [APPLICATION], [FRAMEWORK], [LIBRARY], [CONTAINER], [OPERATING_SYSTEM],
 * [DEVICE], [FIRMWARE] and [FILE] are in both. The others are in one of the two, and a document of
 * the other format cannot hold them.
 */
enum class SbomPackageKind {
    /** In both formats. */
    APPLICATION,

    /** In both formats. */
    FRAMEWORK,

    /** In both formats. */
    LIBRARY,

    /** In both formats. */
    CONTAINER,

    /** In both formats. */
    OPERATING_SYSTEM,

    /** In both formats. */
    DEVICE,

    /** In both formats. */
    FIRMWARE,

    /** In both formats. */
    FILE,

    /** SPDX only. */
    SOURCE,

    /** SPDX only. */
    ARCHIVE,

    /** SPDX only. */
    INSTALL,

    /** SPDX only. */
    OTHER,

    /** CycloneDX only. */
    PLATFORM,

    /** CycloneDX only. */
    DEVICE_DRIVER,

    /** CycloneDX only. */
    MACHINE_LEARNING_MODEL,

    /** CycloneDX only. */
    DATA,

    /** CycloneDX only. */
    CRYPTOGRAPHIC_ASSET,

    ;

    internal companion object {
        fun of(purpose: SpdxPackagePurpose) =
            when (purpose) {
                SpdxPackagePurpose.APPLICATION -> APPLICATION
                SpdxPackagePurpose.FRAMEWORK -> FRAMEWORK
                SpdxPackagePurpose.LIBRARY -> LIBRARY
                SpdxPackagePurpose.CONTAINER -> CONTAINER
                SpdxPackagePurpose.OPERATING_SYSTEM -> OPERATING_SYSTEM
                SpdxPackagePurpose.DEVICE -> DEVICE
                SpdxPackagePurpose.FIRMWARE -> FIRMWARE
                SpdxPackagePurpose.SOURCE -> SOURCE
                SpdxPackagePurpose.ARCHIVE -> ARCHIVE
                SpdxPackagePurpose.FILE -> FILE
                SpdxPackagePurpose.INSTALL -> INSTALL
                SpdxPackagePurpose.OTHER -> OTHER
            }

        fun of(type: CycloneDxComponentType) =
            when (type) {
                CycloneDxComponentType.APPLICATION -> APPLICATION
                CycloneDxComponentType.FRAMEWORK -> FRAMEWORK
                CycloneDxComponentType.LIBRARY -> LIBRARY
                CycloneDxComponentType.CONTAINER -> CONTAINER
                CycloneDxComponentType.OPERATING_SYSTEM -> OPERATING_SYSTEM
                CycloneDxComponentType.DEVICE -> DEVICE
                CycloneDxComponentType.FIRMWARE -> FIRMWARE
                CycloneDxComponentType.FILE -> FILE
                CycloneDxComponentType.PLATFORM -> PLATFORM
                CycloneDxComponentType.DEVICE_DRIVER -> DEVICE_DRIVER
                CycloneDxComponentType.MACHINE_LEARNING_MODEL -> MACHINE_LEARNING_MODEL
                CycloneDxComponentType.DATA -> DATA
                CycloneDxComponentType.CRYPTOGRAPHIC_ASSET -> CRYPTOGRAPHIC_ASSET
            }
    }
}

/**
 * The hash algorithm of a checksum, with one name for both formats.
 *
 * SPDX writes `SHA1` and CycloneDX writes `SHA-1` for the same algorithm, thus a checksum of the one
 * format cannot be compared with a checksum of the other before the name is made the same.
 *
 * [SHA224], [MD2], [MD4], [MD6] and [ADLER32] are in SPDX only. Every other value is in both.
 */
enum class SbomHashAlgorithm {
    MD5,
    SHA1,
    SHA256,
    SHA384,
    SHA512,
    SHA3_256,
    SHA3_384,
    SHA3_512,
    BLAKE2B_256,
    BLAKE2B_384,
    BLAKE2B_512,
    BLAKE3,

    /** SPDX only. */
    SHA224,

    /** SPDX only. */
    MD2,

    /** SPDX only. */
    MD4,

    /** SPDX only. */
    MD6,

    /** SPDX only. */
    ADLER32,

    ;

    internal companion object {
        fun of(algorithm: SpdxChecksumAlgorithm) =
            when (algorithm) {
                SpdxChecksumAlgorithm.SHA1 -> SHA1
                SpdxChecksumAlgorithm.SHA224 -> SHA224
                SpdxChecksumAlgorithm.SHA256 -> SHA256
                SpdxChecksumAlgorithm.SHA384 -> SHA384
                SpdxChecksumAlgorithm.SHA512 -> SHA512
                SpdxChecksumAlgorithm.SHA3_256 -> SHA3_256
                SpdxChecksumAlgorithm.SHA3_384 -> SHA3_384
                SpdxChecksumAlgorithm.SHA3_512 -> SHA3_512
                SpdxChecksumAlgorithm.MD2 -> MD2
                SpdxChecksumAlgorithm.MD4 -> MD4
                SpdxChecksumAlgorithm.MD5 -> MD5
                SpdxChecksumAlgorithm.MD6 -> MD6
                SpdxChecksumAlgorithm.BLAKE2B_256 -> BLAKE2B_256
                SpdxChecksumAlgorithm.BLAKE2B_384 -> BLAKE2B_384
                SpdxChecksumAlgorithm.BLAKE2B_512 -> BLAKE2B_512
                SpdxChecksumAlgorithm.BLAKE3 -> BLAKE3
                SpdxChecksumAlgorithm.ADLER32 -> ADLER32
            }

        fun of(algorithm: CycloneDxHashAlgorithm) =
            when (algorithm) {
                CycloneDxHashAlgorithm.MD5 -> MD5
                CycloneDxHashAlgorithm.SHA_1 -> SHA1
                CycloneDxHashAlgorithm.SHA_256 -> SHA256
                CycloneDxHashAlgorithm.SHA_384 -> SHA384
                CycloneDxHashAlgorithm.SHA_512 -> SHA512
                CycloneDxHashAlgorithm.SHA3_256 -> SHA3_256
                CycloneDxHashAlgorithm.SHA3_384 -> SHA3_384
                CycloneDxHashAlgorithm.SHA3_512 -> SHA3_512
                CycloneDxHashAlgorithm.BLAKE2B_256 -> BLAKE2B_256
                CycloneDxHashAlgorithm.BLAKE2B_384 -> BLAKE2B_384
                CycloneDxHashAlgorithm.BLAKE2B_512 -> BLAKE2B_512
                CycloneDxHashAlgorithm.BLAKE3 -> BLAKE3
            }
    }
}
