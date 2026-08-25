package de.solidblocks.cloud.ansible.roles

import de.solidblocks.base.StorageType

/**
 * Prepares a machine's storage root at `/storage/<type>` and the `data` and `backup` directories
 * below it. The mount point follows from [type], so it is not passed: the role is the one place
 * the layout's root is spelled, and it exports the finished paths every other role takes.
 *
 * [device] is required for [StorageType.VOLUME] - storage attached over the network that is not a
 * device is not a volume. Local storage may name one; without it the root is a directory on the
 * machine's own disk.
 */
data class StorageRole(
    val type: StorageType,
    val device: String? = null,
) : TypedRole {
    init {
        require(type != StorageType.VOLUME || !device.isNullOrBlank()) {
            "a volume must name the device it is mounted from"
        }
    }

    override val name = "blcks.cloud.storage"

    override val vars: Map<String, String> =
        buildMap {
            put("storage_type", type.directory)
            device?.let { put("storage_device", it) }
        }
}
