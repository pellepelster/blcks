package de.solidblocks.cloud.ansible.roles

data class StorageRole(
    val volumeDevice: String,
    val volumeDir: String? = null,
    val localDir: String? = null,
    val localSnapshot: Boolean? = null,
) : TypedRole {
    override val name = "blcks.cloud.storage"
    override val vars: Map<String, String> =
        buildMap {
            put("storage_volume_device", volumeDevice)
            volumeDir?.let { put("storage_volume_dir", it) }
            localDir?.let { put("storage_local_dir", it) }
            localSnapshot?.let { put("storage_local_snapshot", it.toString()) }
        }
}
