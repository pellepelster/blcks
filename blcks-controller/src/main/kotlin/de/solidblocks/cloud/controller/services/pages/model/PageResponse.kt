package de.solidblocks.cloud.controller.services.pages.model

import de.solidblocks.cloud.backend.model.NamedResourceReferenceResponse
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.cloud.model.services.ServiceStatus
import de.solidblocks.cloud.model.status.StatusTone
import io.swagger.v3.oas.annotations.media.Schema
import java.time.Instant

/** A domain of the page, and the environment it is served in. */
data class PageDomainResponse(
    val domain: NamedResourceReferenceResponse,
    val environment: NamedResourceReferenceResponse,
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
    val bucket: String,
    val s3Endpoint: String,
    val accessKey: String,
    val secretKey: String,
    val endpoints: List<String>,
)

/**
 * The domains, the bucket and the s3 credentials are read by the caller: they come from
 * services a page cannot reach on its own.
 */
fun ServiceEntity.toResponse(
    domains: List<PageDomainResponse>,
    bucket: String,
    s3Endpoint: String,
    accessKey: String,
    secretKey: String,
    endpoints: List<String>,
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
    bucket = bucket,
    s3Endpoint = s3Endpoint,
    accessKey = accessKey,
    secretKey = secretKey,
    endpoints = endpoints,
)
