package de.solidblocks.cloud.backend.server

import de.solidblocks.base.entities.ProviderId
import de.solidblocks.base.entities.ProviderName
import de.solidblocks.base.entities.ServerId
import de.solidblocks.base.entities.ServerName
import de.solidblocks.base.entities.ServerResourceId
import de.solidblocks.base.entities.ServerTypeId
import de.solidblocks.base.entities.ServerTypeName
import de.solidblocks.base.entities.TenantId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import de.solidblocks.cloud.backend.server.maintenance.ServerMaintenanceResult
import de.solidblocks.cloud.backend.server.maintenance.ServerMaintenanceStateStore
import de.solidblocks.cloud.backend.server.model.ServerMaintenanceResponse
import de.solidblocks.cloud.backend.server.model.ServerMaintenanceStatus
import de.solidblocks.cloud.backend.servertype.ServerTypeService
import de.solidblocks.cloud.backend.syft.SbomPackageEntry
import de.solidblocks.cloud.backend.syft.ServerSbomService
import de.solidblocks.cloud.model.Page
import de.solidblocks.cloud.model.providers.ProviderEntity
import de.solidblocks.cloud.model.references.ServerTypeEntityReference
import de.solidblocks.cloud.model.servers.ServerEntity
import de.solidblocks.cloud.model.servers.ServerStatus
import de.solidblocks.cloud.model.servertypes.DiskType
import de.solidblocks.cloud.model.servertypes.ServerTypeEntity
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import org.springframework.http.HttpStatus
import org.springframework.web.server.ResponseStatusException
import java.util.UUID

/**
 * What a SBOM read is scoped to, and what a server the caller cannot see answers. The stubs pass
 * the permissions as a value rather than a matcher, because [SolidblocksJwtPrincipal] derives them
 * from the tenant name into a data class, so two calls make equal ones.
 */
class ServersControllerTest {
    private val serverService = mock(ServerService::class.java)
    private val serverTypeService = mock(ServerTypeService::class.java)
    private val serverSbomService = mock(ServerSbomService::class.java)
    private val maintenanceStateStore = ServerMaintenanceStateStore()
    private val controller = ServersController(serverService, serverTypeService, serverSbomService, maintenanceStateStore)

    private val principal =
        SolidblocksJwtPrincipal(
            subject = "sub-1",
            email = "someone@example.com",
            groups = listOf("/acme"),
            tenant = TenantId(UUID.randomUUID()),
            tenantName = TenantName("acme"),
        )

    private val permissions = principal.permissions()

    private val web = server("web-1")

    @Test
    fun `the server in the path narrows the read to that one machine, and the search is handed on`() {
        `when`(serverService.get(web.id, permissions)).thenReturn(view(web))
        `when`(serverSbomService.packages(listOf(web), "openssl", 2, 10)).thenReturn(EMPTY_PAGE)

        controller.sbom(principal, id = web.id.uuid, search = "openssl", page = 2, pageSize = 10)

        verify(serverSbomService).packages(listOf(web), "openssl", 2, 10)
        // the whole workspace was never read: a named machine is the only machine
        verify(serverService, org.mockito.Mockito.never()).list(principal.tenant, permissions)
    }

    /** A machine the caller cannot see is a machine that is not there, not one with no packages. */
    @Test
    fun `a server the caller cannot see is not found`() {
        val unknown = UUID.randomUUID()
        `when`(serverService.get(ServerId(unknown), permissions)).thenReturn(null)

        shouldThrow<ResponseStatusException> {
            controller.sbom(principal, id = unknown, search = null, page = null, pageSize = null)
        }.statusCode shouldBe HttpStatus.NOT_FOUND

        verifyNoInteractions(serverSbomService)
    }

    @Test
    fun `getting a server the caller cannot see is not found`() {
        val unknown = UUID.randomUUID()
        `when`(serverService.get(ServerId(unknown), permissions)).thenReturn(null)

        shouldThrow<ResponseStatusException> {
            controller.get(principal, unknown)
        }.statusCode shouldBe HttpStatus.NOT_FOUND
    }

    @Test
    fun `gets the server the caller named`() {
        `when`(serverService.get(web.id, permissions)).thenReturn(view(web))

        val response = controller.get(principal, web.id.uuid)

        response.id shouldBe web.id.uuid.toString()
        response.name shouldBe "web-1"
        response.serverType shouldBe "cx22"
    }

    @Test
    fun `a server that was not checked since the start answers checked false`() {
        `when`(serverService.get(web.id, permissions)).thenReturn(view(web))

        controller.maintenance(principal, web.id.uuid) shouldBe ServerMaintenanceResponse.NOT_CHECKED
    }

    @Test
    fun `the maintenance of a server is its last check`() {
        `when`(serverService.get(web.id, permissions)).thenReturn(view(web))
        maintenanceStateStore.record(web.id, ServerMaintenanceResult.NotInstalled)

        controller.maintenance(principal, web.id.uuid).status shouldBe ServerMaintenanceStatus.NOT_INSTALLED
    }

    /** The state of a server the caller cannot see is not handed out. */
    @Test
    fun `the maintenance of a server the caller cannot see is not found`() {
        val unknown = UUID.randomUUID()
        `when`(serverService.get(ServerId(unknown), permissions)).thenReturn(null)
        maintenanceStateStore.record(ServerId(unknown), ServerMaintenanceResult.NotInstalled)

        shouldThrow<ResponseStatusException> {
            controller.maintenance(principal, unknown)
        }.statusCode shouldBe HttpStatus.NOT_FOUND
    }

    private fun view(server: ServerEntity) =
        ServerView(
            server = server,
            serverType = SERVER_TYPE,
            environment = null,
            // a server in no environment: the jobs that record either run per environment server
            status = ServerStatus.unknown,
            health = HealthStatus.unknown,
        )

    private fun server(name: String) =
        ServerEntity(
            id = ServerId(UUID.randomUUID()),
            resourceId = ServerResourceId(name),
            name = ServerName(name),
            serverType = ServerTypeEntityReference(SERVER_TYPE.id, SERVER_TYPE.name),
            ipAddressV4 = null,
            ipAddressV6 = null,
        )

    companion object {
        private val EMPTY_PAGE = Page(emptyList<SbomPackageEntry>(), total = 0, page = 0, pageSize = 25)

        private val SERVER_TYPE =
            ServerTypeEntity(
                id = ServerTypeId(UUID.randomUUID()),
                name = ServerTypeName("cx22"),
                provider = ProviderEntity(ProviderId(UUID.randomUUID()), ProviderName("hetzner-1"), type = "hetzner"),
                cpus = 2,
                memory = 4096,
                diskSize = 40,
                diskType = DiskType.SSD,
            )
    }
}
