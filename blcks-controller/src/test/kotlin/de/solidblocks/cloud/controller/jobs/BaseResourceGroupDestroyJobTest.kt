package de.solidblocks.cloud.controller.jobs

import de.solidblocks.base.entities.TenantId
import de.solidblocks.base.entities.TenantResourceId
import de.solidblocks.cloud.api.resources.BaseInfrastructureResource
import de.solidblocks.cloud.api.resources.ResourceGroup
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.controller.provisioner.mock.DiffBehaviour
import de.solidblocks.cloud.controller.provisioner.mock.Resource1
import de.solidblocks.cloud.controller.provisioner.mock.Resource1Provisioner
import de.solidblocks.cloud.controller.provisioner.mock.Resource2
import de.solidblocks.cloud.controller.provisioner.mock.Resource2Provisioner
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.tenants.TenantEntity
import de.solidblocks.cloud.model.tenants.TenantStatus
import de.solidblocks.cloud.model.tenants.TenantsRepository
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainInOrder
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.quartz.JobDataMap
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.ApplicationContext
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import java.util.UUID

/**
 * What the destroy job does with its group - through a real context-built [ProvisionerFactory],
 * as [BaseResourceGroupApplyJobTest] does. Two mock provisioners: [Resource2Provisioner] can
 * destroy, [Resource1Provisioner] cannot, which is the gap the job has to report rather than
 * retry.
 */
@BackendServiceTest
@DisableJobs
@Import(BaseResourceGroupDestroyJobTest.MockProvisionerConfiguration::class)
class BaseResourceGroupDestroyJobTest
    @Autowired
    constructor(
        private val applicationContext: ApplicationContext,
        private val tenantsRepository: TenantsRepository,
        private val activityLogService: ActivityLogService,
        private val destroyable: Resource2Provisioner,
    ) {
        @TestConfiguration
        class MockProvisionerConfiguration {
            @Bean
            fun resource2Provisioner() = Resource2Provisioner()

            @Bean
            fun resource1Provisioner() = Resource1Provisioner()
        }

        @AfterEach
        fun resetProvisioner() {
            destroyable.destroyResult = true
        }

        /** A destroy job over tenants, taking down whatever the test says a tenant is made of. */
        private inner class TestDestroyJob(
            private val resources: List<BaseInfrastructureResource<*>>,
        ) : BaseResourceGroupDestroyJob<TenantEntity, TenantId, TenantResourceId, TenantStatus>(
                applicationContext,
                tenantsRepository,
                TestDestroyJob::class,
                TenantStatus.ok,
                TenantStatus.working,
                TenantStatus.error,
            ) {
            var destroyedEntity: TenantEntity? = null
            var skipped: List<BaseInfrastructureResource<*>>? = null

            override fun createResourceGroup(entity: TenantEntity) = ResourceGroup(entity.resourceId.id, resources)

            override fun afterDestroy(
                entity: TenantEntity,
                skipped: List<BaseInfrastructureResource<*>>,
            ) {
                destroyedEntity = entity
                this.skipped = skipped
            }

            override fun parentEntity(entity: TenantEntity) = null

            override fun entityId(uuid: UUID) = TenantId(uuid)
        }

        private fun existing(name: String): Resource2 {
            val resource = Resource2(name, DiffBehaviour.up_to_date_or_missing)
            destroyable.resources[name] = resource
            return resource
        }

        private fun logLines(tenant: TenantEntity) = activityLogService.logs(adminPermissions(), tenant.id).entries.map { it.line }

        @Test
        fun `destroys dependents before what they depend on`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            val parent = existing(randomName("parent"))
            val child = Resource2(randomName("child"), DiffBehaviour.up_to_date_or_missing, dependsOn = setOf(parent))
            destroyable.resources[child.name] = child

            val job = TestDestroyJob(listOf(parent, child))
            val status = job.entityStatus(tenant, null, JobDataMap())

            status shouldBe TenantStatus.ok
            // the reverse of the apply order: a child stands on its parent, so it goes first
            destroyable.destroyedResources.filter { it == parent.name || it == child.name } shouldContainInOrder
                listOf(child.name, parent.name)
            job.destroyedEntity?.id shouldBe tenant.id
            job.skipped.shouldBeEmptyList()
        }

        @Test
        fun `a resource that is already gone is skipped, so a repeated run costs nothing`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            val gone = Resource2(randomName("gone"), DiffBehaviour.up_to_date_or_missing)

            val job = TestDestroyJob(listOf(gone))
            val status = job.entityStatus(tenant, null, JobDataMap())

            status shouldBe TenantStatus.ok
            destroyable.isDestroyed(gone.name) shouldBe false
            job.destroyedEntity?.id shouldBe tenant.id
        }

        @Test
        fun `a failed destroy is an error and afterDestroy is not called`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            val stubborn = existing(randomName("stubborn"))
            destroyable.destroyResult = false

            val job = TestDestroyJob(listOf(stubborn))
            val status = job.entityStatus(tenant, null, JobDataMap())

            status shouldBe TenantStatus.error
            destroyable.isDestroyed(stubborn.name) shouldBe true
            job.destroyedEntity.shouldBeNull()
            logLines(tenant).joinToString("\n") shouldContain "destroying ${stubborn.logText()} failed"
        }

        /** No retry closes this gap, so it is named rather than failed on forever. */
        @Test
        fun `a resource no provisioner destroys is skipped, named in the log and handed to afterDestroy`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            val undestroyable = Resource1(randomName("undestroyable"), DiffBehaviour.up_to_date_or_missing)
            val destroyableResource = existing(randomName("destroyable"))

            val job = TestDestroyJob(listOf(undestroyable, destroyableResource))
            val status = job.entityStatus(tenant, null, JobDataMap())

            status shouldBe TenantStatus.ok
            destroyable.isDestroyed(destroyableResource.name) shouldBe true
            job.skipped?.map { it.name } shouldBe listOf(undestroyable.name)
            logLines(tenant).joinToString("\n") shouldContain "${undestroyable.logText()} cannot be destroyed"
        }

        /** A database goes with the roles of its instance: nothing stays behind, and nothing is warned about. */
        @Test
        fun `a resource no provisioner destroys goes with the destroyable one it depends on`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            val carrier = existing(randomName("carrier"))
            val carried = Resource1(randomName("carried"), DiffBehaviour.up_to_date_or_missing, dependsOn = setOf(carrier))

            val job = TestDestroyJob(listOf(carrier, carried))
            val status = job.entityStatus(tenant, null, JobDataMap())

            status shouldBe TenantStatus.ok
            destroyable.isDestroyed(carrier.name) shouldBe true
            job.skipped.shouldBeEmptyList()
            logLines(tenant).joinToString("\n") shouldContain "${carried.logText()} goes with ${carrier.logText()}"
        }

        private fun List<BaseInfrastructureResource<*>>?.shouldBeEmptyList() {
            this?.shouldBeEmpty()
        }
    }
