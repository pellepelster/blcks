package de.solidblocks.cloud.ansible.roles

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test

class WireguardRoleTest {
    @Test
    fun `renders the interface and its peers as role variables`() {
        val role = role(listOf(LAPTOP, DESKTOP))

        role.name shouldBe "blcks.cloud.wireguard"
        role.vars["wireguard_private_key"] shouldBe PRIVATE_KEY
        role.vars["wireguard_address"] shouldBe "10.190.0.1/16"
        role.vars["wireguard_listen_port"] shouldBe "51820"
        role.vars["wireguard_interface"] shouldBe "blcks"
        role.vars["wireguard_peers"]!! shouldContain LAPTOP.publicKey
        role.vars["wireguard_peers"]!! shouldContain DESKTOP.publicKey
    }

    /**
     * The peers are part of the fingerprint [RoleMarkers] takes, so the same set of devices has to
     * render the same text however the list arrived. Otherwise the marker on a machine would never
     * match the one just computed, and the roles would be applied again on every diff forever.
     */
    @Test
    fun `the same peers in another order render the same variables`() {
        role(listOf(LAPTOP, DESKTOP)).vars shouldBe role(listOf(DESKTOP, LAPTOP)).vars
    }

    @Test
    fun `a changed peer set is a changed fingerprint`() {
        val one = RoleMarkers.of(listOf(role(listOf(LAPTOP))))
        val two = RoleMarkers.of(listOf(role(listOf(LAPTOP, DESKTOP))))

        one shouldNotBe two
    }

    @Test
    fun `the same peer set is the same fingerprint`() {
        RoleMarkers.of(listOf(role(listOf(LAPTOP, DESKTOP)))) shouldBe
            RoleMarkers.of(listOf(role(listOf(DESKTOP, LAPTOP))))
    }

    @Test
    fun `no peers is a machine nobody may reach, not a failure`() {
        role(emptyList()).vars["wireguard_peers"] shouldBe "[]"
    }

    /**
     * Nothing in the role reads a fact, and a person is waiting while it runs - it is applied when
     * somebody connects for the first time.
     */
    @Test
    fun `the role needs no facts`() {
        role(emptyList()).gathersFacts shouldBe false
    }

    @Test
    fun `an interface address without a prefix is refused`() {
        // Without one the peers are not covered, and an answer to a device would leave the machine
        // by its default route instead of going back through the tunnel.
        shouldThrow<IllegalArgumentException> {
            WireguardRole(PRIVATE_KEY, "10.190.0.1", emptyList())
        }
    }

    @Test
    fun `a peer address with a prefix is refused`() {
        shouldThrow<IllegalArgumentException> {
            WireguardRole(PRIVATE_KEY, "10.190.0.1/16", listOf(LAPTOP.copy(address = "10.190.0.2/32")))
        }
    }

    @Test
    fun `two peers sharing a key are refused`() {
        // wireguard identifies a peer by its key and nothing else, so the second would replace the
        // first rather than join it.
        shouldThrow<IllegalArgumentException> {
            WireguardRole(PRIVATE_KEY, "10.190.0.1/16", listOf(LAPTOP, DESKTOP.copy(publicKey = LAPTOP.publicKey)))
        }
    }

    @Test
    fun `a listen port that is not a port is refused`() {
        shouldThrow<IllegalArgumentException> {
            WireguardRole(PRIVATE_KEY, "10.190.0.1/16", emptyList(), listenPort = 0)
        }
    }

    private fun role(peers: List<WireguardPeer>) = WireguardRole(PRIVATE_KEY, "10.190.0.1/16", peers)

    companion object {
        private const val PRIVATE_KEY = "6KpcbTGP9EPvRTHtL5xNtj+8fKzp7Q3TnaZqvBpZg1Y="

        private val LAPTOP = WireguardPeer("device-one", "xTIBA5rboUvnH4htodjb6e697QjLERt1NAB4mZqp8Dg=", "10.190.0.2")

        private val DESKTOP = WireguardPeer("device-two", "TrMvSoP4jYQlY6RIzBgbssQqY3vxI2Pi+y71lOWWXX0=", "10.190.0.3")
    }
}
