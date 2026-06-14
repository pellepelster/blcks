package de.solidblocks.model

data class User(
    val id: Long,
    val name: String,
    val keycloakSub: String,
)
