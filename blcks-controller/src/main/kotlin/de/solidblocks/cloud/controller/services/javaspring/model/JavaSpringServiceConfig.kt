package de.solidblocks.cloud.controller.services.javaspring.model

import de.solidblocks.base.entities.ArtifactId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.cloud.controller.service.model.ServiceLinkConfiguration
import de.solidblocks.cloud.controller.service.model.ServiceLinkConfigurationOption
import java.util.UUID

data class JavaSpringPort(
    val port: Int,
    val protocol: String,
    val public: Boolean = false,
)

data class JavaSpringServiceConfig(
    val artifact: ArtifactId?,
    val ports: List<JavaSpringPort>,
    val structuredLogging: Boolean,
    val metrics: String,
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

        private fun metricsOf(value: Any?): String = (value as? String)?.takeIf { it == JMX_EXPORTER }.orEmpty()

        private fun portsOf(value: Any?): List<JavaSpringPort> =
            (value as? List<*>).orEmpty().mapNotNull { entry ->
                val item = entry as? Map<*, *> ?: return@mapNotNull null
                val port = item[PORT]?.toString()?.toIntOrNull() ?: return@mapNotNull null
                JavaSpringPort(port, item[PROTOCOL]?.toString().orEmpty(), item[PUBLIC] == true)
            }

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
