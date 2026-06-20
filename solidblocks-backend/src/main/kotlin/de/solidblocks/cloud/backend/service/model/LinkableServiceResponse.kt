package de.solidblocks.cloud.backend.service.model

/** A service that can be linked to: its [id], display [name] and [type] (used to look up the variables it exposes). */
data class LinkableServiceResponse(
    val id: String,
    val name: String,
    val type: String,
)
