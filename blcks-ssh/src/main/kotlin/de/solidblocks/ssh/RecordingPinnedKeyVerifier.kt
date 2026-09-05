package de.solidblocks.ssh

import org.apache.sshd.client.keyverifier.ServerKeyVerifier
import org.apache.sshd.client.session.ClientSession
import org.apache.sshd.common.config.keys.KeyUtils
import java.net.SocketAddress
import java.security.PublicKey

/**
 * Accepts [expected] and nothing else, and keeps what it turned down.
 *
 * The library's own required-key verifier answers yes or no, and the session that fails after a no
 * carries no trace of why. A caller that probes machines on a timer has to tell "did not answer"
 * from "answered as somebody else", so the key that was offered is kept here for [SSHClient] to
 * report with. See [HostKeyMismatchException].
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
