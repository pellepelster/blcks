package de.solidblocks.cloud.controller.services.javaspring.model

import de.solidblocks.cloud.controller.service.model.ServiceCapabilitiesResponse
import de.solidblocks.cloud.controller.service.model.ServiceEnvironmentStatusResponse
import de.solidblocks.cloud.controller.services.javaspring.model.JavaSpringServiceConfig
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
    /**
     * What the application is set to export for the shipper to read, or empty for nothing; a flat
     * configuration attribute like [artifact].
     */
    val metrics: String,
    /**
     * The environment variables the tenant declared for the application, by name; a flat
     * configuration attribute like [artifact]. What links hand over is not part of this.
     */
    val environment: Map<String, String>,
    /** The services this one is linked to, and the variable groups each hands over; a flat configuration attribute like [artifact]. */
    val links: List<ServiceLinkResponse>,
    /**
     * What each environment this service runs in reports, by environment name; empty for a service
     * that runs nowhere. The service's own status and health are constant, so a reader is shown
     * this instead. See [ServiceEnvironmentStatusResponse].
     */
    val environmentStatus: List<ServiceEnvironmentStatusResponse>,
    /** What the type of this service can do; see [ServiceCapabilitiesResponse]. */
    val capabilities: ServiceCapabilitiesResponse,
    /**
     * Where the application is reached, one entry per environment it runs in, because each is a
     * server of its own. Empty while the service is deployed nowhere.
     */
    val endpoints: List<JavaSpringEndpointResponse>,
)

/**
 * One environment the application runs in, and the address it answers at. [url] is null while there
 * is no address to name: a service with no public port is served by nothing, and a server that has
 * not reported its address cannot be reached.
 */
data class JavaSpringEndpointResponse(
    val environmentId: String,
    val environmentName: String,
    val deployment: String,
    val url: String?,
)

fun ServiceEntity.toResponse(
    configuration: Map<String, Any>,
    capabilities: ServiceCapabilitiesResponse,
    environmentStatus: List<ServiceEnvironmentStatusResponse>,
    endpoints: List<JavaSpringEndpointResponse>,
): JavaSpringResponse {
    val config = JavaSpringServiceConfig.from(configuration)
    return JavaSpringResponse(
        id = id.uuid.toString(),
        name = name.name,
        type = type,
        status = status.status,
        statusTone = status.status.tone,
        health = health.status.name,
        created = created,
        updated = updated,
        artifact = config.artifact?.uuid?.toString(),
        ports = config.ports.map { JavaSpringPortResponse(it.port, it.protocol, it.public) },
        structuredLogging = config.structuredLogging,
        metrics = config.metrics,
        environment = config.environment,
        links = config.links.map { ServiceLinkResponse(it.target.uuid.toString(), it.groups.toList()) },
        capabilities = capabilities,
        environmentStatus = environmentStatus,
        endpoints = endpoints,
    )
}
