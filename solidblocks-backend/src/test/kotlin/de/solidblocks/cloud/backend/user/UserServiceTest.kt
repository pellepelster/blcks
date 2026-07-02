package de.solidblocks.cloud.backend.user

import de.solidblocks.cloud.backend.BackendModelTestConfiguration
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.entities.TenantId
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import java.util.UUID

@SpringBootTest(classes = [BackendModelTestConfiguration::class, UserService::class])
@ExtendWith(ModelTestbedExtension::class)
class UserServiceTest
    @Autowired
    constructor(
        private val userService: UserService,
    ) {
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
        fun `addUser persists a user with a valid name`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant.id
            userService.addUser("valid-user", UUID.randomUUID().toString(), tenant)
            userService.hasUser(tenant, "valid-user") shouldBe true
        }

        @Test
        fun `addUser rejects an invalid name as a safety net and persists nothing`() {
            val tenant = TenantId(newId())
            shouldThrow<IllegalArgumentException> {
                userService.addUser("AB", UUID.randomUUID().toString(), tenant)
            }
            userService.hasUser(tenant, "AB") shouldBe false
        }
    }
