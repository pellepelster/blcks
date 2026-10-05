package de.solidblocks.cloud.ansible.roles

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class NftablesAllowance(
    val source: String? = null,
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

    override val vars: Map<String, String> =
        mapOf(
            "nftables_public_tcp_ports" to json.encodeToString(publicTcpPorts.sorted()),
            "nftables_public_udp_ports" to json.encodeToString(publicUdpPorts.sorted()),
            "nftables_container_networks" to json.encodeToString(containerNetworks.sorted()),
            "nftables_allow_from" to
                json.encodeToString(ListSerializer(NftablesAllowance.serializer()), allowFrom),
        )

    companion object {
        const val SSH_PORT = 22

        private val json = Json { explicitNulls = false }
    }
}
