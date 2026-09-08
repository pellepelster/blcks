package de.solidblocks.provisioner.hetzner

import de.solidblocks.cloud.api.resources.ResourceLabelKeys

@Suppress("ktlint:standard:property-naming")
object HetznerConstants {
    /** The same prefix every blcks label carries, at hetzner as at any other provider. */
    const val namespace: String = ResourceLabelKeys.NAMESPACE

    const val sshKeysLabel: String = "$namespace/ssh-keys"

    const val userDataLabel: String = "$namespace/user-data"
}
