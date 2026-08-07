package de.solidblocks.cloud.backend.deployment

import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.model.entities.EnvironmentId
import de.solidblocks.cloud.model.entities.ServiceId
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.services.ServicesRepository
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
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
    ) {
        data class Fixture(
            val service: ServiceId,
            val environment: EnvironmentId,
        )

        private fun fixture(
            modelTestbed: ModelTestbed,
            withServiceConfig: Boolean = true,
        ): Fixture {
            val fixture = modelTestbed.resourceGroupFixture()
            val service =
                servicesRepository.create(
                    fixture.resourceGroup.id,
                    randomName("service"),
                    "pages",
                    adminPermissions(),
                    if (withServiceConfig) mapOf("image" to "nginx") else null,
                )
            return Fixture(service.id, fixture.environment.id)
        }

        @Test
        fun `create without a pinned version deploys the latest configuration version`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed)

            val deployment = deploymentService.create(fixture.service, fixture.environment, null, adminPermissions())

            deployment.environment.id shouldBe fixture.environment
            deployment.servers.shouldBeEmpty()
            deployment.version shouldBe 0
        }

        @Test
        fun `create rejects a service without configuration versions`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed, withServiceConfig = false)

            shouldThrow<IllegalArgumentException> {
                deploymentService.create(fixture.service, fixture.environment, null, adminPermissions())
            }
        }

        @Test
        fun `create pins a valid configuration version`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed)

            val deployment = deploymentService.create(fixture.service, fixture.environment, 0, adminPermissions())

            deployment.version shouldBe 0
        }

        @Test
        fun `create rejects an unknown environment`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed)

            shouldThrow<IllegalArgumentException> {
                deploymentService.create(fixture.service, EnvironmentId(UUID.randomUUID()), null, adminPermissions())
            }
        }

        @Test
        fun `create rejects an unknown configuration version`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed)

            shouldThrow<IllegalArgumentException> {
                deploymentService.create(fixture.service, fixture.environment, 99, adminPermissions())
            }
        }

        @Test
        fun `create rejects an unknown service`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed)

            shouldThrow<IllegalArgumentException> {
                deploymentService.create(ServiceId(UUID.randomUUID()), fixture.environment, null, adminPermissions())
            }
        }
    }
