package de.solidblocks.cloud.controller.admin.model

data class AdminRegisterRequest(
    val name: String,
    val email: String,
    val password: String,
)
