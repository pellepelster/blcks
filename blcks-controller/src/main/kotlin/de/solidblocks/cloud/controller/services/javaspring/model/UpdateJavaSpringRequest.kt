package de.solidblocks.cloud.controller.services.javaspring.model

/**
 * What is editable about a java-spring service: which uploaded jar it runs. The name is
 * immutable, and the jar's bytes are uploaded separately - this only selects one of the
 * generations already stored, so an earlier one can be selected again.
 *
 * Null clears the selection, leaving the service with no jar.
 */
data class UpdateJavaSpringRequest(
    val artifact: String?,
)
