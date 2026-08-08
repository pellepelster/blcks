package de.solidblocks.cloud.backend.tenant

import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.backend.jobs.JobCleanupExtension
import de.solidblocks.cloud.model.ModelConstants.DEFAULT_ENVIRONMENT_NAME
import de.solidblocks.cloud.model.entities.EnvironmentName
import de.solidblocks.cloud.model.entities.TenantName
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest

@SpringBootTest(
    classes = [
        BackendServiceTestConfiguration::class,
    ],
)
@ExtendWith(JobCleanupExtension::class, ModelTestbedExtension::class)
class TenantsServiceTest
    @Autowired
    constructor(
        private val tenantsService: TenantsService,
        private val environmentService: EnvironmentService,
    ) {
        @Test
        fun `validateName accepts a well-formed name`() {
            tenantsService.validate("valid-tenant").shouldBeEmpty()
        }

        @Test
        fun `validateName reports the field error for each rule`() {
            tenantsService.validate("").first().code shouldBe "REQUIRED"
            tenantsService.validate("ab").first().code shouldBe "MIN_LENGTH"
            tenantsService.validate("a".repeat(65)).first().code shouldBe "MAX_LENGTH"
            tenantsService.validate("Invalid_Name").first().code shouldBe "PATTERN"
        }

        @Test
        fun `create persists a tenant with a valid name`() {
            tenantsService.create("valid-tenant", adminPermissions())
            tenantsService.getByName(TenantName("valid-tenant"), adminPermissions()).shouldNotBeNull()
        }

        @Test
        fun `create sets up a single default environment`() {
            val tenant = tenantsService.create("valid-tenant", adminPermissions())
            tenant.environments shouldHaveSize 1
            tenant.environments.single().name shouldBe EnvironmentName(DEFAULT_ENVIRONMENT_NAME)
        }

        @Test
        fun `create rejects an invalid name as a safety net and persists nothing`() {
            shouldThrow<IllegalArgumentException> {
                tenantsService.create("AB", adminPermissions())
            }
            tenantsService.getByName(TenantName("AB"), adminPermissions()) shouldBe null
        }
    }
