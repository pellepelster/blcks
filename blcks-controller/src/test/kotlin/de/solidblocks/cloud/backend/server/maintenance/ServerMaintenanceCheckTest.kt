package de.solidblocks.cloud.backend.server.maintenance

import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test

class ServerMaintenanceCheckTest {
    @Test
    fun `the output of needrestart is parsed`() {
        val result =
            ServerMaintenanceCheck.interpret(0, "NEEDRESTART-KCUR: a\nNEEDRESTART-KEXP: b\nNEEDRESTART-KSTA: 3\n", "")

        result.shouldBeInstanceOf<ServerMaintenanceResult.Checked>().status.rebootRequired shouldBe true
    }

    @Test
    fun `a server without needrestart is not installed rather than failed`() {
        ServerMaintenanceCheck.interpret(ServerMaintenanceCheck.NOT_INSTALLED_EXIT_CODE, "", "") shouldBe
            ServerMaintenanceResult.NotInstalled
    }

    @Test
    fun `another exit code fails with what the server wrote to stderr`() {
        ServerMaintenanceCheck
            .interpret(1, "", "sudo: a password is required\n")
            .shouldBeInstanceOf<ServerMaintenanceResult.Failed>()
            .reason shouldContain "sudo: a password is required"
    }

    @Test
    fun `output that does not parse fails`() {
        ServerMaintenanceCheck.interpret(0, "something else", "").shouldBeInstanceOf<ServerMaintenanceResult.Failed>()
    }

    /** The command never restarts anything, whatever the configuration on the server says. */
    @Test
    fun `the command asks for batch output and lists only`() {
        ServerMaintenanceCheck.COMMAND shouldContain "sudo -n /usr/sbin/needrestart -b -r l"
    }
}
