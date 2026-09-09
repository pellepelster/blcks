package de.solidblocks.cloud.backend.server

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.SolidblocksLimitsConfiguration
import de.solidblocks.cloud.backend.provider.ProviderService
import de.solidblocks.cloud.backend.servertype.ServerTypeService
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.controller.testsupport.permissions
import de.solidblocks.cloud.controller.testsupport.seedServerType
import de.solidblocks.cloud.controller.utils.ValidationErrorsException
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.created
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.servers.EnvironmentServerEntity
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.context.TestPropertySource

/**
 * How many servers one environment may hold. The number is pinned here rather than read from the
 * test profile's raised one (`application-test.yml`), because a test of a limit has to reach it;
 * the assertions count in [SolidblocksLimitsConfiguration] all the same, so the number is written
 * in one place.
 *
 * The limit sits in [ServerService.create], which is the one place an environment server is made,
 * so these tests cover the deployment path too; `DeploymentServerLimitTest` asserts what a refused
 * deployment leaves behind.
 */
@BackendServiceTest
@TestPropertySource(properties = ["solidblocks.limits.servers-per-environment=2"])
// No job may destroy a server under the test: the count is what is under test here.
@DisableJobs
class ServerLimitTest
    @Autowired
    constructor(
        private val serverService: ServerService,
        private val serverTypeService: ServerTypeService,
        private val providerService: ProviderService,
        private val limits: SolidblocksLimitsConfiguration,
    ) {
        @Test
        fun `create refuses the server past the environment's limit`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()
            val serverType = seedServerType(providerService, serverTypeService, "cx21")

            repeat(limits.serversPerEnvironment) {
                serverService.create(fixture.tenant.id, randomName("web"), serverType.id, fixture.tenant.permissions)
            }

            val exception =
                shouldThrow<ValidationErrorsException> {
                    serverService.create(
                        fixture.tenant.id,
                        randomName("web"),
                        serverType.id,
                        fixture.tenant.permissions,
                    )
                }

            // no field: a full environment takes no server whatever type is asked for, so the
            // console renders the error above the form rather than under an input
            exception.errors.single().code shouldBe ErrorCodes.LIMIT_REACHED
            exception.errors.single().field shouldBe ""
            // the message names the environment that is full and the number it is full at
            exception.errors.single().message shouldContain fixture.environment.name.name
            exception.errors.single().message shouldContain "${limits.serversPerEnvironment} servers"

            serverService.list(fixture.tenant.id, fixture.tenant.permissions) shouldHaveSize limits.serversPerEnvironment
        }

        /**
         * The count is of what holds a machine. A destroy that was only asked for has not taken the
         * machine yet, so the slot is not free until the destroy is through.
         */
        @Test
        fun `a slot is free only once the server is deleted, not when its destroy is asked for`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()
            val serverType = seedServerType(providerService, serverTypeService, "cx21")

            val first =
                serverService
                    .create(fixture.tenant.id, randomName("web"), serverType.id, fixture.tenant.permissions)
                    .server
            repeat(limits.serversPerEnvironment - 1) {
                serverService.create(fixture.tenant.id, randomName("web"), serverType.id, fixture.tenant.permissions)
            }

            serverService.requestDeletion(first.id, adminPermissions()).shouldNotBeNull()

            shouldThrow<ValidationErrorsException> {
                serverService.create(fixture.tenant.id, randomName("web"), serverType.id, fixture.tenant.permissions)
            }.errors.single().code shouldBe ErrorCodes.LIMIT_REACHED

            serverService.markDeleted(first.shouldBeInstanceOf<EnvironmentServerEntity>(), emptyList())

            // the environment is back under its limit, so the next server is made
            serverService
                .create(fixture.tenant.id, randomName("web"), serverType.id, fixture.tenant.permissions)
                .server.id shouldNotBe first.id
        }

        /** A second environment of the same tenant has a count of its own. */
        @Test
        fun `the limit is per environment, not per tenant`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()
            val serverType = seedServerType(providerService, serverTypeService, "cx21")

            repeat(limits.serversPerEnvironment) {
                serverService.create(fixture.tenant.id, randomName("web"), serverType.id, fixture.tenant.permissions)
            }

            val second =
                modelTestbed.environmentsRepository
                    .create(
                        tenant = fixture.tenant.id,
                        name = randomName("environment"),
                        publicDefault = false,
                        permissions = adminPermissions(),
                    ).created()

            serverService
                .create(second.id, randomName("web"), serverType.id, adminPermissions())
                .server
                .shouldBeInstanceOf<EnvironmentServerEntity>()
                .environment.id shouldBe second.id
        }
    }
