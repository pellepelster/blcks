package de.solidblocks.cloud.backend.service.model

/**
 * A single variable a service offers to a service that links to it: [name] is the stored value,
 * [description] is shown to the user. Domain type returned by [ServiceManager.linkVariables].
 */
data class LinkVariable(
    val name: String,
    val description: String,
)
