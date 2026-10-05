package de.solidblocks.cloud.ansible.roles

import de.solidblocks.base.StorageConstants
import de.solidblocks.base.StorageType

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
