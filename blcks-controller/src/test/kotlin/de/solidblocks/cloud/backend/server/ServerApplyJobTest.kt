package de.solidblocks.cloud.backend.server

import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.jobs.JobTurn
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.servers.EnvironmentServersRepository
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.ApplicationContext

/**
 * The apply is a one-shot the diff schedules, so it is built here the way the job factory builds
 * it rather than taken from the context.
 */
@BackendServiceTest
@DisableJobs
class ServerApplyJobTest
    @Autowired
    constructor(
        private val applicationContext: ApplicationContext,
        private val repository: EnvironmentServersRepository,
        private val service: ServerService,
    ) {
        private val job get() = ServerApplyJob(applicationContext, repository, service)

        /**
         * The apply takes the machine's lock, the one the destroy of a deployment on this server
         * takes. An apply queued before the delete was asked for would otherwise provision the
         * machine a destroy is emptying, and hold the lock the destroy waits for.
         */
        @Test
        fun `stands aside while a deployment is being taken off the machine`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val deployment =
                modelTestbed.deploymentsRepository.create(
                    fixture.service.id,
                    fixture.environment.id,
                    adminPermissions(),
                    version = 0,
                )

            job.turn(fixture.server) shouldBe JobTurn.Run

            modelTestbed.deploymentsRepository.requestDeletion(deployment.id, adminPermissions())
            job.turn(fixture.server).shouldBeInstanceOf<JobTurn.StandAside>()

            modelTestbed.deploymentsRepository.markDeleted(deployment.id).marked shouldBe true
            job.turn(fixture.server) shouldBe JobTurn.Run
        }
    }
