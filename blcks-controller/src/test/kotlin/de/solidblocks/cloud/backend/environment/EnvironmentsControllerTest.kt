package de.solidblocks.cloud.backend.environment

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.SolidblocksLimitsConfiguration
import de.solidblocks.cloud.backend.environment.model.CreateEnvironmentRequest
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.controller.testsupport.tenantPrincipal
import de.solidblocks.cloud.controller.utils.ValidationErrorsException
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.context.TestPropertySource

/**
 * What the console reaches when it adds an environment: the environment lands in the caller's
 * tenant, it is never the default one, and the configured cap is enforced on this path too.
 */
@BackendServiceTest
@TestPropertySource(properties = ["solidblocks.limits.environments-per-tenant=3"])
class EnvironmentsControllerTest
    @Autowired
    constructor(
        private val controller: EnvironmentsController,
        private val limits: SolidblocksLimitsConfiguration,
    ) {
        @Test
        fun `create adds an environment to the caller's tenant that is not the default one`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val principal = tenantPrincipal(tenant)
            val name = randomName("staging")

            val created = controller.create(principal, CreateEnvironmentRequest(name))

            created.name shouldBe name
            created.publicDefault shouldBe false
            controller.list(principal).map { it.name } shouldBe listOf(name)
        }

        @Test
        fun `create refuses the environment past the tenant's limit`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val principal = tenantPrincipal(tenant)
            repeat(limits.environmentsPerTenant) {
                controller.create(principal, CreateEnvironmentRequest(randomName("environment")))
            }

            val exception =
                shouldThrow<ValidationErrorsException> {
                    controller.create(principal, CreateEnvironmentRequest(randomName("environment")))
                }

            exception.errors.single().code shouldBe ErrorCodes.LIMIT_REACHED
            controller.list(principal) shouldHaveSize limits.environmentsPerTenant
        }

        @Test
        fun `create refuses a name that is not a name`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantsRepository.create(randomName("tenant"), adminPermissions())
            val principal = tenantPrincipal(tenant)

            val exception =
                shouldThrow<ValidationErrorsException> {
                    controller.create(principal, CreateEnvironmentRequest("Staging_1"))
                }

            exception.errors.single().code shouldBe ErrorCodes.PATTERN
            controller.list(principal).shouldHaveSize(0)
        }

        @Test
        fun `create keeps the default environment of a registered tenant the default one`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()
            val principal = tenantPrincipal(fixture.tenant)

            controller.create(principal, CreateEnvironmentRequest(randomName("staging")))

            controller.list(principal).single { it.publicDefault }.name shouldBe ModelConstants.DEFAULT_ENVIRONMENT_NAME
        }
    }
