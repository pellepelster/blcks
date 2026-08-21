package de.solidblocks.provisioner.hetzner

@Suppress("ktlint:standard:property-naming")
object HetznerConstants {
    const val namespace: String = "blcks.de"

    const val sshKeysLabel: String = "$namespace/ssh-keys"

    const val userDataLabel: String = "$namespace/user-data"
}
