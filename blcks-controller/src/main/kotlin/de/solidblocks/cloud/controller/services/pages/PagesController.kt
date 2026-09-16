package de.solidblocks.cloud.controller.services.pages

import de.solidblocks.base.SolidblocksBaseConfiguration
import de.solidblocks.base.entities.DomainId
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.cloud.backend.caddy.CaddyProxyManager
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.backend.domain.DomainService
import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.backend.metrics.MetricsRange
import de.solidblocks.cloud.backend.model.NamedResourceReferenceResponse
import de.solidblocks.cloud.backend.model.PagedResponse
import de.solidblocks.cloud.backend.model.Paging
import de.solidblocks.cloud.backend.model.ValidationErrorResponse
import de.solidblocks.cloud.backend.model.toPagedResponse
import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import de.solidblocks.cloud.controller.service.ServiceEnvironmentStatusService
import de.solidblocks.cloud.controller.service.ServiceManagerRegistry
import de.solidblocks.cloud.controller.service.ServiceService
import de.solidblocks.cloud.controller.services.pages.PagesService
import de.solidblocks.cloud.controller.services.pages.model.CreatePageRequest
import de.solidblocks.cloud.controller.services.pages.model.DomainAssignmentConfig
import de.solidblocks.cloud.controller.services.pages.model.PageCredentialsResponse
import de.solidblocks.cloud.controller.services.pages.model.PageDomainResponse
import de.solidblocks.cloud.controller.services.pages.model.PageEnvironmentResponse
import de.solidblocks.cloud.controller.services.pages.model.PageListResponse
import de.solidblocks.cloud.controller.services.pages.model.PageMetricsResponse
import de.solidblocks.cloud.controller.services.pages.model.PageResponse
import de.solidblocks.cloud.controller.services.pages.model.PagesServiceConfig
import de.solidblocks.cloud.controller.services.pages.model.UpdatePageRequest
import de.solidblocks.cloud.controller.services.pages.model.toListResponse
import de.solidblocks.cloud.controller.services.pages.model.toResponse
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.victorialogs.VictoriaLogsException
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.responses.ApiResponses
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.*
import org.springframework.web.server.ResponseStatusException
import java.io.IOException
import java.util.*
import de.solidblocks.cloud.controller.service.model.toResponse as capabilitiesToResponse

