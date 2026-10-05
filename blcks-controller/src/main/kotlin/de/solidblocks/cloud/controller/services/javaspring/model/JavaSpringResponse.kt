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
    val artifact: String?,
    val ports: List<JavaSpringPortResponse>,
    val structuredLogging: Boolean,
    val metrics: String,
    val environment: Map<String, String>,
    val links: List<ServiceLinkResponse>,
    val environmentStatus: List<ServiceEnvironmentStatusResponse>,
    val capabilities: ServiceCapabilitiesResponse,
    val endpoints: List<JavaSpringEndpointResponse>,
)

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
