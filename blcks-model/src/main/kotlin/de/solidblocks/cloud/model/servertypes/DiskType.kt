package de.solidblocks.cloud.model.servertypes

/**
 * Disk technology backing a server type. Persisted as its lowercase [literal]
 * (`ssd`, `nvme`) in the `server_types.disk_type` column.
 */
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
