package de.solidblocks.cloud.backend.error

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.ErrorMessage
import de.solidblocks.cloud.backend.deployment.DeploymentBusyException
import de.solidblocks.cloud.controller.utils.ApiExceptionHandler
import de.solidblocks.cloud.controller.utils.EntityNotFoundException
import de.solidblocks.cloud.controller.utils.ValidationErrorsException
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.ResponseStatus
import kotlin.reflect.full.declaredMemberFunctions
import kotlin.reflect.full.findAnnotation

class ApiExceptionHandlerTest {
    private val handler = ApiExceptionHandler()

    @Test
    fun `validation errors are rendered with their field and code`() {
        val response =
            handler.handleValidation(
                ValidationErrorsException(listOf(ErrorMessage(ErrorCodes.NAME_TAKEN, "name", "already taken"))),
            )

        response.errors.single().code shouldBe ErrorCodes.NAME_TAKEN.name
        response.errors.single().field shouldBe "name"
        response.errors.single().message shouldBe "already taken"
    }

    @Test
    fun `an entity a service could not resolve is answered as a not found`() {
        handler.handleNotFound(EntityNotFoundException("unknown service 'nope'")) shouldBe Unit

        ApiExceptionHandler::handleNotFound
            .findAnnotation<ResponseStatus>()!!
            .value shouldBe HttpStatus.NOT_FOUND
    }

    @Test
    fun `a bare rejected argument has no handler, so it stays the server error it is`() {
        ApiExceptionHandler::class
            .declaredMemberFunctions
            .flatMap {
                it
                    .findAnnotation<ExceptionHandler>()
                    ?.value
                    ?.toList()
                    .orEmpty()
            }.shouldNotContain(IllegalArgumentException::class)
    }

    @Test
    fun `a busy supersede is a conflict the caller can retry`() {
        val response = handler.handleDeploymentBusy(DeploymentBusyException("still applying"))

        response.errors.single().code shouldBe ErrorCodes.DEPLOYMENT_BUSY.name
        response.errors.single().message shouldBe "still applying"
    }
}
