package de.solidblocks.cloud.backend.admin.model

data class AdminRegisterRequest(
    val name: String,
    val email: String,
    val password: String,
)
