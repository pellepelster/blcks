package de.solidblocks.cloud.backend.error

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.ErrorMessage
import de.solidblocks.cloud.backend.deployment.DeploymentBusyException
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
                ValidationErrorsException(listOf(ErrorMessage(ErrorCodes.NAME_TAKEN, "name", "already taken"))),
            )

        // the response is the wire format, where the code is the enum's name
        response.errors.single().code shouldBe ErrorCodes.NAME_TAKEN.name
        response.errors.single().field shouldBe "name"
        response.errors.single().message shouldBe "already taken"
    }

    @Test
    fun `a rejected argument is rendered as an unbound validation error`() {
        val response = handler.handleIllegalArgument(IllegalArgumentException("unknown server type 'nope'"))

        // the response is the wire format, where the code is the enum's name
        response.errors.single().code shouldBe ErrorCodes.INVALID_REQUEST.name
        response.errors.single().field shouldBe ""
        response.errors.single().message shouldBe "unknown server type 'nope'"
    }

    @Test
    fun `a rejected argument without a message still yields an error body`() {
        val response = handler.handleIllegalArgument(IllegalArgumentException())

        response.errors.single().message shouldBe "invalid request"
    }

    @Test
    fun `a busy supersede is a conflict the caller can retry`() {
        val response = handler.handleDeploymentBusy(DeploymentBusyException("still applying"))

        response.errors.single().code shouldBe ErrorCodes.DEPLOYMENT_BUSY.name
        response.errors.single().message shouldBe "still applying"
    }
}
