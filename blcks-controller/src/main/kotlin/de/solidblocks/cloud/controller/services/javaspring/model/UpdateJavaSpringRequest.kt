package de.solidblocks.cloud.controller.services.javaspring.model

import de.solidblocks.cloud.controller.services.model.ServiceLinkRequest

/**
 * What is editable about a java-spring service: which uploaded jar it runs, the ports it listens
 * on, and how it writes its log. The name is immutable, and the jar's bytes are uploaded
 * separately - this only selects one of the generations already stored, so an earlier one can be
 * selected again.
 *
 * A null artifact clears the selection, leaving the service with no jar. Null ports leave the
 * stored ones untouched - a caller selecting a jar need not repeat them - while a posted list
 * replaces them whole. A posted list holds exactly one port: an empty list and a second port are
 * both refused, so a service always declares the one port it is reached on. A null logging switch
 * leaves the stored one alone for the same reason as the ports.
 */
data class UpdateJavaSpringRequest(
    val artifact: String?,
    val ports: List<JavaSpringPortRequest>?,
    val structuredLogging: Boolean?,
    /** Like ports: null leaves the stored links alone, a posted list replaces them whole. */
    val links: List<ServiceLinkRequest>?,
)
