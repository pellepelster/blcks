package de.solidblocks.cloud.controller.tenant.register

import de.solidblocks.base.entities.ResourceGroupName
import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.backend.resourcegroup.ResourceGroupService
import de.solidblocks.cloud.backend.user.UserService
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.model.ModelConstants.DEFAULT_RESOURCE_GROUP_NAME
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.util.UUID

@BackendServiceTest
class TenantProvisionerTest
    @Autowired
    constructor(
        private val tenantProvisioner: TenantProvisioner,
        private val tenantService: TenantService,
        private val resourceGroupService: ResourceGroupService,
        private val activityLogService: ActivityLogService,
        private val userService: UserService,
    ) {
        @Test
        fun `provision creates a default resource group for the tenant`() {
            val name = randomName("tenant")

            tenantProvisioner.provision(name, UUID.randomUUID().toString())

            val tenant = tenantService.getByName(TenantName(name), adminPermissions())
            tenant.shouldNotBeNull()

            val resourceGroup = resourceGroupService.getDefault(tenant.id, adminPermissions())
            resourceGroup.shouldNotBeNull()
            resourceGroup.name shouldBe ResourceGroupName(DEFAULT_RESOURCE_GROUP_NAME)
        }

        @Test
        fun `provision logs the tenant and its first user, and names the user by resource id`() {
            val name = randomName("tenant")
            val sub = UUID.randomUUID().toString()

            tenantProvisioner.provision(name, sub)

            val tenant = tenantService.getByName(TenantName(name), adminPermissions())
            tenant.shouldNotBeNull()
            val user = userService.getBySub(sub)
            user.shouldNotBeNull()

            // the user hangs off the tenant, which is the whole scope of a user, and the name of
            // a user is PII, so the entry carries the resource id and not the name
            val lines = activityLogService.logs(adminPermissions(), tenant.id).entries.map { it.line }
            lines shouldContain "account '${tenant.name.name}' created"
            lines shouldContain "user created (${user.resourceId.id})"
            lines.none { it.contains(name) && it.startsWith("user") } shouldBe true
        }
    }
