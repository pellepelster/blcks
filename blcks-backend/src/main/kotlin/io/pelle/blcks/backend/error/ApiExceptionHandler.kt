package io.pelle.blcks.backend.error

import io.pelle.blcks.backend.model.ValidationErrorResponse
import io.pelle.blcks.backend.model.toResponse
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestControllerAdvice

@RestControllerAdvice
class ApiExceptionHandler {

    @ExceptionHandler(ValidationErrorsException::class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    fun handleValidation(exception: ValidationErrorsException): ValidationErrorResponse =
        ValidationErrorResponse(exception.errors.map { it.toResponse() })
}
