package de.solidblocks.cloud.controller.admin.model

data class AdminServerSshResponse(
    val name: String,
    val host: String?,
    val user: String?,
    val privateKey: String?,
    val hostPublicKey: String?,
)
