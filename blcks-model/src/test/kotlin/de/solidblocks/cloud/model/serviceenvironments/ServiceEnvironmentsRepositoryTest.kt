package de.solidblocks.cloud.model.serviceenvironments

import de.solidblocks.cloud.model.ModelTestConfiguration
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.extension.created
import de.solidblocks.cloud.model.resources.ResourcePermissions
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
 * The pair, and with it the one place a machine is chosen: a service stays on its server in an
 * environment because the pin lives here and is written once.
 */
@SpringBootTest(classes = [ModelTestConfiguration::class])
@ExtendWith(ModelTestbedExtension::class)
class ServiceEnvironmentsRepositoryTest
    @Autowired
    constructor(
        private val repository: ServiceEnvironmentsRepository,
    ) {
        @Test
        fun `create persists the pair with the service and environment it names`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture(pinServer = false)

            val created = repository.create(fixture.service.id, fixture.environment.id, adminPermissions())

            created.service.id shouldBe fixture.service.id
            created.environment.id shouldBe fixture.environment.id
            created.server.shouldBeNull()
            repository.get(created.id, adminPermissions())?.id shouldBe created.id
        }

        /** Every deployment of the pair calls it, so only the first one may make a row. */
        @Test
        fun `create returns the pair that is already there`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture(pinServer = false)

            val first = repository.create(fixture.service.id, fixture.environment.id, adminPermissions())
            val second = repository.create(fixture.service.id, fixture.environment.id, adminPermissions())

            second.id shouldBe first.id
            repository.list(fixture.service.id, adminPermissions()) shouldHaveSize 1
        }

        @Test
        fun `a service has one pair per environment it was deployed into`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture(pinServer = false)
            val other =
                modelTestbed.environmentsRepository
                    .create(
                        tenant = fixture.tenant.id,
                        name = "staging",
                        publicDefault = false,
                        permissions = adminPermissions(),
                    ).created()

            repository.create(fixture.service.id, fixture.environment.id, adminPermissions())
            repository.create(fixture.service.id, other.id, adminPermissions())

            repository.list(fixture.service.id, adminPermissions()).map { it.environment.id } shouldHaveSize 2
        }

        @Test
        fun `addServer places the machine its first deployment chose`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture(pinServer = false)
            val pair = repository.create(fixture.service.id, fixture.environment.id, adminPermissions())

            repository.addServer(pair.id, fixture.server.id)

            repository
                .get(pair.id, adminPermissions())!!
                .server
                .shouldNotBeNull()
                .id shouldBe fixture.server.id
        }

        /**
         * The guard that keeps a slot the single answer: a pair that fills a slot does not fill it
         * again, so nothing can quietly move a service onto a second machine in the same part.
         */
        @Test
        fun `addServer refuses a slot the pair already fills`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val another =
                modelTestbed.environmentServersRepository.create(
                    fixture.serverType.id,
                    "another-server",
                    fixture.environment.id,
                    adminPermissions(),
                )

            shouldThrow<IllegalStateException> {
                repository.addServer(fixture.serviceEnvironment.id, another.id)
            }
        }

        /** A machine fills one slot of one pair and hosts nothing else. */
        @Test
        fun `a machine cannot be placed in two pairs`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val other = modelTestbed.serviceFixture(pinServer = false)
            val pair = repository.create(other.service.id, other.environment.id, adminPermissions())

            shouldThrow<DataIntegrityViolationException> {
                repository.addServer(pair.id, fixture.server.id)
            }
        }

        /** What turns a server-side caller back into the scope its secrets are kept under. */
        @Test
        fun `getByServer resolves the machine back to its pair`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()

            repository.getByServer(fixture.server.id, adminPermissions())?.id shouldBe fixture.serviceEnvironment.id
        }

        @Test
        fun `getByServer is null for a machine that belongs to no pair`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture(pinServer = false)

            repository.getByServer(fixture.server.id, adminPermissions()).shouldBeNull()
        }

        @Test
        fun `a pair is invisible to permissions that do not cover its tenant`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()

            repository.get(fixture.serviceEnvironment.id, ResourcePermissions()).shouldBeNull()
        }
    }
