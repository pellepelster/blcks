package de.solidblocks.cloud.controller.tenant.register

import de.solidblocks.base.entities.ResourceGroupName
import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.backend.resourcegroup.ResourceGroupService
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.model.ModelConstants.DEFAULT_RESOURCE_GROUP_NAME
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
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
    }
