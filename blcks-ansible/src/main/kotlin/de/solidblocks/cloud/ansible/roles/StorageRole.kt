package de.solidblocks.cloud.ansible.roles

/**
 * Prepares the machine's storage roots - `data` and `backup` below each - and mounts
 * [volumeDevice] at the volume root. The role requires a device: a machine's storage is not
 * optional, and a root that is silently a directory on the local disk is the failure this
 * prevents.
 *
 * [volumeDevice] may be left null, and then the machine's own device is filled in when the roles
 * are applied - a volume's device path is assigned when the volume is created, so it is not known
 * while the resource group is being built.
 *
 * [localSnapshot] is the migration switch for a machine whose local storage is ephemeral: it copies
 * the local root onto the volume before the machine goes away, and a later run without it restores
 * that snapshot into the empty local root of the replacement.
 */
data class StorageRole(
    val volumeDevice: String? = null,
    val volumeDir: String? = null,
    val localDir: String? = null,
    val localSnapshot: Boolean? = null,
) : TypedRole {
    override val name = "blcks.cloud.storage"
    override val vars: Map<String, String> =
        buildMap {
            volumeDevice?.let { put("storage_volume_device", it) }
            volumeDir?.let { put("storage_volume_dir", it) }
            localDir?.let { put("storage_local_dir", it) }
            localSnapshot?.let { put("storage_local_snapshot", it.toString()) }
        }
}
