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

    @Test
    fun `the connecting account is not named by the caller`() {
        SshdRole().vars["sshd_allow_users_extra"] shouldBe "[]"
    }

    @Test
    fun `further accounts render as a json list the role reads back`() {
        SshdRole(extraAllowUsers = listOf("operator")).vars["sshd_allow_users_extra"] shouldBe
            """["operator"]"""
    }

    @Test
    fun `a machine gets no port forwarding unless it is asked for`() {
        SshdRole().tcpForwarding shouldBe TcpForwarding.NONE
        SshdRole(tcpForwarding = TcpForwarding.LOCAL).vars["sshd_allow_tcp_forwarding"] shouldBe "local"
    }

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
