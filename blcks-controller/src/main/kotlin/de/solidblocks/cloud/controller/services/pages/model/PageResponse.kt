package de.solidblocks.cloud.controller.services.pages.model

import de.solidblocks.cloud.backend.model.NamedResourceReferenceResponse
import de.solidblocks.cloud.controller.service.model.ServiceCapabilitiesResponse
import de.solidblocks.cloud.controller.service.model.ServiceEnvironmentStatusResponse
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

/**
 * What the page is in one environment: the bucket a client publishes to, the addresses it is
 * served at, and whether anything is deployed there yet. Each environment holds its own content,
 * so it has a bucket and addresses of its own.
 */
data class PageEnvironmentResponse(
    val environment: NamedResourceReferenceResponse,
    val bucket: String,
    /**
     * Every address this environment answers at, the page's own host first. Empty for an
     * environment that is neither the default nor has a domain: its bucket takes a publish, but
     * nothing routes to it.
     */
    val endpoints: List<String>,
    val deployed: Boolean,
)

/**
 * The keys that publish to the bucket of one environment and nothing else. Only the credentials
 * endpoint answers with them, so a read of the page decrypts no secret.
 */
data class PageCredentialsResponse(
    val environment: NamedResourceReferenceResponse,
    /** Empty until the page was deployed here once, which is when the keys are minted. */
    val accessKey: String,
    val secretKey: String,
)

/**
 * One page in full: the single-page read, and what create and update answer with. It carries no
 * secret; the publish keys come from the credentials endpoint as [PageCredentialsResponse].
 */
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
    /**
     * What each environment this service runs in reports, by environment name; empty for a service
     * that runs nowhere. The service's own status and health are constant, so a reader is shown
     * this instead. See [ServiceEnvironmentStatusResponse].
     */
    val environmentStatus: List<ServiceEnvironmentStatusResponse>,
    /** What the type of this service can do; see [ServiceCapabilitiesResponse]. */
    val capabilities: ServiceCapabilitiesResponse,
)

/**
 * The caller reads the domains and the environments, because they come from services a page cannot
 * reach.
 */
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

/**
 * One row of the pages list: what the list shows and nothing more. The buckets and the addresses of
 * a page are only on [PageResponse], the single-page read, so a list costs no read per row.
 */
data class PageListResponse(
    val id: String,
    val name: String,
    val type: String,
    val status: ServiceStatus,
    val statusTone: StatusTone,
    val health: String,
    val created: Instant,
    val updated: Instant?,
    /** See [PageResponse.environmentStatus]. */
    val environmentStatus: List<ServiceEnvironmentStatusResponse>,
)

/** The environment status is read by the caller, once for the whole list. */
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
