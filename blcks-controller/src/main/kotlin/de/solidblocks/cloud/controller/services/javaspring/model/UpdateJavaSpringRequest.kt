package de.solidblocks.cloud.controller.services.javaspring.model

import de.solidblocks.cloud.controller.services.model.ServiceLinkRequest

/**
 * What is editable about a java-spring service: which uploaded jar it runs, the ports it listens on,
 * and how it writes its log. The name is immutable, and the jar's bytes are uploaded separately, so
 * this selects one of the stored generations and an earlier one can be selected again.
 *
 * A null field leaves the stored value untouched, so a caller selecting a jar need not repeat the
 * rest; the empty string is what clears the selection. A posted port list replaces the stored one
 * whole and holds exactly one port.
 */
data class UpdateJavaSpringRequest(
    /** The stored generation to run, the empty string for none. Null leaves the stored one alone. */
    val artifact: String?,
    val ports: List<JavaSpringPortRequest>?,
    val structuredLogging: Boolean?,
    /**
     * What the application exports for the shipper to read: the empty string for nothing, or
     * `jmx_exporter` for the readings of the java virtual machine. Null leaves the stored setting
     * alone, like the ports.
     */
    val metrics: String?,
    /**
     * The environment variables the application starts with, by name. Like ports: null leaves
     * the stored ones alone, a posted map replaces them whole, so an empty map clears them.
     */
    val environment: Map<String, String>?,
    /** Like ports: null leaves the stored links alone, a posted list replaces them whole. */
    val links: List<ServiceLinkRequest>?,
)
