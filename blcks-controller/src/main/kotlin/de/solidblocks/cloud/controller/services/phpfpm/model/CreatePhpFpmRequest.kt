package de.solidblocks.cloud.controller.services.phpfpm.model

data class CreatePhpFpmRequest(
    val name: String,
    val version: String?,
)
