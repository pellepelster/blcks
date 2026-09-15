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

/**
 * What a supersede that does not commit leaves behind.
 *
 * `DeploymentService.create` stops the jobs of the deployment it supersedes at once, because it
 * has to know whether a run is still in flight before it writes anything. The jobs of the new
 * deployment are only scheduled after the commit. Between the two the transaction can still be
 * rolled back, and the superseded deployment is then the active one again - it must not be left
 * with no job to reconcile it until the next restart.
 *
 * The drain itself is covered in `JobManagerTest`, and the refused drain in
 * `DeploymentSupersedeBusyTest`; this is about the window after a drain that went through.
 */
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

            // an environment refuses the version it already runs, so the supersede is of a newer one
            servicesRepository.update(service.id, mapOf("image" to "nginx:1.27"), adminPermissions())

            // `create` joins this transaction, so rolling it back is the failed commit a caller
            // cannot bring about on purpose
            transactions.execute { status ->
                deploymentService.create(service.id, fixture.environment.id, version = 1, adminPermissions())
                status.setRollbackOnly()
            }

            // nothing superseded it, so it is still what the pair runs
            val active = deploymentService.listActive(service.id, adminPermissions()).single()
            active.id shouldBe first.id

            // and it still has the job that reconciles it
            scheduler.hasJob(DIFF_JOB, first) shouldBe true
        }

        /** A supersede that commits hands the jobs over, which is the case the rollback must not break. */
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
            /** The two deployments of a pair share a job group, so the name is what tells the jobs apart. */
            private const val DIFF_JOB = "DeploymentDiffJob"
        }
    }
