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
 * What the page is in one environment: the bucket a client publishes that environment's
 * content to, the addresses that environment is served at, and whether anything is rolled out
 * there yet. Each environment holds its own content, so there is a bucket per environment
 * rather than one for the page - and its own addresses, because a visitor reaches exactly one
 * environment's content by the name they typed.
 */
data class PageEnvironmentResponse(
    val environment: NamedResourceReferenceResponse,
    val bucket: String,
    /**
     * Every address this environment answers at, the page's own host first where it has one.
     * Empty for an environment that is neither the tenant's default nor has a domain connected
     * to it: its bucket can be published to, but nothing routes to it yet.
     */
    val endpoints: List<String>,
    val deployed: Boolean,
    /**
     * The keys that publish to this environment's bucket, and nothing else. Empty until the page
     * has been deployed here once, which is when they are minted - there is no bucket to publish
     * to before that.
     */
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
    /**
     * What each environment this service runs in reports, by environment name; empty for a service
     * that runs nowhere. The service's own status and health are a constant - the jobs behind them
     * answer `ok` and `healthy` for every service whatever runs - so this is what a reader is shown
     * instead. See [ServiceEnvironmentStatusResponse].
     */
    val environmentStatus: List<ServiceEnvironmentStatusResponse>,
    /** What the type of this service can do; see [ServiceCapabilitiesResponse]. */
    val capabilities: ServiceCapabilitiesResponse,
)

/**
 * The domains and the environments are read by the caller: they come from services a page cannot
 * reach on its own. The s3 credentials ride along in the environments - one pair per environment
 * the page publishes to, so a key never reaches past the bucket it belongs to.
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
