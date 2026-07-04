package de.solidblocks.cloud.backend.register

import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.backend.resourcegroup.ResourceGroupService
import de.solidblocks.cloud.backend.tenant.TenantsService
import de.solidblocks.cloud.model.ModelConstants.DEFAULT_RESOURCE_GROUP_NAME
import de.solidblocks.cloud.model.entities.ResourceGroupName
import de.solidblocks.cloud.model.entities.TenantName
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import java.util.UUID

@SpringBootTest(
    classes = [
        BackendServiceTestConfiguration::class,
    ],
)
@ExtendWith(ModelTestbedExtension::class)
class TenantProvisionerTest
    @Autowired
    constructor(
        private val tenantProvisioner: TenantProvisioner,
        private val tenantsService: TenantsService,
        private val resourceGroupService: ResourceGroupService,
    ) {
        @Test
        fun `provision creates a default resource group for the tenant`() {
            val name = randomName("tenant")

            tenantProvisioner.provision(name, UUID.randomUUID().toString())

            val tenant = tenantsService.getByName(TenantName(name), adminPermissions())
            tenant.shouldNotBeNull()

            val resourceGroup = resourceGroupService.getDefault(tenant.id, adminPermissions())
            resourceGroup.shouldNotBeNull()
            resourceGroup.name shouldBe ResourceGroupName(DEFAULT_RESOURCE_GROUP_NAME)
        }
    }
