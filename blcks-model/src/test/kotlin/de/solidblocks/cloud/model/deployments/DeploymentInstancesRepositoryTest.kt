package de.solidblocks.cloud.model.deployments

import de.solidblocks.cloud.model.ModelTestConfiguration
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.serviceenvironments.ServiceEnvironmentServersRepository
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.dao.DataIntegrityViolationException

@SpringBootTest(classes = [ModelTestConfiguration::class])
@ExtendWith(ModelTestbedExtension::class)
class DeploymentInstancesRepositoryTest
    @Autowired
    constructor(
        private val repository: DeploymentInstancesRepository,
        private val deploymentsRepository: DeploymentsRepository,
        private val placement: ServiceEnvironmentServersRepository,
    ) {
        @Test
        fun `a deployment gets an instance for every slot of its pair`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()

            val deployment =
                deploymentsRepository.create(fixture.service.id, fixture.environment.id, adminPermissions(), 0)

            val instances = repository.list(deployment.id)
            instances shouldHaveSize 1
            instances.single().server.id shouldBe fixture.server.id
            instances.single().role shouldBe ServiceEnvironmentServersRepository.DEFAULT_ROLE
            instances.single().index shouldBe 0
        }

        @Test
        fun `a deployment reaches every machine the pair is placed on`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val replica =
                modelTestbed.environmentServersRepository.create(
                    fixture.serverType.id,
                    "replica-server",
                    fixture.environment.id,
                    adminPermissions(),
                )
            placement.create(fixture.serviceEnvironment.id, replica.id, "replica", 0)

            val deployment =
                deploymentsRepository.create(fixture.service.id, fixture.environment.id, adminPermissions(), 0)

            repository.list(deployment.id).map { it.server.id.uuid }.toSet() shouldBe
                setOf(fixture.server.id.uuid, replica.id.uuid)
        }

        @Test
        fun `a deployment of an unplaced pair has no instances`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture(pinServer = false)

            val deployment =
                deploymentsRepository.create(fixture.service.id, fixture.environment.id, adminPermissions(), 0)

            repository.list(deployment.id).shouldBeEmpty()
            deployment.server shouldBe null
        }

        @Test
        fun `the deployment reads its server from its instance`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()

            val deployment =
                deploymentsRepository.create(fixture.service.id, fixture.environment.id, adminPermissions(), 0)

            deployment.server.shouldNotBeNull().id shouldBe fixture.server.id
        }

        @Test
        fun `a superseded deployment keeps the instances it ran on`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val first =
                deploymentsRepository.create(fixture.service.id, fixture.environment.id, adminPermissions(), 0)

            deploymentsRepository.create(fixture.service.id, fixture.environment.id, adminPermissions(), 0)

            repository.list(first.id) shouldHaveSize 1
            repository.listByServer(fixture.server.id) shouldHaveSize 2
        }

        @Test
        fun `a deployment cannot reach one machine twice`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val deployment =
                deploymentsRepository.create(fixture.service.id, fixture.environment.id, adminPermissions(), 0)

            shouldThrow<DataIntegrityViolationException> {
                repository.create(deployment.id, fixture.server.id, "replica", 0)
            }
        }
    }
