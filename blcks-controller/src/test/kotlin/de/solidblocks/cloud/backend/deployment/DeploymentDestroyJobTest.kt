package de.solidblocks.cloud.backend.deployment

import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired

@BackendServiceTest
@DisableJobs
class DeploymentDestroyJobTest
    @Autowired
    constructor(
        private val job: DeploymentDestroyJob,
    ) {
        private fun deployment(modelTestbed: ModelTestbed): DeploymentEntity {
            val fixture = modelTestbed.serviceFixture()
            return modelTestbed.deploymentsRepository.create(
                fixture.service.id,
                fixture.environment.id,
                adminPermissions(),
                version = 0,
            )
        }

        private fun reread(
            modelTestbed: ModelTestbed,
            deployment: DeploymentEntity,
        ) = modelTestbed.deploymentsRepository.get(deployment.id, adminPermissions())!!

        @Test
        fun `retires once the delete is complete, not while it is asked for`(modelTestbed: ModelTestbed) {
            val deployment = deployment(modelTestbed)
            modelTestbed.deploymentsRepository.requestDeletion(deployment.id, adminPermissions())
            job.isDeletionRequested(reread(modelTestbed, deployment)) shouldBe false

            modelTestbed.deploymentsRepository.markDeleted(deployment.id).marked shouldBe true

            job.isDeletionRequested(reread(modelTestbed, deployment)) shouldBe true
        }

        /**
         * The machine's lock, the one [DeploymentApplyJob.lockName] takes: an apply of the same
         * deployment is what the destroy must never run beside.
         */
        @Test
        fun `locks on the machine like the apply job`(modelTestbed: ModelTestbed) {
            val deployment = deployment(modelTestbed)

            job.lockName(deployment) shouldBe deployment.server!!.id.toString()
        }

        @Test
        fun `waits for no parent`(modelTestbed: ModelTestbed) {
            job.parentEntity(deployment(modelTestbed)).shouldBeNull()
        }
    }
