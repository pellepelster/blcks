package de.solidblocks.cloud.backend.server.maintenance

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class NeedrestartParserTest {
    @Test
    fun `a server that runs its installed kernel needs no reboot`() {
        val status = NeedrestartParser.parse(output(kernelState = 1, expected = "6.1.0-18-amd64"))

        status.version shouldBe "3.6"
        status.kernel shouldBe NeedrestartKernel("6.1.0-18-amd64", "6.1.0-18-amd64", KernelState.CURRENT)
        status.rebootRequired shouldBe false
    }

    @Test
    fun `a newer kernel version requires a reboot`() {
        val status = NeedrestartParser.parse(output(kernelState = 3, expected = "6.1.0-21-amd64"))

        status.kernel shouldBe NeedrestartKernel("6.1.0-18-amd64", "6.1.0-21-amd64", KernelState.VERSION_UPGRADE)
        status.rebootRequired shouldBe true
    }

    @Test
    fun `an abi compatible kernel upgrade requires a reboot`() {
        val status = NeedrestartParser.parse(output(kernelState = 2, expected = "6.1.0-18-amd64"))

        status.kernel?.state shouldBe KernelState.ABI_UPGRADE
        status.rebootRequired shouldBe true
    }

    /** Only the kernel counts for now. */
    @Test
    fun `outdated microcode is reported but requires no reboot`() {
        val status = NeedrestartParser.parse(output(kernelState = 1, expected = "6.1.0-18-amd64", microcodeState = 2))

        status.microcode shouldBe NeedrestartMicrocode("0x000b0000", "0x000b0000", MicrocodeState.OBSOLETE)
        status.rebootRequired shouldBe false
    }

    @Test
    fun `reads each of the repeated list keys`() {
        val status =
            NeedrestartParser.parse(
                output(kernelState = 1, expected = "6.1.0-18-amd64") +
                    """
                    NEEDRESTART-SVC: systemd-journald.service
                    NEEDRESTART-SVC: caddy.service
                    NEEDRESTART-CONT: LXC web
                    NEEDRESTART-SESS: debian @ session #3
                    """.trimIndent(),
            )

        status.services shouldBe listOf("systemd-journald.service", "caddy.service")
        status.containers shouldBe listOf("LXC web")
        status.sessions shouldBe listOf("debian @ session #3")
    }

    @Test
    fun `a server with nothing to restart lists no services`() {
        val status = NeedrestartParser.parse(output(kernelState = 1, expected = "6.1.0-18-amd64"))

        status.services.shouldBeEmpty()
        status.containers.shouldBeEmpty()
        status.sessions.shouldBeEmpty()
    }

    @Test
    fun `ignores keys and lines it does not know`() {
        val status =
            NeedrestartParser.parse(
                "Scanning processes...\n" + output(kernelState = 3, expected = "6.1.0-21-amd64") + "\nNEEDRESTART-NEWKEY: value\n",
            )

        status.kernel.shouldNotBeNull().state shouldBe KernelState.VERSION_UPGRADE
    }

    @Test
    fun `a kernel state it does not know is unknown`() {
        NeedrestartParser.parse(output(kernelState = 9, expected = "x")).kernel?.state shouldBe KernelState.UNKNOWN
    }

    /** needrestart checks no kernel in a container. */
    @Test
    fun `output without kernel keys has no kernel and requires no reboot`() {
        val status = NeedrestartParser.parse("NEEDRESTART-VER: 3.6\nNEEDRESTART-SVC: caddy.service\n")

        status.kernel.shouldBeNull()
        status.microcode.shouldBeNull()
        status.rebootRequired shouldBe false
    }

    @Test
    fun `output that is not from needrestart is refused`() {
        shouldThrow<NeedrestartParseException> { NeedrestartParser.parse("bash: needrestart: command not found") }
        shouldThrow<NeedrestartParseException> { NeedrestartParser.parse("") }
    }

    private fun output(
        kernelState: Int,
        expected: String,
        microcodeState: Int = 1,
    ) = """
        NEEDRESTART-VER: 3.6
        NEEDRESTART-KCUR: 6.1.0-18-amd64
        NEEDRESTART-KEXP: $expected
        NEEDRESTART-KSTA: $kernelState
        NEEDRESTART-UCSTA: $microcodeState
        NEEDRESTART-UCCUR: 0x000b0000
        NEEDRESTART-UCEXP: 0x000b0000
        """.trimIndent() + "\n"
}
