package de.solidblocks.cloud.model.servertypes

enum class DiskType {
    SSD,
    NVME,
    ;

    val literal: String get() = name.lowercase()

    companion object {
        fun fromLiteral(literal: String): DiskType =
            entries.firstOrNull { it.literal == literal }
                ?: throw IllegalArgumentException("unknown disk type '$literal'")
    }
}
