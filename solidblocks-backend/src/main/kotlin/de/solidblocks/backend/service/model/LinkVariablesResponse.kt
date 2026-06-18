package de.solidblocks.backend.service.model

/** A variable a linkable service offers (see [LinkVariable]). */
data class LinkVariableResponse(
    val name: String,
    val description: String,
)

/**
 * One node of the link-variables hierarchy: a linkable service ([link] id, [name] for display) and
 * the [variables] it offers to the configured service type.
 */
data class LinkableServiceVariablesResponse(
    val link: String,
    val name: String,
    val variables: List<LinkVariableResponse>,
)
