package de.solidblocks.provisioner.hetzner

import de.solidblocks.cloud.api.resources.ResourceLabelKeys

@Suppress("ktlint:standard:property-naming")
object HetznerConstants {
    const val namespace: String = ResourceLabelKeys.NAMESPACE

    const val sshKeysLabel: String = "$namespace/ssh-keys"

    const val userDataLabel: String = "$namespace/user-data"
}
