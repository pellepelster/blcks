package de.solidblocks.cloud.controller.admin

import de.solidblocks.base.entities.LogsAccountId
import de.solidblocks.base.entities.TenantId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.base.entities.TenantResourceId
import de.solidblocks.cloud.backend.provider.ProviderService
import de.solidblocks.cloud.backend.security.SolidblocksAdminPrincipal
import de.solidblocks.cloud.backend.server.ServerService
import de.solidblocks.cloud.backend.servertype.ServerTypeService
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.tenant.register.RegistrationService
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
import org.mockito.Mockito.never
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
        )

    @Test
    fun `a name no entity could carry is a not found rather than a raised name guard`() {
        // the name comes straight out of the path, and ':' is what the srn permission grammar
        // reserves - so nothing is stored under it and nothing can be
        val error =
            shouldThrow<ResponseStatusException> {
                controller.deleteTenant(SolidblocksAdminPrincipal, "not:a:name", force = null)
            }

        error.statusCode shouldBe HttpStatus.NOT_FOUND
    }

    // The default asks for the delete; only the flag wipes the tenant where the request is made.
    @Test
    fun `deleteTenant requests the delete, and wipes only when forced`() {
        val name = TenantName("tenant1")
        `when`(tenantService.requestDeletion(name, adminPermissions())).thenReturn(mock(TenantEntity::class.java))
        `when`(tenantService.delete(name)).thenReturn(true)

        controller.deleteTenant(SolidblocksAdminPrincipal, "tenant1", force = null)
        verify(tenantService).requestDeletion(name, adminPermissions())
        verify(tenantService, never()).delete(name)

        controller.deleteTenant(SolidblocksAdminPrincipal, "tenant1", force = true)
        verify(tenantService).delete(name)
    }

    @Test
    fun `a tenant that is not there is a not found`() {
        `when`(tenantService.requestDeletion(TenantName("tenant1"), adminPermissions())).thenReturn(null)

        val error =
            shouldThrow<ResponseStatusException> {
                controller.deleteTenant(SolidblocksAdminPrincipal, "tenant1", force = null)
            }

        error.statusCode shouldBe HttpStatus.NOT_FOUND
    }

    @Test
    fun `whoami returns the admin principal`() {
        controller.whoami(SolidblocksAdminPrincipal).principal shouldBe "admin"
    }

    @Test
    fun `listTenants maps the tenants to responses`() {
        val id = UUID.randomUUID()
        val tenant =
            TenantEntity(
                id = TenantId(id),
                name = TenantName("tenant1"),
                resourceId = TenantResourceId("abcdefghijkl"),
                logsAccountId = LogsAccountId(1),
                health = detachedHealth(id),
                status = detachedStatus(TenantStatus.ok, id),
                resourceGroups = emptyList(),
                environments = emptyList(),
            )
        `when`(tenantService.list(adminPermissions())).thenReturn(listOf(tenant))

        val response = controller.listTenants(SolidblocksAdminPrincipal).single()
        response.name shouldBe "tenant1"
        response.resourceId shouldBe "abcdefghijkl"
        response.status shouldBe TenantStatus.ok
        response.statusTone shouldBe StatusTone.ok
        response.health shouldBe "healthy"
    }
}
