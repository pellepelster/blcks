package de.solidblocks.cloud.backend.deployment

import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.model.entities.EnvironmentId
import de.solidblocks.cloud.model.entities.ServerId
import de.solidblocks.cloud.model.entities.ServiceId
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.servers.EnvironmentServersRepository
import de.solidblocks.cloud.model.servers.ServersRepository
import de.solidblocks.cloud.model.services.ServicesRepository
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import java.util.UUID

@SpringBootTest(
    classes = [
        BackendServiceTestConfiguration::class,
    ],
)
@ExtendWith(ModelTestbedExtension::class)
class DeploymentServiceTest
    @Autowired
    constructor(
        private val deploymentService: DeploymentService,
        private val servicesRepository: ServicesRepository,
        private val serversRepository: ServersRepository,
        private val environmentServersRepository: EnvironmentServersRepository,
    ) {
        data class Fixture(
            val service: ServiceId,
            val server: ServerId,
            val environment: EnvironmentId,
        )

        private fun fixture(
            modelTestbed: ModelTestbed,
            withServiceConfig: Boolean = true,
            serverWithEnvironment: Boolean = true,
        ): Fixture {
            val fixture = modelTestbed.resourceGroupFixture()
            val service =
                servicesRepository.create(
                    fixture.resourceGroup.id,
                    randomName("service"),
                    "docker",
                    adminPermissions(),
                    if (withServiceConfig) mapOf("image" to "nginx") else null,
                )
            val serverType = modelTestbed.serverTypeFixture().serverType
            val server =
                if (serverWithEnvironment) {
                    environmentServersRepository.create(serverType.id, "test-server", fixture.environment.id, adminPermissions())
                } else {
                    serversRepository.create(serverType.id, "test-server", fixture.tenant.id, adminPermissions())
                }
            return Fixture(service.id, server.id, fixture.environment.id)
        }

        @Test
        fun `create derives the environment from the target server`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed)

            val deployment = deploymentService.create(fixture.service, fixture.server, null, adminPermissions())

            deployment.environment.id shouldBe fixture.environment
            deployment.server.id shouldBe fixture.server
            deployment.version.shouldBeNull()
        }

        @Test
        fun `create pins a valid configuration version`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed)

            val deployment = deploymentService.create(fixture.service, fixture.server, 0, adminPermissions())

            deployment.version shouldBe 0
        }

        @Test
        fun `create rejects a server that is not attached to an environment`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed, serverWithEnvironment = false)

            shouldThrow<IllegalArgumentException> {
                deploymentService.create(fixture.service, fixture.server, null, adminPermissions())
            }
        }

        @Test
        fun `create rejects an unknown configuration version`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed)

            shouldThrow<IllegalArgumentException> {
                deploymentService.create(fixture.service, fixture.server, 99, adminPermissions())
            }
        }

        @Test
        fun `create rejects an unknown service`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed)

            shouldThrow<IllegalArgumentException> {
                deploymentService.create(ServiceId(UUID.randomUUID()), fixture.server, null, adminPermissions())
            }
        }
    }
