package de.solidblocks.cloud.backend.admin

import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.backend.provider.ProviderService
import de.solidblocks.cloud.backend.register.RegistrationService
import de.solidblocks.cloud.backend.security.SolidblocksAdminPrincipal
import de.solidblocks.cloud.backend.servertype.ServerTypeService
import de.solidblocks.cloud.backend.tenant.TenantsService
import de.solidblocks.cloud.model.entities.HealthId
import de.solidblocks.cloud.model.entities.StatusId
import de.solidblocks.cloud.model.entities.TenantId
import de.solidblocks.cloud.model.entities.TenantName
import de.solidblocks.cloud.model.entities.TenantResourceId
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.status.HealthEntity
import de.solidblocks.cloud.model.status.StatusEntity
import de.solidblocks.cloud.model.status.StatusTone
import de.solidblocks.cloud.model.tenants.TenantEntity
import de.solidblocks.cloud.model.tenants.TenantStatus
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.time.Instant
import java.util.UUID

class AdminControllerTest {
    private val tenantsService = mock(TenantsService::class.java)

    private val controller =
        AdminController(
            mock(RegistrationService::class.java),
            mock(ProviderService::class.java),
            mock(ServerTypeService::class.java),
            tenantsService,
        )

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
                health = HealthEntity(HealthId(UUID.randomUUID()), id, HealthStatus.healthy, Instant.now()),
                status = StatusEntity(StatusId(UUID.randomUUID()), id, TenantStatus.ok, Instant.now()),
                resourceGroups = emptyList(),
                environments = emptyList(),
            )
        `when`(tenantsService.list(adminPermissions())).thenReturn(listOf(tenant))

        val response = controller.listTenants(SolidblocksAdminPrincipal).single()
        response.name shouldBe "tenant1"
        response.resourceId shouldBe "abcdefghijkl"
        response.status shouldBe TenantStatus.ok
        response.statusTone shouldBe StatusTone.ok
        response.health shouldBe "healthy"
    }
}
