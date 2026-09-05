package de.solidblocks.ssh

import java.security.PublicKey

/**
 * How a client decides that the machine answering is the machine it meant to reach.
 *
 * A choice rather than a nullable key, so that no call site can leave the question unanswered:
 * every machine blcks provisions is given its host identity before it boots (see [SshHostKeys]),
 * and [Unverified] therefore reads as what it is - a machine blcks did not create.
 */
sealed interface HostVerification {
    /**
     * The machine has to answer with [hostKey] and nothing else. This is what every connection to
     * a blcks machine uses: the identity was minted with the machine and installed on its first
     * boot, so a different key means a different machine.
     */
    data class Pinned(
        val hostKey: PublicKey,
    ) : HostVerification {
        constructor(openSshPublicKey: String) : this(SSHKeyUtils.publicKeyFromOpenSSH(openSshPublicKey))
    }

    /**
     * Whatever key the machine offers is accepted. Only for machines whose identity blcks cannot
     * know because it did not provision them - the test harness reaching a host it was pointed at.
     * Nothing in the controller may use this.
     */
    data object Unverified : HostVerification
}

/**
 * A machine answered, but with a host key other than the pinned one.
 *
 * Its own type rather than the generic failure the ssh library raises, because the two mean
 * different things to a caller that probes machines on a timer: a machine that does not answer is
 * one that may still be booting and says nothing either way, while a machine that answers with the
 * wrong identity is not the machine blcks provisioned and will never become it. Only the second
 * one is a state that no amount of waiting resolves, so only the second one may be reported.
 */
class HostKeyMismatchException(
    val host: String,
    val presentedKey: PublicKey,
) : RuntimeException("the machine at $host presents a host key that is not the pinned one")
