package de.solidblocks.backend.whoami.model

data class WhoamiResponse(
    val authenticated: Boolean,
    val username: String?,
    val tenant: String?,
)
