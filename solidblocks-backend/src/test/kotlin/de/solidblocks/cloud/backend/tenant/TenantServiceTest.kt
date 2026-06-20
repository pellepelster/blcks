package de.solidblocks.cloud.backend.tenant

import de.solidblocks.cloud.backend.BackendModelTestConfiguration
import de.solidblocks.cloud.model.db.tables.references.TENANTS
import de.solidblocks.cloud.model.entities.TenantName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.jooq.DSLContext
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest

@SpringBootTest(classes = [BackendModelTestConfiguration::class, TenantService::class])
class TenantServiceTest
    @Autowired
    constructor(
        private val tenantService: TenantService,
        private val dsl: DSLContext,
    ) {
        @BeforeEach
        fun clean() {
            dsl.deleteFrom(TENANTS).execute()
        }

        @Test
        fun `validateName accepts a well-formed name`() {
            tenantService.validateName("valid-tenant").shouldBeEmpty()
        }

        @Test
        fun `validateName reports the field error for each rule`() {
            tenantService.validateName("").first().code shouldBe "MISSING_NAME"
            tenantService.validateName("ab").first().code shouldBe "MIN_LENGTH"
            tenantService.validateName("a".repeat(65)).first().code shouldBe "MAX_LENGTH"
            tenantService.validateName("Invalid_Name").first().code shouldBe "PATTERN"
        }

        @Test
        fun `create persists a tenant with a valid name`() {
            tenantService.create("valid-tenant", adminPermissions())
            tenantService.getByName(TenantName("valid-tenant"), adminPermissions()).shouldNotBeNull()
        }

        @Test
        fun `create rejects an invalid name as a safety net and persists nothing`() {
            shouldThrow<IllegalArgumentException> {
                tenantService.create("AB", adminPermissions())
            }
            tenantService.getByName(TenantName("AB"), adminPermissions()) shouldBe null
        }
    }
