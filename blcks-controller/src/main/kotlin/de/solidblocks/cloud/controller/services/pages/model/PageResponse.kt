package de.solidblocks.cloud.controller.services.pages.model

import de.solidblocks.cloud.backend.model.NamedResourceReferenceResponse
import de.solidblocks.cloud.controller.service.model.ServiceCapabilitiesResponse
import de.solidblocks.cloud.controller.service.model.ServiceEnvironmentStatusResponse
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.cloud.model.services.ServiceStatus
import de.solidblocks.cloud.model.status.StatusTone
import io.swagger.v3.oas.annotations.media.Schema
import java.time.Instant

data class PageDomainResponse(
    val domain: NamedResourceReferenceResponse,
    val environment: NamedResourceReferenceResponse,
)

data class PageEnvironmentResponse(
    val environment: NamedResourceReferenceResponse,
    val bucket: String,
    val endpoints: List<String>,
    val deployed: Boolean,
)

data class PageCredentialsResponse(
    val environment: NamedResourceReferenceResponse,
    val accessKey: String,
    val secretKey: String,
)

@Schema(additionalProperties = Schema.AdditionalPropertiesValue.TRUE)
data class PageResponse(
    val id: String,
    val name: String,
    val type: String,
    val status: ServiceStatus,
    val statusTone: StatusTone,
    val health: String,
    val created: Instant,
    val updated: Instant?,
    val domains: List<PageDomainResponse>,
    val environments: List<PageEnvironmentResponse>,
    val s3Endpoint: String,
    val environmentStatus: List<ServiceEnvironmentStatusResponse>,
    val capabilities: ServiceCapabilitiesResponse,
)

fun ServiceEntity.toResponse(
    domains: List<PageDomainResponse>,
    environments: List<PageEnvironmentResponse>,
    s3Endpoint: String,
    capabilities: ServiceCapabilitiesResponse,
    environmentStatus: List<ServiceEnvironmentStatusResponse>,
) = PageResponse(
    id = id.uuid.toString(),
    name = name.name,
    type = type,
    status = status.status,
    statusTone = status.status.tone,
    health = health.status.name,
    created = created,
    updated = updated,
    domains = domains,
    environments = environments,
    s3Endpoint = s3Endpoint,
    capabilities = capabilities,
    environmentStatus = environmentStatus,
)

data class PageListResponse(
    val id: String,
    val name: String,
    val type: String,
    val status: ServiceStatus,
    val statusTone: StatusTone,
    val health: String,
    val created: Instant,
    val updated: Instant?,
    val environmentStatus: List<ServiceEnvironmentStatusResponse>,
)

fun ServiceEntity.toListResponse(environmentStatus: List<ServiceEnvironmentStatusResponse>) =
    PageListResponse(
        id = id.uuid.toString(),
        name = name.name,
        type = type,
        status = status.status,
        statusTone = status.status.tone,
        health = health.status.name,
        created = created,
        updated = updated,
        environmentStatus = environmentStatus,
    )
