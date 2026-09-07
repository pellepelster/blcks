package de.solidblocks.cloud.controller.services.javaspring.model

import de.solidblocks.cloud.controller.services.model.ServiceLinkRequest

/**
 * What is editable about a java-spring service: which uploaded jar it runs, the ports it listens on,
 * and how it writes its log. The name is immutable, and the jar's bytes are uploaded separately, so
 * this selects one of the stored generations and an earlier one can be selected again.
 *
 * A null artifact clears the selection. Null ports leave the stored ones untouched, so a caller
 * selecting a jar need not repeat them, while a posted list replaces them whole and holds exactly
 * one port. A null logging switch leaves the stored one alone, like the ports.
 */
data class UpdateJavaSpringRequest(
    val artifact: String?,
    val ports: List<JavaSpringPortRequest>?,
    val structuredLogging: Boolean?,
    /**
     * What the application exports for the shipper to read: the empty string for nothing, or
     * `jmx_exporter` for the readings of the java virtual machine. Null leaves the stored setting
     * alone, like the ports.
     */
    val metrics: String?,
    /** Like ports: null leaves the stored links alone, a posted list replaces them whole. */
    val links: List<ServiceLinkRequest>?,
)
