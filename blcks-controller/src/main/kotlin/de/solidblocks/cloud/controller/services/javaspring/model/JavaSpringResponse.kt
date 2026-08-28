package de.solidblocks.cloud.controller.services.javaspring.model

import de.solidblocks.cloud.backend.service.JavaSpringService
import de.solidblocks.cloud.backend.service.model.ServiceLinkConfigurationOption
import de.solidblocks.cloud.controller.services.model.ServiceLinkResponse
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.cloud.model.services.ServiceStatus
import de.solidblocks.cloud.model.status.StatusTone
import io.swagger.v3.oas.annotations.media.Schema
import java.time.Instant

@Schema(additionalProperties = Schema.AdditionalPropertiesValue.TRUE)
data class JavaSpringResponse(
    val id: String,
    val name: String,
    val type: String,
    val status: ServiceStatus,
    val statusTone: StatusTone,
    val health: String,
    val created: Instant,
    val updated: Instant?,
    /**
     * Id of the jar generation the service is set to run, or null while none is selected.
     * A flat configuration attribute, which is how the generic editor populates its form.
     */
    val artifact: String?,
    /** The ports the application listens on; a flat configuration attribute like [artifact]. */
    val ports: List<JavaSpringPortResponse>,
    /**
     * Whether the application is set to write its log as ECS json; a flat configuration
     * attribute like [artifact].
     */
    val structuredLogging: Boolean,
    /** The services this one is linked to, and the variable groups each hands over; a flat configuration attribute like [artifact]. */
    val links: List<ServiceLinkResponse>,
)

fun ServiceEntity.toResponse(configuration: Map<String, Any>): JavaSpringResponse =
    JavaSpringResponse(
        id = id.uuid.toString(),
        name = name.name,
        type = type,
        status = status.status,
        statusTone = status.status.tone,
        health = health.status.name,
        created = created,
        updated = updated,
        artifact = (configuration[JavaSpringService.ARTIFACT] as? String)?.takeIf { it.isNotBlank() },
        ports =
            (configuration[JavaSpringService.PORTS] as? List<*>).orEmpty().mapNotNull { entry ->
                val item = entry as? Map<*, *> ?: return@mapNotNull null
                val port = item["port"]?.toString()?.toIntOrNull() ?: return@mapNotNull null
                JavaSpringPortResponse(port, item["protocol"]?.toString().orEmpty())
            },
        structuredLogging = configuration[JavaSpringService.STRUCTURED_LOGGING] as? Boolean ?: false,
        links =
            (configuration[JavaSpringService.LINKS] as? List<*>).orEmpty().mapNotNull { entry ->
                val item = entry as? Map<*, *> ?: return@mapNotNull null
                val service = item[ServiceLinkConfigurationOption.SERVICE]?.toString()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val groups = (item[ServiceLinkConfigurationOption.GROUPS] as? List<*>).orEmpty().mapNotNull { it?.toString() }
                ServiceLinkResponse(service, groups)
            },
    )
