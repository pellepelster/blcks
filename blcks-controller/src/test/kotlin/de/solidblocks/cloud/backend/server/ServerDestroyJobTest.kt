package de.solidblocks.cloud.backend.server

import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.servers.EnvironmentServerEntity
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired

@BackendServiceTest
@DisableJobs
class ServerDestroyJobTest
    @Autowired
    constructor(
        private val job: ServerDestroyJob,
    ) {
        private fun reread(
            modelTestbed: ModelTestbed,
            server: EnvironmentServerEntity,
        ) = modelTestbed.environmentServersRepository.get(server.id, adminPermissions())!!

        @Test
        fun `retires once the destroy is complete, not while it is asked for`(modelTestbed: ModelTestbed) {
            val server = modelTestbed.serviceFixture().server
            modelTestbed.serversRepository.requestDeletion(server.id, adminPermissions())
            job.isRetired(reread(modelTestbed, server)) shouldBe false

            modelTestbed.serversRepository.markDeleted(server.id) shouldBe true

            job.isRetired(reread(modelTestbed, server)) shouldBe true
        }

        /**
         * The request is checked once, when it is recorded; a deployment can still land on the
         * machine after it, so every run asks again rather than taking the machine apart under one.
         */
        @Test
        fun `holds the destroy back while a service is deployed on the machine`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            job.destroyAllowed(fixture.server) shouldBe true

            val deployment =
                modelTestbed.deploymentsRepository.create(
                    fixture.service.id,
                    fixture.environment.id,
                    adminPermissions(),
                    version = 0,
                )

            job.destroyAllowed(fixture.server) shouldBe false

            // it skips rather than retires, so the run after the deployment is deleted takes it
            modelTestbed.deploymentsRepository.requestDeletion(deployment.id, adminPermissions())
            modelTestbed.deploymentsRepository.markDeleted(deployment.id) shouldBe true

            job.destroyAllowed(fixture.server) shouldBe true
        }

        @Test
        fun `waits for no parent`(modelTestbed: ModelTestbed) {
            job.parentEntity(modelTestbed.serviceFixture().server).shouldBeNull()
        }
    }
