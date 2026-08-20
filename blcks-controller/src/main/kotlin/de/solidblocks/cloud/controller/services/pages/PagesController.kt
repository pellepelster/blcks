package de.solidblocks.cloud.controller.services.pages

import de.solidblocks.base.SolidblocksBaseConfiguration
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.cloud.backend.caddy.CaddyProxyManager
import de.solidblocks.cloud.backend.domain.DomainService
import de.solidblocks.cloud.backend.metrics.MetricsRange
import de.solidblocks.cloud.backend.model.NamedResourceReferenceResponse
import de.solidblocks.cloud.backend.model.ValidationErrorResponse
import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import de.solidblocks.cloud.backend.service.PagesService
import de.solidblocks.cloud.backend.service.ServiceService
import de.solidblocks.cloud.controller.services.pages.model.CreatePageRequest
import de.solidblocks.cloud.controller.services.pages.model.PageMetricsResponse
import de.solidblocks.cloud.controller.services.pages.model.PageMetricsSeriesResponse
import de.solidblocks.cloud.controller.services.pages.model.PageMetricsStatusCodeResponse
import de.solidblocks.cloud.controller.services.pages.model.PageResponse
import de.solidblocks.cloud.controller.services.pages.model.PageUserAgentResponse
import de.solidblocks.cloud.controller.services.pages.model.UpdatePageRequest
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.victorialogs.VictoriaLogsException
import io.swagger.v3.oas.annotations.Operation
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

@RestController
@RequestMapping("/api/v1", produces = [MediaType.APPLICATION_JSON_VALUE])
class PagesController(
    private val serviceService: ServiceService,
    private val caddyProxyManager: CaddyProxyManager,
    private val pagesService: PagesService,
    private val domainService: DomainService,
    private val pageMetricsService: PageMetricsService,
    private val baseConfiguration: SolidblocksBaseConfiguration,
) {
    @Operation(operationId = "listPages")
    @GetMapping(value = ["/services/pages"])
    fun list(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
    ): List<PageResponse> =
        serviceService
            .listByType(
                principal.tenant,
                PagesService.TYPE,
                principal.permissions(),
            ).map { toResponse(it, principal.tenantName.name, principal.permissions()) }

    @Operation(operationId = "getPage")
    @GetMapping(value = ["/services/pages/{id}"])
    fun get(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
    ): PageResponse {
        val page =
            serviceService.get(ServiceId(id), principal.permissions())?.takeIf { it.type == PagesService.TYPE }
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)
        return toResponse(
            page,
            principal.tenantName.name,
            principal.permissions(),
        )
    }

    @Operation(operationId = "getPageMetrics")
    @GetMapping(value = ["/services/pages/{id}/metrics"])
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "Request counts for the page"),
        ApiResponse(responseCode = "503", description = "The log store is unavailable"),
    )
    fun metrics(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
        @RequestParam(required = false) range: String?,
    ): PageMetricsResponse {
        val page =
            serviceService.get(ServiceId(id), principal.permissions())?.takeIf { it.type == PagesService.TYPE }
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

        val metricsRange =
            MetricsRange.from(range)
                ?: throw ResponseStatusException(HttpStatus.BAD_REQUEST, "unknown range '$range'")

        return try {
            pageMetricsService.metrics(page, metricsRange).toResponse()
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

        return toResponse(created, principal.tenantName.name, permissions)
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

        // the option the domains are stored under is typed as a list of strings, and the
        // configuration is persisted as json - the ids go over the boundary as strings
        val updated =
            serviceService.update(
                ServiceId(id),
                mapOf(PagesService.DOMAINS to request.domains.map { it.toString() }),
                permissions,
            ) ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

        return toResponse(
            updated,
            principal.tenantName.name,
            permissions,
        )
    }

    private fun PageMetrics.toResponse() =
        PageMetricsResponse(
            range = range.key,
            start = start,
            end = end,
            stepSeconds = range.step.seconds,
            buckets = bucketStarts,
            series =
                classSeries.map {
                    PageMetricsSeriesResponse(it.statusClass.key, it.values, it.total)
                },
            statusCodes =
                statusCodeSeries.map {
                    PageMetricsStatusCodeResponse(it.status, it.statusClass.key, it.values, it.total)
                },
            bytes = bytesValues,
            totalRequests = totalRequests,
            errorRequests = errorRequests,
            errorRate = errorRate,
            totalBytes = totalBytes,
            userAgents = userAgents.map { PageUserAgentResponse(it.group.key, it.values, it.requests) },
        )

    private fun toResponse(
        page: ServiceEntity,
        tenantName: String,
        permissions: ResourcePermissions,
    ): PageResponse {
        val credentials =
            pagesService.credentials(page.id)
                ?: throw IllegalStateException("page ${page.id.uuid} has no s3 credentials")

        val domains =
            domainService.listForService(page.id, permissions).map {
                NamedResourceReferenceResponse(
                    id = it.id.uuid.toString(),
                    resourceId = it.resourceId.id,
                    name = it.name.name,
                )
            }

        return PageResponse(
            id = page.id.uuid.toString(),
            name = page.name.name,
            type = page.type,
            status = page.status.status,
            statusTone = page.status.status.tone,
            health = page.health.status.name,
            created = page.created,
            updated = page.updated,
            domains = domains,
            bucket = PagesService.bucket(tenantName, page.name.name),
            s3Endpoint = caddyProxyManager.s3Endpoint,
            accessKey = credentials.accessKey,
            secretKey = credentials.secretKey,
            listOf(
                "${baseConfiguration.scheme()}://${
                    caddyProxyManager.pageHost(
                        tenantName,
                        page.name.name,
                    )
                }",
            ) + domains.map { "${baseConfiguration.scheme()}://${it.name}" },
        )
    }
}
