package de.solidblocks.cloud.controller.jobs

import de.solidblocks.base.entities.TenantId
import de.solidblocks.base.entities.TenantResourceId
import de.solidblocks.cloud.api.resources.ResourceGroup
import de.solidblocks.cloud.controller.provisioner.mock.DiffBehaviour
import de.solidblocks.cloud.controller.provisioner.mock.Resource2
import de.solidblocks.cloud.controller.provisioner.mock.Resource2Provisioner
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.tenants.TenantEntity
import de.solidblocks.cloud.model.tenants.TenantStatus
import de.solidblocks.cloud.model.tenants.TenantsRepository
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.quartz.JobDataMap
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.ApplicationContext
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import java.util.UUID

/**
 * What the apply job does with its diff - through a real context-built [ProvisionerFactory], so
 * the wiring under test is the one production runs. The mock provisioner is registered as a bean
 * for exactly that reason: the factory collects it like any other provisioner.
 */
@BackendServiceTest
@DisableJobs
@Import(BaseResourceGroupApplyJobTest.MockProvisionerConfiguration::class)
class BaseResourceGroupApplyJobTest
    @Autowired
    constructor(
        private val applicationContext: ApplicationContext,
        private val tenantsRepository: TenantsRepository,
        private val mockProvisioner: Resource2Provisioner,
    ) {
        @TestConfiguration
        class MockProvisionerConfiguration {
            @Bean
            fun resource2Provisioner() = Resource2Provisioner()
        }

        /** An apply job over tenants, provisioning whatever the test says a tenant is made of. */
        private inner class TestApplyJob(
            private val resources: List<Resource2>,
        ) : BaseResourceGroupApplyJob<TenantEntity, TenantId, TenantResourceId, TenantStatus>(
                applicationContext,
                tenantsRepository,
                TestApplyJob::class,
                TenantStatus.idle,
                TenantStatus.working,
                TenantStatus.error,
            ) {
            override fun createResourceGroup(entity: TenantEntity) = ResourceGroup(entity.resourceId.id, resources)

            override fun parentEntity(entity: TenantEntity) = null

            override fun entityId(uuid: UUID) = TenantId(uuid)
        }

        @Test
        fun `a change that needs a re-create destroys the resource before applying it again`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            val name = randomName("resource")

            // exists already - which is exactly why the change cannot be applied in place
            mockProvisioner.resources[name] = Resource2(name, DiffBehaviour.up_to_date_or_missing)
            val changed = Resource2(name, DiffBehaviour.force_recreate_change)

            val status = TestApplyJob(listOf(changed)).entityStatus(tenant, null, JobDataMap())

            status shouldBe TenantStatus.idle
            mockProvisioner.isDestroyed(name) shouldBe true
            mockProvisioner.applyCount(name) shouldBe 1
        }

        @Test
        fun `an up to date resource is not re-applied beside a changed one`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            val settled = randomName("settled")
            val missing = randomName("missing")

            mockProvisioner.resources[settled] = Resource2(settled, DiffBehaviour.up_to_date_or_missing)

            val status =
                TestApplyJob(
                    listOf(
                        Resource2(settled, DiffBehaviour.up_to_date_or_missing),
                        Resource2(missing, DiffBehaviour.up_to_date_or_missing),
                    ),
                ).entityStatus(tenant, null, JobDataMap())

            status shouldBe TenantStatus.idle
            mockProvisioner.isApplied(missing) shouldBe true
            // already up to date, so applying it again would only re-run its provisioner for nothing
            mockProvisioner.applyCount(settled) shouldBe 0
        }

        @Test
        fun `a duplicate in the group fails the apply instead of provisioning beside it`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            val duplicate = randomName("duplicate")
            val innocent = randomName("innocent")

            val status =
                TestApplyJob(
                    listOf(
                        Resource2(duplicate, DiffBehaviour.duplicate_on_diff),
                        Resource2(innocent, DiffBehaviour.up_to_date_or_missing),
                    ),
                ).entityStatus(tenant, null, JobDataMap())

            status shouldBe TenantStatus.error
            mockProvisioner.isApplied(duplicate) shouldBe false
            mockProvisioner.isApplied(innocent) shouldBe false
        }
    }
