package de.solidblocks.syft.diff

import de.solidblocks.syft.cyclonedx.CycloneDxComponentType
import de.solidblocks.syft.cyclonedx.CycloneDxHashAlgorithm
import de.solidblocks.syft.spdx.SpdxChecksumAlgorithm
import de.solidblocks.syft.spdx.SpdxPackagePurpose

enum class SbomPackageKind {
    APPLICATION,

    FRAMEWORK,

    LIBRARY,

    CONTAINER,

    OPERATING_SYSTEM,

    DEVICE,

    FIRMWARE,

    FILE,

    SOURCE,

    ARCHIVE,

    INSTALL,

    OTHER,

    PLATFORM,

    DEVICE_DRIVER,

    MACHINE_LEARNING_MODEL,

    DATA,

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

    SHA224,

    MD2,

    MD4,

    MD6,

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
