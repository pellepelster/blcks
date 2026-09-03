package de.solidblocks.cloud.controller.services.postgresqlstandalone

import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.controller.testsupport.FakeDeploymentHealthContext
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.cloud.model.serviceenvironments.ServiceEnvironmentEntity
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
        /** The deployment to probe, and the pair its superuser password belongs to. */
        private fun deployment(modelTestbed: ModelTestbed): Pair<DeploymentEntity, ServiceEnvironmentEntity> {
            val fixture = modelTestbed.serviceFixture()
            val deployment =
                modelTestbed.deploymentsRepository.create(
                    fixture.service.id,
                    fixture.environment.id,
                    adminPermissions(),
                    version = 0,
                )
            return deployment to fixture.serviceEnvironment
        }

        /** A port nothing listens on: taken, then given back before the probe runs. */
        private fun closedPort(): Int = ServerSocket(0).use { it.localPort }

        /**
         * A cluster that does not answer throws out of the probe. The job is what turns that into
         * `unhealthy`, so the check itself does not have to know what a failure is called.
         */
        @Test
        fun `an instance that does not answer fails the probe`(modelTestbed: ModelTestbed) {
            val (deployment, _) = deployment(modelTestbed)
            val closed = closedPort()

            val context =
                FakeDeploymentHealthContext(
                    deployment,
                    forwardTo = { closed },
                    secrets = mapOf(SecretType.ServicePostgresqlSuperuserPassword.secretName to "instance-secret"),
                )

            shouldThrow<Exception> { postgresqlStandaloneService.healthCheck(context) }
            // the port the instance listens on is the one the check asks for
            context.forwarded shouldContainExactly listOf(PostgresqlStandaloneService.PORT)
            // and the password came from the deployment, not from whatever the pair holds now
            context.read shouldContainExactly listOf(SecretType.ServicePostgresqlSuperuserPassword.secretName)
        }

        /**
         * An instance whose superuser password went missing cannot be probed. That is not a fault
         * of the instance, so the check says nothing rather than reporting it broken - and it
         * opens no session to find out.
         *
         * The pair holds a password all the same, and the probe does not reach for it: what a
         * probe may log in with is what its deployment rolled out with, and a password the pair
         * gained since is one the instance has never been told.
         */
        @Test
        fun `an instance without a superuser password reports no health and probes nothing`(modelTestbed: ModelTestbed) {
            val (deployment, serviceEnvironment) = deployment(modelTestbed)
            secretService.create(SecretType.ServicePostgresqlSuperuserPassword, serviceEnvironment.id, "not-what-was-deployed")

            val context = FakeDeploymentHealthContext(deployment)

            postgresqlStandaloneService.healthCheck(context) shouldBe HealthStatus.unknown
            context.forwarded.shouldContainExactly(emptyList())
        }
    }
