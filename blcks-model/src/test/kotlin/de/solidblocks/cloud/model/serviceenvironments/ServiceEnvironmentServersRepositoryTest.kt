package de.solidblocks.cloud.model.serviceenvironments

import de.solidblocks.base.entities.ServerId
import de.solidblocks.cloud.model.ModelTestConfiguration
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.dao.DataIntegrityViolationException

@SpringBootTest(classes = [ModelTestConfiguration::class])
@ExtendWith(ModelTestbedExtension::class)
class ServiceEnvironmentServersRepositoryTest
    @Autowired
    constructor(
        private val repository: ServiceEnvironmentServersRepository,
    ) {
        @Test
        fun `create places a machine in a slot of the pair`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()

            val slots = repository.list(fixture.serviceEnvironment.id)

            slots shouldHaveSize 1
            slots.single().server.id shouldBe fixture.server.id
            slots.single().role shouldBe ServiceEnvironmentServersRepository.DEFAULT_ROLE
            slots.single().index shouldBe 0
        }

        @Test
        fun `a pair holds a slot for every machine it runs on`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val replica =
                modelTestbed.environmentServersRepository.create(
                    fixture.serverType.id,
                    "replica-server",
                    fixture.environment.id,
                    adminPermissions(),
                )

            repository.create(fixture.serviceEnvironment.id, replica.id, "replica", 0)

            val slots = repository.list(fixture.serviceEnvironment.id)
            slots shouldHaveSize 2
            slots.map { it.role } shouldBe listOf(ServiceEnvironmentServersRepository.DEFAULT_ROLE, "replica")
        }

        @Test
        fun `a role holds one machine for each index`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val second =
                modelTestbed.environmentServersRepository.create(
                    fixture.serverType.id,
                    "second-server",
                    fixture.environment.id,
                    adminPermissions(),
                )

            repository.create(fixture.serviceEnvironment.id, second.id, ServiceEnvironmentServersRepository.DEFAULT_ROLE, 1)

            repository.list(fixture.serviceEnvironment.id).map { it.index } shouldBe listOf(0, 1)
        }

        @Test
        fun `a pair cannot fill one slot twice`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val another =
                modelTestbed.environmentServersRepository.create(
                    fixture.serverType.id,
                    "another-server",
                    fixture.environment.id,
                    adminPermissions(),
                )

            shouldThrow<DataIntegrityViolationException> {
                repository.create(fixture.serviceEnvironment.id, another.id)
            }
        }

        @Test
        fun `a machine cannot fill a slot of two pairs`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val other = modelTestbed.serviceFixture(pinServer = false)

            shouldThrow<DataIntegrityViolationException> {
                repository.create(other.serviceEnvironment.id, fixture.server.id)
            }
        }

        @Test
        fun `getByServer resolves a machine back to its slot`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()

            val slot = repository.getByServer(fixture.server.id).shouldNotBeNull()

            slot.serviceEnvironment shouldBe fixture.serviceEnvironment.id
        }

        @Test
        fun `getByServer is null for a machine that fills no slot`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture(pinServer = false)

            repository.getByServer(fixture.server.id).shouldBeNull()
        }

        @Test
        fun `a slot whose machine was destroyed is vacant`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()

            destroy(modelTestbed, fixture.server.id)

            repository.list(fixture.serviceEnvironment.id).single().vacant shouldBe true
            modelTestbed.serviceEnvironmentsRepository
                .get(fixture.serviceEnvironment.id, adminPermissions())
                .shouldNotBeNull()
                .server
                .shouldBeNull()
        }

        @Test
        fun `the machine of the next deployment takes a vacant slot over`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val slot = repository.list(fixture.serviceEnvironment.id).single()
            destroy(modelTestbed, fixture.server.id)
            val replacement =
                modelTestbed.environmentServersRepository.create(
                    fixture.serverType.id,
                    "test-server-again",
                    fixture.environment.id,
                    adminPermissions(),
                )

            val filled = modelTestbed.serviceEnvironmentsRepository.addServer(fixture.serviceEnvironment.id, replacement.id)

            filled shouldBe slot.id
            val slots = repository.list(fixture.serviceEnvironment.id)
            slots shouldHaveSize 1
            slots.single().server.id shouldBe replacement.id
            slots.single().vacant shouldBe false
        }

        @Test
        fun `a slot whose machine is still there cannot be taken over`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val another =
                modelTestbed.environmentServersRepository.create(
                    fixture.serverType.id,
                    "another-server",
                    fixture.environment.id,
                    adminPermissions(),
                )

            shouldThrow<IllegalStateException> {
                modelTestbed.serviceEnvironmentsRepository.addServer(fixture.serviceEnvironment.id, another.id)
            }
        }

        private fun destroy(
            modelTestbed: ModelTestbed,
            server: ServerId,
        ) {
            modelTestbed.serversRepository.requestDeletion(server, adminPermissions())
            modelTestbed.serversRepository.markDeleted(server) shouldBe true
        }

        @Test
        fun `delete frees a machine to be placed again`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val slot = repository.getByServer(fixture.server.id).shouldNotBeNull()
            val other = modelTestbed.serviceFixture(pinServer = false)

            repository.delete(slot.id) shouldBe true

            repository.create(other.serviceEnvironment.id, fixture.server.id)
            repository.getByServer(fixture.server.id).shouldNotBeNull().serviceEnvironment shouldBe
                other.serviceEnvironment.id
        }
    }
