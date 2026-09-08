package de.solidblocks.cloud.ansible.roles

import de.solidblocks.base.StorageConstants
import de.solidblocks.base.StorageType

/**
 * Prepares the machine's storage roots, `data` and `backup` below each, and mounts [volumeDevice]
 * at the volume root. The role requires a device, so a root cannot silently be a directory on the
 * local disk.
 *
 * A device path is assigned when the volume is created, so it is resolved from the machine when the
 * roles are assembled rather than stated by whoever builds the resource group.
 *
 * [volumeDir] and [localDir] are the roots of the storage layout, and the role declares no default
 * for either, so the roots are spelled in `StorageConstants` alone. A caller states one only to
 * mean something else.
 *
 * [localSnapshot] is the migration switch for a machine whose local storage is ephemeral: it copies
 * the local root onto the volume, and a later run without it restores the snapshot on the
 * replacement.
 */
data class StorageRole(
    val volumeDevice: String,
    val volumeDir: String = StorageConstants.storageRoot(StorageType.VOLUME),
    val localDir: String = StorageConstants.storageRoot(StorageType.LOCAL),
    val localSnapshot: Boolean? = null,
) : TypedRole {
    init {
        require(volumeDir.startsWith("/")) { "volumeDir must be an absolute path, got '$volumeDir'" }
        require(localDir.startsWith("/")) { "localDir must be an absolute path, got '$localDir'" }
    }

    override val name = "blcks.cloud.storage"
    override val vars: Map<String, String> =
        buildMap {
            put("storage_volume_device", volumeDevice)
            put("storage_volume_dir", volumeDir)
            put("storage_local_dir", localDir)
            localSnapshot?.let { put("storage_local_snapshot", it.toString()) }
        }
}
