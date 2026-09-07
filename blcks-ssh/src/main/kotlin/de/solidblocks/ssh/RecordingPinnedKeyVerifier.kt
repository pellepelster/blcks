package de.solidblocks.ssh

import org.apache.sshd.client.keyverifier.ServerKeyVerifier
import org.apache.sshd.client.session.ClientSession
import org.apache.sshd.common.config.keys.KeyUtils
import java.net.SocketAddress
import java.security.PublicKey

/**
 * Accepts [expected] and nothing else, and keeps what it turned down.
 *
 * The library's own required-key verifier answers yes or no, and the failed session says nothing
 * about why. A caller probing on a timer has to tell no answer from a wrong answer, so the key that
 * was offered is kept here for [SSHClient]. See [HostKeyMismatchException].
 */
internal class RecordingPinnedKeyVerifier(
    private val expected: PublicKey,
) : ServerKeyVerifier {
    /** The offered key, once one was rejected; null while nothing has been turned down. */
    @Volatile
    var presentedKey: PublicKey? = null
        private set

    override fun verifyServerKey(
        session: ClientSession,
        remoteAddress: SocketAddress,
        serverKey: PublicKey,
    ): Boolean {
        if (KeyUtils.compareKeys(expected, serverKey)) return true

        presentedKey = serverKey
        return false
    }
}
