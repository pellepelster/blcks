package de.solidblocks.cloud.backend.user

import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.backend.error.ValidationErrorsException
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

@SpringBootTest(classes = [BackendServiceTestConfiguration::class])
@ExtendWith(ModelTestbedExtension::class)
class UserServiceTest
    @Autowired
    constructor(
        private val userService: UserService,
    ) {
        @Test
        fun `validateName accepts a well-formed name`() {
            userService.validate("valid-user").shouldBeEmpty()
        }

        @Test
        fun `validateName reports the field error for each rule`() {
            userService.validate("").first().code shouldBe "REQUIRED"
            userService.validate("ab").first().code shouldBe "MIN_LENGTH"
            userService.validate("a".repeat(65)).first().code shouldBe "MAX_LENGTH"
            userService.validate("Invalid_Name").first().code shouldBe "PATTERN"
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
            shouldThrow<ValidationErrorsException> {
                userService.addUser("AB", UUID.randomUUID().toString(), tenant)
            }
            userService.hasUser(tenant, "AB") shouldBe false
        }
    }
