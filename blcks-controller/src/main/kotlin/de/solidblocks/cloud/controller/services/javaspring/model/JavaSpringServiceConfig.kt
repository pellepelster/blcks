package de.solidblocks.cloud.controller.services.javaspring.model

import de.solidblocks.base.entities.ArtifactId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.cloud.controller.service.model.ServiceLinkConfiguration
import de.solidblocks.cloud.controller.service.model.ServiceLinkConfigurationOption
import java.util.UUID

data class JavaSpringPort(
    val port: Int,
    val protocol: String,
    /**
     * Whether the web server in front of the application serves this port to the world. A service
     * has one public port or none: one domain reaches one port (see [JavaSpringService.publicPort]).
     */
    val public: Boolean = false,
)

data class JavaSpringServiceConfig(
    val artifact: ArtifactId?,
    val ports: List<JavaSpringPort>,
    val structuredLogging: Boolean,
    /**
     * What the application exports for the shipper to read, or empty for nothing at all.
     * [JMX_EXPORTER] is the only one offered so far.
     *
     * A string rather than a flag, so a second way of exporting - the metrics of spring boot
     * itself, an OpenTelemetry agent - can be offered later without changing what is stored.
     */
    val metrics: String,
    /**
     * The environment variables the tenant declared for the application, by name. What a link
     * hands over is not part of this: it is resolved when the service is deployed.
     */
    val environment: Map<String, String>,
    val links: List<ServiceLinkConfiguration>,
) {
    fun toConfiguration(): Map<String, Any> =
        mapOf(
            ARTIFACT to (artifact?.uuid?.toString() ?: ""),
            PORTS to portAttributes(ports),
            STRUCTURED_LOGGING to structuredLogging,
            METRICS to metrics,
            ENVIRONMENT to environment,
            LINKS to linkAttributes(links),
        )

    companion object {
        const val ARTIFACT = "artifact"

        const val PORTS = "ports"
        const val PORT = "port"
        const val PROTOCOL = "protocol"
        const val PUBLIC = "public"

        const val STRUCTURED_LOGGING = "structuredLogging"

        const val METRICS = "metrics"

        /** The Prometheus JMX exporter, attached to the application as a javaagent. */
        const val JMX_EXPORTER = "jmx_exporter"

        const val ENVIRONMENT = "environment"

        const val LINKS = "links"

        fun from(configuration: Map<String, Any?>) =
            JavaSpringServiceConfig(
                artifact = artifactOf(configuration[ARTIFACT]),
                ports = portsOf(configuration[PORTS]),
                structuredLogging = configuration[STRUCTURED_LOGGING] == true,
                metrics = metricsOf(configuration[METRICS]),
                environment = environmentOf(configuration[ENVIRONMENT]),
                links = linksOf(configuration[LINKS]),
            )

        // Any rather than String: the public flag is a real boolean, which is what the boolean
        // option in the editor writes and what the validator accepts.
        fun portAttributes(ports: List<JavaSpringPort>): List<Map<String, Any>> =
            ports.map { mapOf(PORT to it.port.toString(), PROTOCOL to it.protocol, PUBLIC to it.public) }

        fun linkAttributes(links: List<ServiceLinkConfiguration>): List<Map<String, Any>> =
            links.map {
                mapOf(
                    ServiceLinkConfigurationOption.SERVICE to it.target.uuid.toString(),
                    ServiceLinkConfigurationOption.GROUPS to it.groups.toList(),
                )
            }

        private fun artifactOf(value: Any?): ArtifactId? =
            (value as? String)
                ?.takeIf { it.isNotBlank() }
                ?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                ?.let { ArtifactId(it) }

        /**
         * Read the same lenient way as the rest: anything but an exporter this controller knows
         * reads as nothing selected, so a document written by a later version - or by hand - takes
         * no exporter rather than one nobody can install.
         */
        private fun metricsOf(value: Any?): String = (value as? String)?.takeIf { it == JMX_EXPORTER }.orEmpty()

        private fun portsOf(value: Any?): List<JavaSpringPort> =
            (value as? List<*>).orEmpty().mapNotNull { entry ->
                val item = entry as? Map<*, *> ?: return@mapNotNull null
                val port = item[PORT]?.toString()?.toIntOrNull() ?: return@mapNotNull null
                // read the same lenient way as the rest: a row stored before the flag existed,
                // or one carrying anything but a true, is not public
                JavaSpringPort(port, item[PROTOCOL]?.toString().orEmpty(), item[PUBLIC] == true)
            }

        /**
         * Read the same lenient way as the rest: anything but an object reads as no variables, and
         * an entry without a string key is dropped. What the option validation reports about a
         * name is not decided here.
         */
        private fun environmentOf(value: Any?): Map<String, String> =
            (value as? Map<*, *>)
                .orEmpty()
                .entries
                .mapNotNull { (key, entryValue) ->
                    val name = key as? String ?: return@mapNotNull null
                    name to (entryValue?.toString() ?: "")
                }.toMap()

        private fun linksOf(value: Any?): List<ServiceLinkConfiguration> =
            (value as? List<*>).orEmpty().mapNotNull { entry ->
                val item = entry as? Map<*, *> ?: return@mapNotNull null
                val target =
                    (item[ServiceLinkConfigurationOption.SERVICE] as? String)
                        ?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                        ?: return@mapNotNull null
                val groups = (item[ServiceLinkConfigurationOption.GROUPS] as? List<*>).orEmpty().mapNotNull { it as? String }.toSet()
                ServiceLinkConfiguration(ServiceId(target), groups)
            }
    }
}
