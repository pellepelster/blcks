package de.solidblocks.cloud.ansible.roles

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class WireguardPeer(
    val name: String,
    val publicKey: String,
    val address: String,
)

data class WireguardRole(
    val privateKey: String,
    val address: String,
    val peers: List<WireguardPeer>,
    val listenPort: Int = DEFAULT_LISTEN_PORT,
    val interfaceName: String = DEFAULT_INTERFACE,
) : TypedRole {
    init {
        require(address.contains("/")) { "the interface address needs a prefix, got '$address'" }
        require(listenPort in 1..MAX_PORT) { "listen port $listenPort is not a port" }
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
