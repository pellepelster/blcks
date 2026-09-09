package de.solidblocks.cloud.backend.provider

import de.solidblocks.base.ErrorCodes
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.controller.utils.ValidationErrorsException
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired

@BackendServiceTest
class ProviderServiceTest
    @Autowired
    constructor(
        private val providerService: ProviderService,
    ) {
        @Test
        fun `create keeps the description it was given`() {
            val provider =
                providerService.create(
                    randomName("provider"),
                    "libvirt",
                    adminPermissions(),
                    "Local libvirt host",
                )

            provider.description shouldBe "Local libvirt host"
        }

        // the field is optional, so a provider registered without one is a normal provider
        @Test
        fun `create takes no description`() {
            providerService.create(randomName("provider"), "libvirt", adminPermissions()).description shouldBe null
        }

        @Test
        fun `create refuses a description longer than the column`() {
            val error =
                shouldThrow<ValidationErrorsException> {
                    providerService.create(randomName("provider"), "libvirt", adminPermissions(), "x".repeat(257))
                }.errors.single()

            error.code shouldBe ErrorCodes.MAX_LENGTH
            error.field shouldBe "description"
        }

        // both fields are validated in one pass, so a request that gets both wrong is told both
        @Test
        fun `create reports a bad name and a bad description together`() {
            val errors =
                shouldThrow<ValidationErrorsException> {
                    providerService.create("in valid", "libvirt", adminPermissions(), "x".repeat(257))
                }.errors

            errors.map { it.field } shouldContainExactlyInAnyOrder listOf("name", "description")
        }
    }
