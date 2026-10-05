package de.solidblocks.ssh

import java.security.PublicKey

sealed interface HostVerification {
    data class Pinned(
        val hostKey: PublicKey,
    ) : HostVerification {
        constructor(openSshPublicKey: String) : this(SSHKeyUtils.publicKeyFromOpenSSH(openSshPublicKey))
    }

    data object Unverified : HostVerification
}

class HostKeyMismatchException(
    val host: String,
    val presentedKey: PublicKey,
) : RuntimeException("the machine at $host presents a host key that is not the pinned one")
