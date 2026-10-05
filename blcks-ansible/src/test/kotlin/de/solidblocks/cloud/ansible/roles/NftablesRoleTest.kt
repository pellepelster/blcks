package de.solidblocks.cloud.ansible.roles

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test

class NftablesRoleTest {
    @Test
    fun `renders the ports and the networks as role variables`() {
        val role = NftablesRole(publicTcpPorts = listOf(22, 80, 443), publicUdpPorts = listOf(443))

        role.name shouldBe "blcks.cloud.nftables"
        role.vars["nftables_public_tcp_ports"] shouldBe "[22,80,443]"
        role.vars["nftables_public_udp_ports"] shouldBe "[443]"
    }

    @Test
    fun `keeps nothing but ssh unless it is asked to`() {
        val role = NftablesRole()

        role.vars["nftables_public_tcp_ports"] shouldBe "[22]"
        role.vars["nftables_public_udp_ports"] shouldBe "[]"
        role.vars["nftables_container_networks"] shouldBe "[]"
        role.vars["nftables_allow_from"] shouldBe "[]"
    }

    @Test
    fun `refuses a list that would lock the machine out`() {
        shouldThrow<IllegalArgumentException> { NftablesRole(publicTcpPorts = listOf(80, 443)) }
    }

    @Test
    fun `an allowance renders the option names the role reads back`() {
        val role =
            NftablesRole(
                allowFrom =
                    listOf(
                        NftablesAllowance(source = "10.89.0.0/24", tcp = listOf(5432)),
                        NftablesAllowance(inputInterface = "wg0"),
                    ),
            )

        role.vars["nftables_allow_from"] shouldBe
            """[{"source":"10.89.0.0/24","tcp":[5432]},{"interface":"wg0"}]"""
    }

    @Test
    fun `an allowance names one source or one interface`() {
        shouldThrow<IllegalArgumentException> { NftablesAllowance() }
        shouldThrow<IllegalArgumentException> {
            NftablesAllowance(source = "10.89.0.0/24", inputInterface = "wg0")
        }
    }

    @Test
    fun `the fingerprint follows the settings`() {
        RoleMarkers.of(listOf(NftablesRole())) shouldBe RoleMarkers.of(listOf(NftablesRole()))
        RoleMarkers.of(listOf(NftablesRole(publicTcpPorts = listOf(22, 80)))) shouldBe
            RoleMarkers.of(listOf(NftablesRole(publicTcpPorts = listOf(80, 22))))
        RoleMarkers.of(listOf(NftablesRole())) shouldNotBe
            RoleMarkers.of(listOf(NftablesRole(publicTcpPorts = listOf(22, 80))))
        RoleMarkers.of(listOf(NftablesRole())) shouldNotBe
            RoleMarkers.of(listOf(NftablesRole(containerNetworks = listOf("10.89.0.0/24"))))
        RoleMarkers.of(listOf(NftablesRole())) shouldNotBe
            RoleMarkers.of(
                listOf(NftablesRole(allowFrom = listOf(NftablesAllowance(inputInterface = "wg0")))),
            )
    }
}
