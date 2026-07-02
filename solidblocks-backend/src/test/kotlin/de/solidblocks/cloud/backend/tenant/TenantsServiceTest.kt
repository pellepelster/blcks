package de.solidblocks.cloud.backend.tenant

import de.solidblocks.cloud.backend.BackendModelTestConfiguration
import de.solidblocks.cloud.backend.jobs.JobManager
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.backend.user.UserService
import de.solidblocks.cloud.model.entities.TenantName
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest

@SpringBootTest(
    classes = [
        BackendModelTestConfiguration::class,
        TenantsService::class,
        ActivityLogService::class,
        UserService::class,
        JobManager::class,
    ],
)
@ExtendWith(ModelTestbedExtension::class)
class TenantsServiceTest
    @Autowired
    constructor(
        private val tenantsService: TenantsService,
    ) {
        @Test
        fun `validateName accepts a well-formed name`() {
            tenantsService.validateName("valid-tenant").shouldBeEmpty()
        }

        @Test
        fun `validateName reports the field error for each rule`() {
            tenantsService.validateName("").first().code shouldBe "MISSING_NAME"
            tenantsService.validateName("ab").first().code shouldBe "MIN_LENGTH"
            tenantsService.validateName("a".repeat(65)).first().code shouldBe "MAX_LENGTH"
            tenantsService.validateName("Invalid_Name").first().code shouldBe "PATTERN"
        }

        @Test
        fun `create persists a tenant with a valid name`() {
            tenantsService.create("valid-tenant", adminPermissions())
            tenantsService.getByName(TenantName("valid-tenant"), adminPermissions()).shouldNotBeNull()
        }

        @Test
        fun `create rejects an invalid name as a safety net and persists nothing`() {
            shouldThrow<IllegalArgumentException> {
                tenantsService.create("AB", adminPermissions())
            }
            tenantsService.getByName(TenantName("AB"), adminPermissions()) shouldBe null
        }
    }
