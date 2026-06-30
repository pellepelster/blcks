package de.solidblocks.cloud.backend.user

import de.solidblocks.cloud.backend.BackendModelTestConfiguration
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.ModelConstants.newResourceId
import de.solidblocks.cloud.model.db.tables.references.ACTIVITY_LOG
import de.solidblocks.cloud.model.db.tables.references.TENANTS
import de.solidblocks.cloud.model.db.tables.references.USERS
import de.solidblocks.cloud.model.entities.TenantId
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import org.jooq.DSLContext
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import java.util.UUID

@SpringBootTest(classes = [BackendModelTestConfiguration::class, UserService::class])
class UserServiceTest
    @Autowired
    constructor(
        private val userService: UserService,
        private val dsl: DSLContext,
    ) {
        @BeforeEach
        fun clean() {
            dsl.deleteFrom(ACTIVITY_LOG).execute()
            dsl.deleteFrom(USERS).execute()
            dsl.deleteFrom(TENANTS).execute()
        }

        private fun insertTenant(): TenantId {
            val id = newId()
            dsl
                .insertInto(TENANTS)
                .columns(TENANTS.ID, TENANTS.RESOURCE_ID, TENANTS.NAME, TENANTS.CREATED)
                .values(id, newResourceId(), "t-" + id.toString().replace("-", "").take(20), modelNow())
                .execute()
            return TenantId(id)
        }

        @Test
        fun `validateName accepts a well-formed name`() {
            userService.validateName("valid-user").shouldBeEmpty()
        }

        @Test
        fun `validateName reports the field error for each rule`() {
            userService.validateName("").first().code shouldBe "MISSING_NAME"
            userService.validateName("ab").first().code shouldBe "MIN_LENGTH"
            userService.validateName("a".repeat(65)).first().code shouldBe "MAX_LENGTH"
            userService.validateName("Invalid_Name").first().code shouldBe "PATTERN"
        }

        @Test
        fun `addUser persists a user with a valid name`() {
            userService.addUser("valid-user", UUID.randomUUID().toString(), insertTenant())
            userService.hasUser("valid-user") shouldBe true
        }

        @Test
        fun `addUser rejects an invalid name as a safety net and persists nothing`() {
            shouldThrow<IllegalArgumentException> {
                userService.addUser("AB", UUID.randomUUID().toString(), TenantId(newId()))
            }
            userService.hasUser("AB") shouldBe false
        }
    }
