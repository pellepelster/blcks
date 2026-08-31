package de.solidblocks.cloud.ansible.roles

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * One connect device that may reach the machine. [address] is the device's own address inside the
 * tunnel, without a prefix - the role allows the peer that address and nothing else.
 */
@Serializable
data class WireguardPeer(
    val name: String,
    val publicKey: String,
    val address: String,
)

/**
 * Runs a wireguard server on the machine, with one peer per connect device of its tenant.
 *
 * The peers are the whole list, not a change to it: whatever is not here is gone from the machine
 * after the run, which is what makes removing a device take effect. They are passed as JSON because
 * a role variable can only be a string.
 *
 * [peers] is sorted by public key, so the same set of devices always renders the same variable.
 * That matters more than it looks: the variable is part of the fingerprint [RoleMarkers] takes, and
 * a list that read differently on each query would never match the one a machine carries and would
 * apply the roles again on every diff.
 */
data class WireguardRole(
    val privateKey: String,
    /** The interface's address and prefix, which has to cover the peers - see `ConnectNetwork`. */
    val address: String,
    val peers: List<WireguardPeer>,
    val listenPort: Int = DEFAULT_LISTEN_PORT,
    val interfaceName: String = DEFAULT_INTERFACE,
) : TypedRole {
    init {
        require(address.contains("/")) { "the interface address needs a prefix, got '$address'" }
        require(listenPort in 1..MAX_PORT) { "listen port $listenPort is not a port" }
        // A peer address with a prefix would be given a route it must not have; the role
        // appends the /32 itself.
        require(peers.none { it.address.contains("/") }) {
            "a peer address is a single address without a prefix, got ${peers.map { it.address }}"
        }
        require(peers.map { it.publicKey }.toSet().size == peers.size) {
            "two peers share a public key, and wireguard identifies a peer by nothing else"
        }
    }

    override val name = "blcks.cloud.wireguard"

    override val gathersFacts = false

    override val vars: Map<String, String> =
        mapOf(
            "wireguard_private_key" to privateKey,
            "wireguard_address" to address,
            "wireguard_listen_port" to listenPort.toString(),
            "wireguard_interface" to interfaceName,
            "wireguard_peers" to Json.encodeToString(peers.sortedBy { it.publicKey }),
        )

    companion object {
        const val DEFAULT_INTERFACE = "blcks"

        const val DEFAULT_LISTEN_PORT = 51820

        private const val MAX_PORT = 65535
    }
}
