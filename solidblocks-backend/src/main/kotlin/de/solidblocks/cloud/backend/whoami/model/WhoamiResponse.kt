package de.solidblocks.cloud.backend.whoami.model

data class WhoamiResponse(
    val authenticated: Boolean,
    val username: String?,
    val tenant: String?,
)
