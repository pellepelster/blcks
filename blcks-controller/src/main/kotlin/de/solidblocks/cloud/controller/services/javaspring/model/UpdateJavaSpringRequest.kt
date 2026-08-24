package de.solidblocks.cloud.controller.services.javaspring.model

/**
 * What is editable about a java-spring service: which uploaded jar it runs, and the ports it
 * listens on. The name is immutable, and the jar's bytes are uploaded separately - this only
 * selects one of the generations already stored, so an earlier one can be selected again.
 *
 * A null artifact clears the selection, leaving the service with no jar. Null ports leave the
 * stored ones untouched - a caller selecting a jar need not repeat them - while a posted list
 * replaces them whole, an empty list included.
 */
data class UpdateJavaSpringRequest(
    val artifact: String?,
    val ports: List<JavaSpringPortRequest>?,
)
