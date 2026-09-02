package de.solidblocks.cloud.model.serviceenvironments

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

/**
 * The placement of a pair: which machines it runs on, and what part each one plays.
 *
 * The rules the schema holds are what these tests are about. A pair fills a slot once, a machine
 * fills one slot, and the slots survive a rollout - the deployment reads them, and never writes
 * them.
 */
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

        /** The pair holds several machines, each one named by the part it plays. */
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

        /** Counted from 0 within the role, so two machines of one part are told apart. */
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

        /** Two machines cannot play the same part of the same service. */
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

        /** What keeps a machine from holding two services. */
        @Test
        fun `a machine cannot fill a slot of two pairs`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val other = modelTestbed.serviceFixture(pinServer = false)

            shouldThrow<DataIntegrityViolationException> {
                repository.create(other.serviceEnvironment.id, fixture.server.id)
            }
        }

        /** What turns a machine-side caller back into the scope its wireguard identity is kept under. */
        @Test
        fun `getByServer resolves a machine back to its slot`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()

            val slot = repository.getByServer(fixture.server.id).shouldNotBeNull()

            slot.serviceEnvironment shouldBe fixture.serviceEnvironment.id
        }

        /** A machine an environment owns rather than a deployment fills no slot and has no identity. */
        @Test
        fun `getByServer is null for a machine that fills no slot`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture(pinServer = false)

            repository.getByServer(fixture.server.id).shouldBeNull()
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
