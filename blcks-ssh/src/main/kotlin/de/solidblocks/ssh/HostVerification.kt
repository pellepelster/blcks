package de.solidblocks.ssh

import java.security.PublicKey

/**
 * How a client decides that the machine answering is the one it meant to reach.
 *
 * A choice rather than a nullable key, so no call site leaves the question open. Every machine
 * blcks provisions gets its host identity before it boots (see [SshHostKeys]), so [Unverified]
 * reads as a machine blcks did not create.
 */
sealed interface HostVerification {
    /**
     * The machine has to answer with [hostKey] and nothing else, which is what every connection to
     * a blcks machine uses. The identity was minted with the machine and installed on its first
     * boot, so a different key is a different machine.
     */
    data class Pinned(
        val hostKey: PublicKey,
    ) : HostVerification {
        constructor(openSshPublicKey: String) : this(SSHKeyUtils.publicKeyFromOpenSSH(openSshPublicKey))
    }

    /**
     * Whatever key the machine offers is accepted. Only for a machine blcks did not provision, such
     * as one the test harness was pointed at. Nothing in the controller may use this.
     */
    data object Unverified : HostVerification
}

/**
 * A machine answered with a host key other than the pinned one.
 *
 * Its own type rather than the ssh library's generic failure, because a caller probing on a timer
 * has to tell the two apart: a machine that does not answer may still be booting, while one that
 * answers with the wrong identity will never become the machine blcks provisioned. Only the second
 * is a state no waiting resolves.
 */
class HostKeyMismatchException(
    val host: String,
    val presentedKey: PublicKey,
) : RuntimeException("the machine at $host presents a host key that is not the pinned one")
