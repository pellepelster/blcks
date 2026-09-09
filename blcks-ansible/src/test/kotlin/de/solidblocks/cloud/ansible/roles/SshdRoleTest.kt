package de.solidblocks.cloud.ansible.roles

import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test

class SshdRoleTest {
    @Test
    fun `renders the accounts and the forwarding as role variables`() {
        val role = SshdRole()

        role.name shouldBe "blcks.cloud.sshd"
        role.vars["sshd_allow_tcp_forwarding"] shouldBe "no"
    }

    /**
     * The account the run connects as is permitted by the role, which reads it off the connection.
     * Naming it here would mean knowing whether the machine is a hetzner one (root) or a libvirt
     * one (debian), and getting it wrong locks the next run out.
     */
    @Test
    fun `the connecting account is not named by the caller`() {
        SshdRole().vars["sshd_allow_users_extra"] shouldBe "[]"
    }

    @Test
    fun `further accounts render as a json list the role reads back`() {
        SshdRole(extraAllowUsers = listOf("operator")).vars["sshd_allow_users_extra"] shouldBe
            """["operator"]"""
    }

    /** A machine that carries no tunnel needs no forwarding, so a caller has to ask for it. */
    @Test
    fun `a machine gets no port forwarding unless it is asked for`() {
        SshdRole().tcpForwarding shouldBe TcpForwarding.NONE
        SshdRole(tcpForwarding = TcpForwarding.LOCAL).vars["sshd_allow_tcp_forwarding"] shouldBe "local"
        SshdRole(tcpForwarding = TcpForwarding.ALL).vars["sshd_allow_tcp_forwarding"] shouldBe "yes"
    }

    /**
     * The variables are part of the fingerprint [RoleMarkers] takes, so the same settings have to
     * render the same text and different ones a different text - otherwise a diff either applies
     * the roles again forever or misses a change. The accounts are sorted for that reason.
     */
    @Test
    fun `the fingerprint follows the settings`() {
        RoleMarkers.of(listOf(SshdRole())) shouldBe RoleMarkers.of(listOf(SshdRole()))
        RoleMarkers.of(listOf(SshdRole(extraAllowUsers = listOf("a", "b")))) shouldBe
            RoleMarkers.of(listOf(SshdRole(extraAllowUsers = listOf("b", "a"))))
        RoleMarkers.of(listOf(SshdRole())) shouldNotBe
            RoleMarkers.of(listOf(SshdRole(extraAllowUsers = listOf("operator"))))
        RoleMarkers.of(listOf(SshdRole())) shouldNotBe
            RoleMarkers.of(listOf(SshdRole(tcpForwarding = TcpForwarding.LOCAL)))
    }
}
