package de.solidblocks.cloud.controller.tenant

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.entities.EnvironmentName
import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.controller.utils.ValidationErrorsException
import de.solidblocks.cloud.model.ModelConstants.DEFAULT_ENVIRONMENT_NAME
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired

@BackendServiceTest
class TenantServiceTest
    @Autowired
    constructor(
        private val tenantService: TenantService,
        private val environmentService: EnvironmentService,
    ) {
        @Test
        fun `validateName accepts a well-formed name`() {
            tenantService.validate("valid-tenant").shouldBeEmpty()
        }

        @Test
        fun `validateName reports the field error for each rule`() {
            tenantService.validate("").first().code shouldBe ErrorCodes.REQUIRED
            tenantService.validate("ab").first().code shouldBe ErrorCodes.MIN_LENGTH
            tenantService.validate("a".repeat(65)).first().code shouldBe ErrorCodes.MAX_LENGTH
            tenantService.validate("Invalid_Name").first().code shouldBe ErrorCodes.PATTERN
        }

        @Test
        fun `create persists a tenant with a valid name`() {
            tenantService.create("valid-tenant", adminPermissions())
            tenantService.getByName(TenantName("valid-tenant"), adminPermissions()).shouldNotBeNull()
        }

        @Test
        fun `create sets up a single default environment`() {
            val tenant = tenantService.create("valid-tenant", adminPermissions())
            tenant.environments shouldHaveSize 1
            tenant.environments.single().name shouldBe EnvironmentName(DEFAULT_ENVIRONMENT_NAME)
        }

        @Test
        fun `create rejects an invalid name as a safety net and persists nothing`() {
            shouldThrow<ValidationErrorsException> {
                tenantService.create("AB", adminPermissions())
            }
            tenantService.getByName(TenantName("AB"), adminPermissions()) shouldBe null
        }

        @Test
        fun `validateAvailability rejects a name one dash away from an existing one`() {
            // page data lives in a '<tenant>-<page>' bucket, so 'valid-tenant' with page
            // 'my-site' and 'valid-tenant-my' with page 'site' would name the same bucket
            tenantService.create("valid-tenant", adminPermissions())

            tenantService.validateAvailability("valid-tenant-my").first().code shouldBe ErrorCodes.NAME_TAKEN
            tenantService.validateAvailability("valid").first().code shouldBe ErrorCodes.NAME_TAKEN
        }

        @Test
        fun `validateAvailability accepts a name that only shares a prefix without a dash`() {
            // the bucket name is split at dashes, so 'valid-tenanted' can never be read as
            // 'valid-tenant' plus a page name
            tenantService.create("valid-tenant", adminPermissions())

            tenantService.validateAvailability("valid-tenanted").shouldBeEmpty()
            tenantService.validateAvailability("other-tenant").shouldBeEmpty()
        }

        @Test
        fun `validateAvailability refuses a name that starts with the reserved prefix`() {
            // the hosts and the buckets of blcks itself are under this prefix
            tenantService.validateAvailability("blcks").first().code shouldBe ErrorCodes.NAME_RESERVED
            tenantService.validateAvailability("blcks-tenant").first().code shouldBe ErrorCodes.NAME_RESERVED
            tenantService.validateAvailability("blckstenant").first().code shouldBe ErrorCodes.NAME_RESERVED
        }

        @Test
        fun `validateAvailability accepts a name that only holds the reserved prefix later`() {
            tenantService.validateAvailability("my-blcks-tenant").shouldBeEmpty()
        }

        @Test
        fun `create refuses a name that starts with the reserved prefix and persists nothing`() {
            shouldThrow<ValidationErrorsException> {
                tenantService.create("blcks-tenant", adminPermissions())
            }
            tenantService.getByName(TenantName("blcks-tenant"), adminPermissions()) shouldBe null
        }

        @Test
        fun `create refuses a name that shares a bucket namespace with an existing tenant`() {
            tenantService.create("valid-tenant", adminPermissions())

            shouldThrow<ValidationErrorsException> {
                tenantService.create("valid-tenant-my", adminPermissions())
            }
            tenantService.getByName(TenantName("valid-tenant-my"), adminPermissions()) shouldBe null
        }
    }
