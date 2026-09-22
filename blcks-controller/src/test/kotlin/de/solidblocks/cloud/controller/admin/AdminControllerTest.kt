package de.solidblocks.cloud.controller.admin

import de.solidblocks.base.entities.LogsAccountId
import de.solidblocks.base.entities.TenantId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.base.entities.TenantResourceId
import de.solidblocks.cloud.backend.domain.DomainService
import de.solidblocks.cloud.backend.model.Paging
import de.solidblocks.cloud.backend.provider.ProviderService
import de.solidblocks.cloud.backend.security.SolidblocksAdminPrincipal
import de.solidblocks.cloud.backend.server.ServerService
import de.solidblocks.cloud.backend.servertype.ServerTypeService
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.tenant.register.RegistrationService
import de.solidblocks.cloud.model.Page
import de.solidblocks.cloud.model.detachedHealth
import de.solidblocks.cloud.model.detachedStatus
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.status.StatusTone
import de.solidblocks.cloud.model.tenants.TenantEntity
import de.solidblocks.cloud.model.tenants.TenantStatus
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.http.HttpStatus
import org.springframework.web.server.ResponseStatusException
import java.util.UUID

class AdminControllerTest {
    private val tenantService = mock(TenantService::class.java)

    private val controller =
        AdminController(
            mock(RegistrationService::class.java),
            mock(ProviderService::class.java),
            mock(ServerTypeService::class.java),
            tenantService,
            mock(ServerService::class.java),
            mock(DomainService::class.java),
        )

    private fun tenant(id: UUID = UUID.randomUUID()) =
        TenantEntity(
            id = TenantId(id),
            name = TenantName("tenant1"),
            resourceId = TenantResourceId("abcdefghijkl"),
            logsAccountId = LogsAccountId(1),
            health = detachedHealth(id),
            status = detachedStatus(TenantStatus.idle, id),
            resourceGroups = emptyList(),
            environments = emptyList(),
        )

    @Test
    fun `a name no entity could carry is a not found rather than a raised name guard`() {
        // the name comes straight out of the path, and ':' is what the srn permission grammar
        // reserves - so nothing is stored under it and nothing can be
        val error =
            shouldThrow<ResponseStatusException> {
                controller.requestDeletion(SolidblocksAdminPrincipal, "not:a:name")
            }

        error.statusCode shouldBe HttpStatus.NOT_FOUND
    }

    @Test
    fun `requestDeletion asks for the delete, removes nothing itself, and answers the tenant`() {
        val name = TenantName("tenant1")
        `when`(tenantService.requestDeletion(name, adminPermissions())).thenReturn(tenant())

        // the answer is what the peers of this endpoint give: the entity as it stands after the
        // request, so a caller reads the status the request left behind rather than an empty body
        controller.requestDeletion(SolidblocksAdminPrincipal, "tenant1").name shouldBe "tenant1"

        verify(tenantService).requestDeletion(name, adminPermissions())
    }

    @Test
    fun `a tenant that is not there is a not found`() {
        `when`(tenantService.requestDeletion(TenantName("tenant1"), adminPermissions())).thenReturn(null)

        val error =
            shouldThrow<ResponseStatusException> {
                controller.requestDeletion(SolidblocksAdminPrincipal, "tenant1")
            }

        error.statusCode shouldBe HttpStatus.NOT_FOUND
    }

    @Test
    fun `whoami returns the admin principal`() {
        controller.whoami(SolidblocksAdminPrincipal).principal shouldBe "admin"
    }

    @Test
    fun `listTenants maps the tenants to responses`() {
        val tenant = tenant()
        `when`(tenantService.page(adminPermissions(), Paging.DEFAULT_PAGE, Paging.DEFAULT_PAGE_SIZE))
            .thenReturn(Page(listOf(tenant), total = 1, page = 0, pageSize = Paging.DEFAULT_PAGE_SIZE))

        val response = controller.listTenants(SolidblocksAdminPrincipal).items.single()
        response.name shouldBe "tenant1"
        response.resourceId shouldBe "abcdefghijkl"
        response.status shouldBe TenantStatus.idle
        response.statusTone shouldBe StatusTone.ok
        response.health shouldBe "healthy"
    }
}
