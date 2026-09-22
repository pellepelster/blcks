package de.solidblocks.cloud.controller.jobs

import de.solidblocks.base.entities.TenantId
import de.solidblocks.base.entities.TenantResourceId
import de.solidblocks.cloud.api.resources.ResourceGroup
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.backend.status.EntityStatusService
import de.solidblocks.cloud.controller.provisioner.mock.DiffBehaviour
import de.solidblocks.cloud.controller.provisioner.mock.Resource2
import de.solidblocks.cloud.controller.provisioner.mock.Resource2Provisioner
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.log.ActivityLogEntity
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.tenants.TenantEntity
import de.solidblocks.cloud.model.tenants.TenantStatus
import de.solidblocks.cloud.model.tenants.TenantsRepository
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test
import org.quartz.JobDataMap
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.ApplicationContext
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import java.util.UUID

/**
 * What the diff job records in the activity log - through a real context-built
 * [ProvisionerFactory], the way [BaseResourceGroupApplyJobTest] does, so the diff under test is
 * one the production wiring produced rather than a hand-built list.
 */
@BackendServiceTest
@DisableJobs
@Import(BaseResourceGroupDiffJobTest.MockProvisionerConfiguration::class)
class BaseResourceGroupDiffJobTest
    @Autowired
    constructor(
        private val applicationContext: ApplicationContext,
        private val tenantsRepository: TenantsRepository,
        private val activityLogService: ActivityLogService,
        private val entityStatusService: EntityStatusService,
        private val mockProvisioner: Resource2Provisioner,
    ) {
        @TestConfiguration
        class MockProvisionerConfiguration {
            @Bean
            fun resource2Provisioner() = Resource2Provisioner()
        }

        /** A diff job over tenants, diffing whatever the test says a tenant is made of. */
        private inner class TestDiffJob(
            private val resources: List<Resource2>,
            workingStatus: TenantStatus = TenantStatus.working,
        ) : BaseResourceGroupDiffJob<TenantEntity, TenantId, TenantResourceId, TenantStatus>(
                applicationContext,
                tenantsRepository,
                TestDiffJob::class,
                TenantStatus.idle,
                TenantStatus.pending,
                workingStatus,
                TenantStatus.error,
            ) {
            override fun createResourceGroup(entity: TenantEntity) = ResourceGroup(entity.resourceId.id, resources)

            override fun parentEntity(entity: TenantEntity) = null

            override fun entityId(uuid: UUID) = TenantId(uuid)

            /** The scheduling is [BaseResourceGroupDiffJobTest]'s business elsewhere. */
            override fun onDiff(
                entity: TenantEntity,
                currentStatus: TenantStatus?,
            ) {
            }
        }

        private fun allEntries(tenant: TenantEntity) = activityLogService.logs(adminPermissions(), tenant.id).items

        /**
         * What [block] added to [tenant]'s log, oldest first - by id, because uuid v7 ids order a
         * batch written within one timestamp. Only what it added: setting a tenant up records
         * lines of its own, and those are not what these tests are about.
         */
        private fun <T> recorded(
            tenant: TenantEntity,
            block: () -> T,
        ): List<ActivityLogEntity> {
            val before = allEntries(tenant).map { it.id }.toSet()
            block()
            return allEntries(tenant).filterNot { it.id in before }.sortedBy { it.id.uuid.toString() }
        }

        @Test
        fun `a diff finding changes records the resource and its changes under it`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            val name = randomName("resource")

            lateinit var status: TenantStatus
            val entries =
                recorded(tenant) {
                    status =
                        TestDiffJob(listOf(Resource2(name, DiffBehaviour.change_no_recreate)))
                            .entityStatus(tenant, null, JobDataMap())
                }

            status shouldBe TenantStatus.pending
            entries.map { it.line } shouldContainExactly
                listOf(
                    "resource resource2 '$name' has changes",
                    "change_no_recreate changed",
                )
            entries.first().parent.shouldBeNull()
            entries.last().parent shouldBe entries.first().id
            entries.first().severity shouldBe ActivityLogSeverity.info
        }

        @Test
        fun `a missing resource is recorded on its own line`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            val name = randomName("resource")

            val entries =
                recorded(tenant) {
                    TestDiffJob(listOf(Resource2(name, DiffBehaviour.up_to_date_or_missing)))
                        .entityStatus(tenant, null, JobDataMap())
                }

            entries.map { it.line } shouldContainExactly listOf("resource resource2 '$name' is missing")
        }

        @Test
        fun `an up to date resource is not recorded beside a changed one`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            val settled = randomName("settled")
            val changed = randomName("changed")

            mockProvisioner.resources[settled] = Resource2(settled, DiffBehaviour.up_to_date_or_missing)

            val entries =
                recorded(tenant) {
                    TestDiffJob(
                        listOf(
                            Resource2(settled, DiffBehaviour.up_to_date_or_missing),
                            Resource2(changed, DiffBehaviour.change_no_recreate),
                        ),
                    ).entityStatus(tenant, null, JobDataMap())
                }

            entries.map { it.line } shouldContainExactly
                listOf(
                    "resource resource2 '$changed' has changes",
                    "change_no_recreate changed",
                )
        }

        @Test
        fun `a diff finding no changes records nothing`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            val name = randomName("resource")

            mockProvisioner.resources[name] = Resource2(name, DiffBehaviour.up_to_date_or_missing)

            lateinit var status: TenantStatus
            val entries =
                recorded(tenant) {
                    status =
                        TestDiffJob(listOf(Resource2(name, DiffBehaviour.up_to_date_or_missing)))
                            .entityStatus(tenant, null, JobDataMap())
                }

            status shouldBe TenantStatus.idle
            entries.shouldBeEmpty()
        }

        @Test
        fun `an entity that is already pending records nothing`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            lateinit var status: TenantStatus
            val entries =
                recorded(tenant) {
                    status =
                        TestDiffJob(listOf(Resource2(randomName("resource"), DiffBehaviour.change_no_recreate)))
                            .entityStatus(tenant, TenantStatus.pending, JobDataMap())
                }

            status shouldBe TenantStatus.pending
            entries.shouldBeEmpty()
        }

        /** The gate that keeps a diff off an entity its own apply job is halfway through. */
        @Test
        fun `an entity an apply is working on is not diffed at all`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            entityStatusService.updateStatus(tenant, TenantStatus.working)

            val entries =
                recorded(tenant) {
                    TestDiffJob(listOf(Resource2(randomName("resource"), DiffBehaviour.change_no_recreate)))
                        .executeForEntity(tenant, JobDataMap()) shouldBe true
                }

            entries.shouldBeEmpty()
            entityStatusService.latest(tenant)?.status shouldBe TenantStatus.working
        }

        @Test
        fun `a working status the diff also reports is refused`() {
            val exception = shouldThrow<IllegalArgumentException> { TestDiffJob(emptyList(), TenantStatus.pending) }

            exception.message.toString() shouldContain "'workingStatus' pending is also a status this diff reports"
        }

        @Test
        fun `a diff that cannot run is recorded as an error`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            lateinit var status: TenantStatus
            val entries =
                recorded(tenant) {
                    status =
                        TestDiffJob(listOf(Resource2(randomName("resource"), DiffBehaviour.error_on_diff)))
                            .entityStatus(tenant, null, JobDataMap())
                }

            status shouldBe TenantStatus.error
            entries.single().severity shouldBe ActivityLogSeverity.error
        }

        @Test
        fun `an entity that is already in error records nothing`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            val entries =
                recorded(tenant) {
                    TestDiffJob(listOf(Resource2(randomName("resource"), DiffBehaviour.error_on_diff)))
                        .entityStatus(tenant, TenantStatus.error, JobDataMap())
                }

            entries.shouldBeEmpty()
        }
    }
