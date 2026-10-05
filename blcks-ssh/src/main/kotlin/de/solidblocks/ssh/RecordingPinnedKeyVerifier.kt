package de.solidblocks.ssh

import org.apache.sshd.client.keyverifier.ServerKeyVerifier
import org.apache.sshd.client.session.ClientSession
import org.apache.sshd.common.config.keys.KeyUtils
import java.net.SocketAddress
import java.security.PublicKey

internal class RecordingPinnedKeyVerifier(
    private val expected: PublicKey,
) : ServerKeyVerifier {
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
