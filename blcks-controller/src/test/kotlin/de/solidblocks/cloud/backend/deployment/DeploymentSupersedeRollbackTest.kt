package de.solidblocks.cloud.backend.deployment

import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.controller.testsupport.hasJob
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.services.ServicesRepository
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.quartz.Scheduler
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate

@BackendServiceTest
class DeploymentSupersedeRollbackTest
    @Autowired
    constructor(
        private val deploymentService: DeploymentService,
        private val servicesRepository: ServicesRepository,
        private val scheduler: Scheduler,
        transactionManager: PlatformTransactionManager,
    ) {
        private val transactions = TransactionTemplate(transactionManager)

        @Test
        fun `a supersede that is rolled back gives the superseded deployment its jobs back`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.resourceGroupFixture()
            val service =
                servicesRepository.create(fixture.resourceGroup.id, randomName("service"), "pages", adminPermissions())

            val first = deploymentService.create(service.id, fixture.environment.id, version = 0, adminPermissions())
            scheduler.hasJob(DIFF_JOB, first) shouldBe true

            servicesRepository.update(service.id, mapOf("image" to "nginx:1.27"), adminPermissions())

            transactions.execute { status ->
                deploymentService.create(service.id, fixture.environment.id, version = 1, adminPermissions())
                status.setRollbackOnly()
            }

            val active = deploymentService.listActive(service.id, adminPermissions()).single()
            active.id shouldBe first.id

            scheduler.hasJob(DIFF_JOB, first) shouldBe true
        }

        @Test
        fun `a supersede that commits leaves the jobs on the new deployment`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.resourceGroupFixture()
            val service =
                servicesRepository.create(fixture.resourceGroup.id, randomName("service"), "pages", adminPermissions())

            deploymentService.create(service.id, fixture.environment.id, version = 0, adminPermissions())
            servicesRepository.update(service.id, mapOf("image" to "nginx:1.27"), adminPermissions())

            val second = deploymentService.create(service.id, fixture.environment.id, version = 1, adminPermissions())

            deploymentService
                .listActive(service.id, adminPermissions())
                .single()
                .id shouldBe second.id
            scheduler.hasJob(DIFF_JOB, second) shouldBe true
        }

        companion object {
            private const val DIFF_JOB = "DeploymentDiffJob"
        }
    }
