package de.solidblocks.cloud.backend.error

import de.solidblocks.base.ErrorMessage
import de.solidblocks.cloud.controller.utils.ApiExceptionHandler
import de.solidblocks.cloud.controller.utils.ValidationErrorsException
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class ApiExceptionHandlerTest {
    private val handler = ApiExceptionHandler()

    @Test
    fun `validation errors are rendered with their field and code`() {
        val response =
            handler.handleValidation(
                ValidationErrorsException(listOf(ErrorMessage("NAME_TAKEN", "name", "already taken"))),
            )

        response.errors.single().code shouldBe "NAME_TAKEN"
        response.errors.single().field shouldBe "name"
        response.errors.single().message shouldBe "already taken"
    }

    @Test
    fun `a rejected argument is rendered as an unbound validation error`() {
        val response = handler.handleIllegalArgument(IllegalArgumentException("unknown server type 'nope'"))

        response.errors.single().code shouldBe "INVALID_REQUEST"
        response.errors.single().field shouldBe ""
        response.errors.single().message shouldBe "unknown server type 'nope'"
    }

    @Test
    fun `a rejected argument without a message still yields an error body`() {
        val response = handler.handleIllegalArgument(IllegalArgumentException())

        response.errors.single().message shouldBe "invalid request"
    }
}
