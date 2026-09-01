package de.solidblocks.cloud.controller.services.postgresqlstandalone

import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.controller.testsupport.FakeDeploymentHealthContext
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.core.secret.SecretService
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.net.ServerSocket

@BackendServiceTest
@DisableJobs
class PostgresqlStandaloneServiceHealthCheckTest
    @Autowired
    constructor(
        private val postgresqlStandaloneService: PostgresqlStandaloneService,
        private val secretService: SecretService,
    ) {
        private fun deployment(modelTestbed: ModelTestbed): DeploymentEntity {
            val fixture = modelTestbed.serviceFixture()
            return modelTestbed.deploymentsRepository.create(
                fixture.service.id,
                fixture.environment.id,
                adminPermissions(),
                version = 0,
                server = fixture.server.id,
            )
        }

        /** A port nothing listens on: taken, then given back before the probe runs. */
        private fun closedPort(): Int = ServerSocket(0).use { it.localPort }

        /**
         * A cluster that does not answer throws out of the probe. The job is what turns that into
         * `unhealthy`, so the check itself does not have to know what a failure is called.
         */
        @Test
        fun `an instance that does not answer fails the probe`(modelTestbed: ModelTestbed) {
            val deployment = deployment(modelTestbed)
            secretService.create(SecretType.ServicePostgresqlPassword, deployment.service.id, "instance-secret")
            val closed = closedPort()

            val context = FakeDeploymentHealthContext(deployment, forwardTo = { closed })

            shouldThrow<Exception> { postgresqlStandaloneService.healthCheck(context) }
            // the port the instance listens on is the one the check asks for
            context.forwarded shouldContainExactly listOf(PostgresqlStandaloneService.PORT)
        }

        /**
         * A service created before the secret existed has no superuser password. That is not a
         * fault of the instance, so the check says nothing rather than reporting it broken - and
         * it opens no session to find out.
         */
        @Test
        fun `an instance without a superuser password reports no health and probes nothing`(modelTestbed: ModelTestbed) {
            val deployment = deployment(modelTestbed)

            val context = FakeDeploymentHealthContext(deployment)

            postgresqlStandaloneService.healthCheck(context) shouldBe HealthStatus.unknown
            context.forwarded.shouldContainExactly(emptyList())
        }
    }
