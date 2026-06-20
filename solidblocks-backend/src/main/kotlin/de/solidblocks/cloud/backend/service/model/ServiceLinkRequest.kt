package de.solidblocks.cloud.backend.service.model

/** A link the consumer declares: the target [service] id and the producer [variables] it imports. */
data class ServiceLinkRequest(
    val service: String,
    val variables: List<LinkVariableSelectionRequest> = emptyList(),
)

/** A single imported variable: the producer's [name], optionally renamed to [alias]. */
data class LinkVariableSelectionRequest(
    val name: String,
    val alias: String? = null,
)
