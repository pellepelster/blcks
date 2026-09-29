package de.solidblocks.cloud.backend.server.model

import de.solidblocks.cloud.backend.server.maintenance.KernelState
import de.solidblocks.cloud.backend.server.maintenance.NeedrestartKernel
import de.solidblocks.cloud.backend.server.maintenance.NeedrestartStatus
import de.solidblocks.cloud.backend.server.maintenance.ServerMaintenanceResult
import de.solidblocks.cloud.backend.server.maintenance.ServerMaintenanceState
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Instant

class ServerMaintenanceResponseTest {
    private val checkedAt = Instant.parse("2026-09-29T06:41:12Z")

    @Test
    fun `a server that was not checked answers checked false and nothing else`() {
        val response = (null as ServerMaintenanceState?).toResponse()

        response shouldBe ServerMaintenanceResponse.NOT_CHECKED
        response.checked shouldBe false
        response.status.shouldBeNull()
    }

    @Test
    fun `a server that runs its installed kernel is checked`() {
        val response = checked(KernelState.CURRENT).toResponse()

        response.checked shouldBe true
        response.checkedAt shouldBe checkedAt
        response.status shouldBe ServerMaintenanceStatus.CHECKED
        response.kernel shouldBe ServerMaintenanceKernelResponse("6.1.0-18-amd64", "6.1.0-21-amd64", KernelState.CURRENT)
        response.services shouldBe listOf("caddy.service")
    }

    @Test
    fun `a pending kernel requires a reboot`() {
        checked(KernelState.VERSION_UPGRADE).toResponse().status shouldBe ServerMaintenanceStatus.REBOOT_REQUIRED
        checked(KernelState.ABI_UPGRADE).toResponse().status shouldBe ServerMaintenanceStatus.REBOOT_REQUIRED
    }

    @Test
    fun `a server without needrestart has no kernel`() {
        val response = ServerMaintenanceState(ServerMaintenanceResult.NotInstalled, checkedAt).toResponse()

        response.status shouldBe ServerMaintenanceStatus.NOT_INSTALLED
        response.kernel.shouldBeNull()
        response.services.shouldBeEmpty()
    }

    /** The reason can hold what the server wrote to stderr, so it stays in the log. */
    @Test
    fun `a failed check has no kernel and no reason`() {
        val response = ServerMaintenanceState(ServerMaintenanceResult.Failed("secret stderr"), checkedAt).toResponse()

        response.status shouldBe ServerMaintenanceStatus.FAILED
        response.checked shouldBe true
        response.kernel.shouldBeNull()
        response.toString().contains("secret stderr") shouldBe false
    }

    private fun checked(state: KernelState) =
        ServerMaintenanceState(
            ServerMaintenanceResult.Checked(
                NeedrestartStatus(
                    version = "3.6",
                    kernel = NeedrestartKernel("6.1.0-18-amd64", "6.1.0-21-amd64", state),
                    microcode = null,
                    services = listOf("caddy.service"),
                    containers = emptyList(),
                    sessions = emptyList(),
                ),
            ),
            checkedAt,
        )
}
