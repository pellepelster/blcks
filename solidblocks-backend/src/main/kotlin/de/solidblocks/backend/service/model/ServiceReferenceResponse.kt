package de.solidblocks.backend.service.model

/** Lightweight reference to a service, used for the list of services a service links to. */
data class ServiceReferenceResponse(
    val id: String,
    val name: String,
    val type: String,
    val resourceId: String,
)
