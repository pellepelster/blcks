package de.solidblocks.cloud.backend.model

data class ValidationErrorResponse(
    val errors: List<ErrorMessageResponse>,
)
