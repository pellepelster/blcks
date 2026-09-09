package de.solidblocks.cloud.ansible.roles

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Which port forwarding a session may ask for. A machine that carries no tunnel gets [NONE]; the
 * machines the tooling tunnels into say so for themselves.
 */
enum class TcpForwarding(
    val value: String,
) {
    NONE("no"),

    /** `ssh -L` only, which is what a tunnel into a loopback port of the machine needs. */
    LOCAL("local"),

    /** Both directions. What a machine the controller reaches a service on through ssh needs. */
    ALL("yes"),
    ;

    override fun toString() = value
}

/**
 * Tightens the ssh daemon of a machine: key-only authentication, one named list of accounts, no
 * forwarding it does not need, few tries, a short grace time, and sshd's own rate limit for a
 * source that keeps failing.
 *
 * Every machine gets this, whatever runs on it, because they are all reached the same way and are
 * all on the public internet. The Debian cloud image would otherwise take passwords and permit all
 * three kinds of forwarding; nothing here carries a password today, and this is what keeps a
 * password somebody sets later from being a way in.
 *
 * The account the run connects as is permitted by the role itself and is not named here - it is
 * `root` on a hetzner machine and `debian` on a libvirt one, and the role reloads the daemon over
 * that connection, so a list without it would lock the next run out.
 *
 * @param extraAllowUsers the accounts that may log in beside the connecting one. Everything else
 *   on the machine - a service user, a system account a package brings - is refused before a key is
 *   checked.
 * @param tcpForwarding which port forwarding a session may ask for.
 */
data class SshdRole(
    val extraAllowUsers: List<String> = emptyList(),
    val tcpForwarding: TcpForwarding = TcpForwarding.NONE,
) : TypedRole {
    override val name = "blcks.cloud.sshd"

    override val vars: Map<String, String> =
        mapOf(
            // a role variable can only be a string, so the accounts go over as JSON
            // and the role reads them back into a list
            "sshd_allow_users_extra" to Json.encodeToString(extraAllowUsers.sorted()),
            "sshd_allow_tcp_forwarding" to tcpForwarding.value,
        )
}
