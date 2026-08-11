package de.solidblocks.cloud.backend.pages

import de.solidblocks.cloud.backend.caddy.CaddyProxyManager
import de.solidblocks.cloud.backend.domain.DomainsService
import de.solidblocks.cloud.backend.metrics.MetricsRange
import de.solidblocks.cloud.backend.model.ResourceReferenceResponse
import de.solidblocks.cloud.backend.model.ValidationErrorResponse
import de.solidblocks.cloud.backend.pages.model.PageMetricsResponse
import de.solidblocks.cloud.backend.pages.model.PageMetricsSeriesResponse
import de.solidblocks.cloud.backend.pages.model.PageMetricsStatusCodeResponse
import de.solidblocks.cloud.backend.pages.model.PageResponse
import de.solidblocks.cloud.backend.pages.model.UpdatePageRequest
import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import de.solidblocks.cloud.backend.service.PagesService
import de.solidblocks.cloud.backend.service.ServicesService
import de.solidblocks.cloud.backend.status.EntityStatusService
import de.solidblocks.cloud.model.entities.ServiceId
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.cloud.model.status.EntityStatus
import de.solidblocks.victorialogs.VictoriaLogsException
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.responses.ApiResponses
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException
import java.io.IOException
import java.util.UUID

@RestController
@RequestMapping("/api/v1", produces = [MediaType.APPLICATION_JSON_VALUE])
class PagesController(
    private val servicesService: ServicesService,
    private val entityStatusService: EntityStatusService,
    private val caddyProxyManager: CaddyProxyManager,
    private val pagesService: PagesService,
    private val domainsService: DomainsService,
    private val pageMetricsService: PageMetricsService,
) {
    @Operation(operationId = "listPages")
    @GetMapping(value = ["/pages"])
    fun list(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
    ): List<PageResponse> =
        servicesService
            .listByType(
                principal.tenant,
                PagesService.TYPE,
                principal.permissions(),
            ).map { toResponse(it, principal.tenantName.name, principal.permissions()) }

    @Operation(operationId = "getPage")
    @GetMapping(value = ["/pages/{id}"])
    fun get(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
    ): PageResponse {
        val page =
            servicesService.get(ServiceId(id), principal.permissions())?.takeIf { it.type == PagesService.TYPE }
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)
        // only the single get carries the stored configuration; the list stays lean
        return toResponse(
            page,
            principal.tenantName.name,
            principal.permissions(),
            servicesService.getConfiguration(page.id, principal.permissions()) ?: emptyMap(),
        )
    }

    @Operation(operationId = "getPageMetrics")
    @GetMapping(value = ["/pages/{id}/metrics"])
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "Request counts for the page"),
        ApiResponse(responseCode = "503", description = "The log store is unavailable"),
    )
    fun metrics(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
        @RequestParam(required = false) range: String?,
    ): PageMetricsResponse {
        // the permission conditions in the repository are the authorization: another
        // tenant's page is not returned at all. The resource id the log query is built
        // from comes from this entity and never from the request, or any tenant could
        // ask for any other tenant's logs
        val page =
            servicesService.get(ServiceId(id), principal.permissions())?.takeIf { it.type == PagesService.TYPE }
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

    @Operation(operationId = "updatePage")
    @PutMapping(value = ["/pages/{id}"], consumes = [MediaType.APPLICATION_JSON_VALUE])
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
        servicesService.get(ServiceId(id), permissions)?.takeIf { it.type == PagesService.TYPE }
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

        val updated =
            servicesService.update(ServiceId(id), request.configuration, permissions)
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

        return toResponse(
            updated,
            principal.tenantName.name,
            permissions,
            servicesService.getConfiguration(updated.id, permissions) ?: emptyMap(),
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
        )

    private fun toResponse(
        page: ServiceEntity,
        tenantName: String,
        permissions: ResourcePermissions,
        configuration: Map<String, Any> = emptyMap(),
    ): PageResponse {
        val credentials =
            pagesService.credentials(page.id)
                ?: throw IllegalStateException("page ${page.id.uuid} has no s3 credentials")

        val domains =
            domainsService.listForService(page.id, permissions).map {
                ResourceReferenceResponse(id = it.id.uuid.toString(), resourceId = null, name = it.name.name)
            }

        return PageResponse(
            id = page.id.uuid.toString(),
            name = page.name.name,
            type = page.type,
            status = entityStatusService.latest(page.id)?.status?.name ?: EntityStatus.unknown.name,
            health = page.health.status.name,
            created = page.created,
            updated = page.updated,
            domains = domains,
            bucket = PagesService.bucket(tenantName, page.name.name),
            s3Endpoint = caddyProxyManager.s3Endpoint,
            accessKey = credentials.accessKey,
            secretKey = credentials.secretKey,
            url = "http://${caddyProxyManager.pageHost(tenantName, page.name.name)}",
        ).apply {
            // the typed `domains` field is the wire representation of the connections;
            // drop the manager's id overlay so the key is not emitted twice
            this.configuration.putAll(configuration - "domains")
        }
    }
}