@RestController
@RequestMapping("/api/v1", produces = [MediaType.APPLICATION_JSON_VALUE])
class PagesController(
    private val serviceService: ServiceService,
    private val serviceManagerRegistry: ServiceManagerRegistry,
    private val caddyProxyManager: CaddyProxyManager,
    private val pagesService: PagesService,
    private val domainService: DomainService,
    private val environmentService: EnvironmentService,
    private val deploymentService: DeploymentService,
    private val pageMetricsService: PageMetricsService,
    private val baseConfiguration: SolidblocksBaseConfiguration,
    private val environmentStatusService: ServiceEnvironmentStatusService,
) {
    @Operation(operationId = "listPages")
    @GetMapping(value = ["/services/pages"])
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "A page of the tenant's pages services"),
        ApiResponse(responseCode = "400", description = "A page or page size out of range"),
    )
    fun list(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @Parameter(
            description = "The 0-based page to read; the first page when left out.",
            schema = Schema(type = "integer", format = "int32", minimum = "0", defaultValue = "0"),
        )
        @RequestParam(required = false) page: Int? = null,
        @Parameter(
            description = "How many entries the page holds; at most 200, and 50 when left out.",
            schema = Schema(type = "integer", format = "int32", minimum = "1", maximum = "200", defaultValue = "50"),
        )
        @RequestParam(required = false) pageSize: Int? = null,
    ): PagedResponse<PageListResponse> {
        val permissions = principal.permissions()
        // one read for the whole list rather than a lookup per row; the buckets and the addresses
        // are read by [get] alone
        val environments = environmentStatusService.forTenant(principal.tenant, permissions)

        return serviceService
            .page(
                tenant = principal.tenant,
                permissions = permissions,
                page = Paging.page(page),
                pageSize = Paging.pageSize(pageSize),
                type = PagesService.TYPE,
            ).toPagedResponse { it.toListResponse(environments[it.id.uuid.toString()].orEmpty()) }
    }

    @Operation(operationId = "getPage")
    @GetMapping(value = ["/services/pages/{id}"])
    fun get(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
    ): PageResponse {
        val page =
            serviceService.get(ServiceId(id), principal.permissions())?.takeIf { it.type == PagesService.TYPE }
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)
        return pageResponse(
            page,
            principal.tenantName.name,
            principal.permissions(),
        )
    }

    /**
     * The publish keys of the page, one pair per environment of the tenant. The only read that
     * decrypts them, so a reader of the page itself never receives a secret. [environment] narrows
     * the answer to one environment; left out, every environment is answered.
     *
     * The keys of an environment the page was never deployed into are empty: the first deployment
     * mints them, together with the bucket.
     */
    @Operation(operationId = "getPageCredentials")
    @GetMapping(value = ["/services/pages/{id}/credentials"])
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "The publish keys of the page, per environment"),
        ApiResponse(responseCode = "400", description = "Unknown environment"),
        ApiResponse(responseCode = "404", description = "No such page"),
    )
    fun credentials(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
        @RequestParam(required = false) environment: UUID? = null,
    ): List<PageCredentialsResponse> {
        val permissions = principal.permissions()

        val page =
            serviceService.get(ServiceId(id), permissions)?.takeIf { it.type == PagesService.TYPE }
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

        // resolved with the caller's permissions, so an environment of another tenant is as
        // unknown as one that does not exist; an admin may see it, but it holds no bucket of this page
        val environments =
            if (environment == null) {
                environmentService.list(page.resourceGroup.tenant.id, permissions)
            } else {
                listOf(
                    environmentService
                        .get(EnvironmentId(environment), permissions)
                        ?.takeIf { it.tenant.id == page.resourceGroup.tenant.id }
                        ?: throw ResponseStatusException(HttpStatus.BAD_REQUEST, "unknown environment '$environment'"),
                )
            }

        return environments.map { entry ->
            val credentials = pagesService.credentials(page.id, entry.id, permissions)
            PageCredentialsResponse(
                environment =
                    NamedResourceReferenceResponse(
                        id = entry.id.uuid.toString(),
                        resourceId = entry.resourceId.id,
                        name = entry.name.name,
                    ),
                accessKey = credentials?.accessKey.orEmpty(),
                secretKey = credentials?.secretKey.orEmpty(),
            )
        }
    }

    /**
     * What the page served over [range]. [environment] narrows that to one environment of the
     * page; left out, every environment it serves is counted together.
     */
    @Operation(operationId = "getPageMetrics")
    @GetMapping(value = ["/services/pages/{id}/metrics"])
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "Request counts for the page"),
        ApiResponse(responseCode = "400", description = "Unknown range or environment"),
        ApiResponse(responseCode = "503", description = "The log store is unavailable"),
    )
    fun metrics(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
        @RequestParam(required = false) range: String?,
        @RequestParam(required = false) environment: UUID? = null,
    ): PageMetricsResponse {
        val permissions = principal.permissions()

        val page =
            serviceService.get(ServiceId(id), permissions)?.takeIf { it.type == PagesService.TYPE }
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

        val metricsRange =
            MetricsRange.from(range)
                ?: throw ResponseStatusException(HttpStatus.BAD_REQUEST, "unknown range '$range'")

        // resolved with the caller's permissions, so an environment of another tenant is as
        // unknown as one that does not exist
        val selected =
            environment?.let {
                environmentService.get(EnvironmentId(it), permissions)
                    ?: throw ResponseStatusException(HttpStatus.BAD_REQUEST, "unknown environment '$it'")
            }

        return try {
            pageMetricsService.metrics(page, metricsRange, selected?.resourceId).toResponse()
        } catch (e: VictoriaLogsException) {
            throw ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "the log store rejected the query", e)
        } catch (e: IOException) {
            throw ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "the log store is not reachable", e)
        }
    }

    @Operation(operationId = "createPage")
    @PostMapping(value = ["/services/pages"], consumes = [MediaType.APPLICATION_JSON_VALUE])
    @ResponseStatus(HttpStatus.CREATED)
    @ApiResponses(
        ApiResponse(responseCode = "201", description = "Page created"),
        ApiResponse(
            responseCode = "400",
            description = "Name validation failed",
            content = [Content(schema = Schema(implementation = ValidationErrorResponse::class))],
        ),
    )
    fun create(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @RequestBody request: CreatePageRequest,
    ): PageResponse {
        val permissions = principal.permissions()
        // a page carries no configuration of its own on create: the domains it serves are
        // connected through an update, and everything else about it is derived
        val created =
            serviceService.create(principal.tenant, PagesService.TYPE, request.name, emptyMap(), permissions)

        return pageResponse(created, principal.tenantName.name, permissions)
    }

    @Operation(operationId = "updatePage")
    @PutMapping(value = ["/services/pages/{id}"], consumes = [MediaType.APPLICATION_JSON_VALUE])
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "Page updated"),
        ApiResponse(
            responseCode = "400",
            description = "Configuration validation failed",
            content = [Content(schema = Schema(implementation = ValidationErrorResponse::class))],
        ),
    )
    fun update(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
        @RequestBody request: UpdatePageRequest,
    ): PageResponse {
        val permissions = principal.permissions()
        serviceService.get(ServiceId(id), permissions)?.takeIf { it.type == PagesService.TYPE }
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

        // the option the domains are stored under is a list of {entity, environment} objects,
        // and the configuration is persisted as json - the ids go over the boundary as strings
        val updated =
            serviceService.update(
                ServiceId(id),
                PagesServiceConfig(
                    request.domains.map { DomainAssignmentConfig(DomainId(it.domain), EnvironmentId(it.environment)) },
                ).toConfiguration(),
                permissions,
            ) ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

        return pageResponse(
            updated,
            principal.tenantName.name,
            permissions,
        )
    }

    /**
     * Reads what the conversion cannot read for itself, then hands it over. It decrypts nothing: the
     * publish keys are read by [credentials] alone.
     */
    private fun pageResponse(
        page: ServiceEntity,
        tenantName: String,
        permissions: ResourcePermissions,
    ): PageResponse {
        val domains =
            domainService.listForService(page.id, permissions).mapNotNull { domain ->
                val environment = domain.assignment?.environment ?: return@mapNotNull null
                PageDomainResponse(
                    domain =
                        NamedResourceReferenceResponse(
                            id = domain.id.uuid.toString(),
                            resourceId = domain.resourceId.id,
                            name = domain.name.name,
                        ),
                    environment =
                        NamedResourceReferenceResponse(
                            id = environment.id.uuid.toString(),
                            resourceId = environment.resourceId.id,
                            name = environment.name.name,
                        ),
                )
            }

        // every environment the tenant has, whether or not the page runs there yet: the bucket
        // is what a client publishes to, and publishing comes before the first rollout
        val deployed =
            deploymentService.listActive(page.id, permissions).map { it.environment.id }.toSet()

        // The page's own host serves the tenant's default environment and no other; every other
        // environment is reached through the domains connected to it. See CaddyProxyManager,
        // which routes exactly this way - one flat list of addresses would say a name reaches
        // the page, where what a visitor actually reaches is one environment's content.
        val pageUrl =
            "${baseConfiguration.scheme()}://${caddyProxyManager.pageHost(tenantName, page.name.name)}"
        val domainsByEnvironment = domains.groupBy { it.environment.id }

        val tenantEnvironments = environmentService.list(page.resourceGroup.tenant.id, permissions)

        val environments =
            tenantEnvironments.map { environment ->
                val environmentId = environment.id.uuid.toString()
                PageEnvironmentResponse(
                    environment =
                        NamedResourceReferenceResponse(
                            id = environmentId,
                            resourceId = environment.resourceId.id,
                            name = environment.name.name,
                        ),
                    bucket = PagesService.bucket(tenantName, environment.name.name, page.name.name),
                    endpoints =
                        (if (environment.publicDefault) listOf(pageUrl) else emptyList()) +
                            domainsByEnvironment[environmentId].orEmpty().map {
                                "${baseConfiguration.scheme()}://${it.domain.name}"
                            },
                    deployed = environment.id in deployed,
                )
            }

        return page.toResponse(
            domains = domains,
            environments = environments,
            s3Endpoint = caddyProxyManager.s3Endpoint,
            capabilities = serviceManagerRegistry.capabilities(page.type).capabilitiesToResponse(),
            environmentStatus = environmentStatusService.forService(page.id, permissions),
        )
    }
}
