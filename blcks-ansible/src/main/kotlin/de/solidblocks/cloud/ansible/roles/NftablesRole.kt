package de.solidblocks.cloud.ansible.roles

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * What a machine answers beside the ports it answers for anybody: one [source] network or one
 * [inputInterface], and the ports reachable over it. An allowance with no ports accepts everything
 * from there.
 *
 * This is how a service that runs on the machine itself is opened to its containers alone - the
 * database, which they reach through `host.containers.internal` - and how a machine with a tunnel
 * keeps the peers of that tunnel.
 */
@Serializable
data class NftablesAllowance(
    val source: String? = null,
    // `interface` is a keyword here and the name of the option there
    @SerialName("interface") val inputInterface: String? = null,
    val tcp: List<Int> = emptyList(),
    val udp: List<Int> = emptyList(),
) {
    init {
        require((source == null) != (inputInterface == null)) {
            "an allowance names either a source or an interface, not both"
        }
    }
}

/**
 * Filters what reaches a machine: one nftables table with an input chain whose policy is drop, and
 * a systemd unit that loads it now and at boot. The machine answers on the ports this role is told
 * to keep, on the loopback, on the replies to its own connections, and on nothing else.
 *
 * The cloud firewall in front of a machine filters its public interface alone. It sees neither the
 * private network of the environment nor the container bridges, and a service that binds
 * `0.0.0.0` answers on both. This role is the layer that sees them.
 *
 * A port that a container publishes is not filtered here: podman sends it to the container with
 * destination NAT, so the packet passes the forward hook rather than the input chain. Name such a
 * port all the same, so a listener that binds the machine itself is not refused without a reason
 * anybody can see.
 *
 * @param publicTcpPorts the tcp ports that answer from anywhere. The ssh port is always one of
 *   them: the run is made over that connection, and a chain that drops it takes the machine away.
 * @param publicUdpPorts the udp ports that answer from anywhere.
 * @param containerNetworks the container networks of the machine, as CIDRs. Their containers
 *   resolve names against aardvark-dns, which listens on the gateway address of the bridge and is
 *   therefore a service of the machine; without them the containers cannot resolve each other.
 * @param allowFrom what else may reach the machine. The order is kept, and it is part of the
 *   fingerprint [RoleMarkers] takes.
 */
data class NftablesRole(
    val publicTcpPorts: List<Int> = listOf(SSH_PORT),
    val publicUdpPorts: List<Int> = emptyList(),
    val containerNetworks: List<String> = emptyList(),
    val allowFrom: List<NftablesAllowance> = emptyList(),
) : TypedRole {
    override val name = "blcks.cloud.nftables"

    init {
        require(SSH_PORT in publicTcpPorts) {
            "the ssh port $SSH_PORT has to stay reachable, or the drop policy locks the machine out"
        }
    }

    // Role variables are strings, so the lists cross over as JSON and the role decodes them; a
    // plain playbook passes the same structures as lists. The ports are sorted, because the
    // variables are part of the fingerprint RoleMarkers takes and the same settings have to
    // render the same text.
    override val vars: Map<String, String> =
        mapOf(
            "nftables_public_tcp_ports" to json.encodeToString(publicTcpPorts.sorted()),
            "nftables_public_udp_ports" to json.encodeToString(publicUdpPorts.sorted()),
            "nftables_container_networks" to json.encodeToString(containerNetworks.sorted()),
            "nftables_allow_from" to
                json.encodeToString(ListSerializer(NftablesAllowance.serializer()), allowFrom),
        )

    companion object {
        /** The port every machine of the platform is reached on. */
        const val SSH_PORT = 22

        // Omit nulls and empty collections, so an allowance that names a source carries no
        // "interface": null the role would have to read past.
        private val json = Json { explicitNulls = false }
    }
}
