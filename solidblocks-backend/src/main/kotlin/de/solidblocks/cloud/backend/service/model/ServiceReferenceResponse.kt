package de.solidblocks.cloud.backend.service.model

/** Lightweight reference to a service, used for the list of services a service links to. */
data class ServiceReferenceResponse(
    val id: String,
    val name: String,
    val type: String,
    val resourceId: String,
    val variables: List<LinkVariableSelectionResponse> = emptyList(),
)

/** A producer variable a link imports: the original [name] and its [alias] when renamed. */
data class LinkVariableSelectionResponse(
    val name: String,
    val alias: String? = null,
)
