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

@BackendServiceTest
@TestPropertySource(properties = ["solidblocks.limits.servers-per-environment=2"])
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

            exception.errors.single().code shouldBe ErrorCodes.LIMIT_REACHED
            exception.errors.single().field shouldBe ""
            exception.errors.single().message shouldContain fixture.environment.name.name
            exception.errors.single().message shouldContain "${limits.serversPerEnvironment} servers"

            serverService.list(fixture.tenant.id, fixture.tenant.permissions) shouldHaveSize limits.serversPerEnvironment
        }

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

            serverService
                .create(fixture.tenant.id, randomName("web"), serverType.id, fixture.tenant.permissions)
                .server.id shouldNotBe first.id
        }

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
