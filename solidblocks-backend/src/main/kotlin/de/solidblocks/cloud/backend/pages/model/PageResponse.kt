package de.solidblocks.cloud.backend.pages.model

data class PageResponse(
    val id: String,
    val name: String,
    val status: String,
    val health: String,
)
