package de.solidblocks.cloud.backend.deployment

import de.solidblocks.base.entities.DeploymentId
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.ServerTypeId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.cloud.backend.deployment.model.CreateDeploymentRequest
import de.solidblocks.cloud.backend.deployment.model.DeploymentLogPageResponse
import de.solidblocks.cloud.backend.deployment.model.DeploymentMetricsResponse
import de.solidblocks.cloud.backend.deployment.model.DeploymentResponse
import de.solidblocks.cloud.backend.deployment.model.DeploymentServiceResponse
import de.solidblocks.cloud.backend.deployment.model.toResponse
import de.solidblocks.cloud.backend.metrics.MetricsRange
import de.solidblocks.cloud.backend.model.PagedResponse
import de.solidblocks.cloud.backend.model.Paging
import de.solidblocks.cloud.backend.model.ValidationErrorResponse
import de.solidblocks.cloud.backend.model.toPagedResponse
import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import de.solidblocks.cloud.controller.service.ServiceManagerRegistry
import de.solidblocks.cloud.controller.service.model.ServiceMetricsConfigResponse
import de.solidblocks.cloud.controller.service.model.metricsConfigResponse
import de.solidblocks.cloud.controller.service.model.toResponse
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.victorialogs.VictoriaLogsException
import de.solidblocks.victorialogs.VictoriaMetricsException
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.responses.ApiResponses
import org.springframework.context.annotation.Lazy
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException
import java.io.IOException
import java.time.Instant
import java.util.UUID

@RestController
@RequestMapping("/api/v1", produces = [MediaType.APPLICATION_JSON_VALUE])
class DeploymentsController(
    private val deploymentService: DeploymentService,
    private val deploymentLogsService: DeploymentLogsService,
    private val deploymentMetricsService: DeploymentMetricsService,
    // lazy: the registry holds the managers, and one of them reaches back into deployments
    @param:Lazy private val serviceManagerRegistry: ServiceManagerRegistry,
) {
    /**
     * The tenant's deployments, newest first.
     *
     * [active] keeps only what each service runs now. Left out, the page holds the whole history,
     * superseded and deleted rollouts included, which is what a reader of a service's past asks
     * for. The console's lists pass `true`, because they show what is running.
     *
     * [service] narrows the page to the rollouts of one service, in the query rather than in the
     * reader; a caller that wants a service's own deployments names it here.
     */
    @Operation(operationId = "listDeployments")
    @GetMapping(value = ["/deployments"])
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "A page of the tenant's deployments"),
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
        @RequestParam(required = false) active: Boolean? = null,
        @RequestParam(required = false) service: UUID? = null,
    ): PagedResponse<DeploymentResponse> =
        deploymentService
            .page(
                permissions = principal.permissions(),
                page = Paging.page(page),
                pageSize = Paging.pageSize(pageSize),
                activeOnly = active ?: false,
                service = service?.let { ServiceId(it) },
            ).toPagedResponse { it.response() }

    @Operation(operationId = "getDeployment")
    @GetMapping(value = ["/deployments/{id}"])
    fun get(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
    ): DeploymentResponse =
        (
            deploymentService.get(DeploymentId(id), principal.permissions())
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)
        ).response()

    /** Answers [DeploymentServiceResponse.capabilities] from the type's own manager. */
    private fun DeploymentEntity.response() = toResponse(serviceManagerRegistry.capabilities(service.type).toResponse())

    /**
     * The journal of the deployment's server, newest first. A page reads a window that ends at
     * [until]: the first page answers the end it used as `windowEnd` and the following pages hand
     * it back, so the offsets stay put while records arrive. [since] answers what came after a
     * point in time and does not page.
     *
     * [deploymentOnly] defaults to true, this deployment's own records. False widens the read to
     * every deployment of the same service in the same environment.
     */
    @Operation(operationId = "listDeploymentLogs")
    @GetMapping(value = ["/deployments/{id}/logs"])
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "A page of the deployment's log"),
        ApiResponse(responseCode = "400", description = "since and until together, or a page or page size out of range"),
        ApiResponse(responseCode = "503", description = "The log store is unavailable"),
    )
    fun logs(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
        @Parameter(
            description = "The 0-based page to read; the first page when left out.",
            schema = Schema(type = "integer", format = "int32", minimum = "0", defaultValue = "0"),
        )
        @RequestParam(required = false) page: Int? = null,
        @Parameter(
            description = "How many entries the page holds; at most 500, and 100 when left out.",
            schema = Schema(type = "integer", format = "int32", minimum = "1", maximum = "500", defaultValue = "100"),
        )
        @RequestParam(required = false) pageSize: Int? = null,
        @RequestParam(required = false) search: String?,
        @RequestParam(required = false) until: Instant?,
        @RequestParam(required = false) since: Instant?,
        @RequestParam(required = false) deploymentOnly: Boolean?,
    ): DeploymentLogPageResponse {
        val deployment =
            deploymentService.get(DeploymentId(id), principal.permissions())
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

        if (since != null && until != null) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "since and until exclude each other")
        }
        val size =
            Paging.pageSize(
                pageSize,
                max = DeploymentLogsService.MAX_PAGE_SIZE,
                default = DeploymentLogsService.DEFAULT_PAGE_SIZE,
            )
        val requested = Paging.page(page)
        val term = search?.takeIf { it.isNotBlank() }
        val own = deploymentOnly ?: true

        return try {
            if (since != null) {
                deploymentLogsService.since(deployment, since, size, term, own)
            } else {
                deploymentLogsService.page(deployment, requested, size, term, until, own)
            }.toResponse()
        } catch (e: VictoriaLogsException) {
            throw ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "the log store rejected the query", e)
        } catch (e: IOException) {
            throw ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "the log store is not reachable", e)
        }
    }

    /**
     * What this deployment's metrics tab can draw, and over which windows. Read before the
     * readings themselves, which carry chart ids and values alone.
     *
     * Answered for the deployment rather than for its type, because a type can report something
     * only when the deployment was set up for it - the readings of the java virtual machine, which
     * need an exporter the service has to ask for. The type-wide
     * `/services/{type}/metrics/config` answers what a type offers in general; it names no
     * deployment and so cannot know.
     */
    @Operation(operationId = "getDeploymentMetricsConfig")
    @GetMapping(value = ["/deployments/{id}/metrics/config"])
    fun metricsConfig(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
    ): ServiceMetricsConfigResponse {
        val deployment =
            deploymentService.get(DeploymentId(id), principal.permissions())
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

        // the windows are the type's, and every window the enum knows for a type this controller
        // no longer has a manager for
        val ranges = serviceManagerRegistry.byType(deployment.service.type)?.metricRanges() ?: MetricsRange.entries

        return metricsConfigResponse(ranges, deploymentMetricsService.chartDefinitions(deployment))
    }

    /**
     * What the deployment's server was doing over [range]: how hot, how full, how busy. The
     * readings come from the server's own shipper, so a deployment older than that shipper answers
     * empty charts rather than an error.
     */
    @Operation(operationId = "getDeploymentMetrics")
    @GetMapping(value = ["/deployments/{id}/metrics"])
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "The machine's readings over the window"),
        ApiResponse(responseCode = "400", description = "Unknown range"),
        ApiResponse(responseCode = "503", description = "The metric store is unavailable"),
    )
    fun metrics(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
        @RequestParam(required = false) range: String?,
    ): DeploymentMetricsResponse {
        val deployment =
            deploymentService.get(DeploymentId(id), principal.permissions())
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

        // against what the type offers, not merely what the enum knows: a window its metric config
        // never advertised is a request the console could not have made
        val offered = serviceManagerRegistry.byType(deployment.service.type)?.metricRanges() ?: MetricsRange.entries
        val window =
            MetricsRange.from(range)?.takeIf { it in offered }
                ?: throw ResponseStatusException(HttpStatus.BAD_REQUEST, "unknown range '$range'")

        return try {
            deploymentMetricsService.metrics(deployment, window).toResponse()
        } catch (e: VictoriaMetricsException) {
            throw ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "the metric store rejected the query", e)
        } catch (e: IOException) {
            throw ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "the metric store is not reachable", e)
        }
    }

    /**
     * Asks for the deployment to be undeployed, and answers it with the request recorded. Each
     * refusal - superseded or deleted, a takeout in progress, a service that links to it and runs
     * beside it - comes back as a validation error with its own code.
     */
    @Operation(operationId = "requestDeploymentDeletion")
    @DeleteMapping(value = ["/deployments/{id}"])
    fun requestDeletion(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
    ): DeploymentResponse =
        (
            deploymentService.requestDeletion(DeploymentId(id), principal.permissions())
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)
        ).response()

    /**
     * Deploys a service into an environment. A service or environment this caller cannot see is a
     * 404, as it would be directly. Everything the request got wrong - the configuration version,
     * the server type, a redeploy of what already runs - is a validation error with its own code.
     */
    @Operation(operationId = "createDeployment")
    @PostMapping(value = ["/deployments"], consumes = [MediaType.APPLICATION_JSON_VALUE])
    @ResponseStatus(HttpStatus.CREATED)
    @ApiResponses(
        ApiResponse(responseCode = "201", description = "The deployment, recorded and scheduled"),
        ApiResponse(
            responseCode = "400",
            description = "The request names a version or server type the service cannot take, or it already runs this version",
            content = [Content(schema = Schema(implementation = ValidationErrorResponse::class))],
        ),
        ApiResponse(responseCode = "404", description = "No such service or environment", content = [Content()]),
        ApiResponse(responseCode = "409", description = "The deployment it would supersede is still being applied", content = [Content()]),
    )
    fun create(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @RequestBody request: CreateDeploymentRequest,
    ): DeploymentResponse =
        deploymentService
            .create(
                ServiceId(request.service),
                EnvironmentId(request.environment),
                request.version,
                principal.permissions(),
                request.serverType?.let { ServerTypeId(it) },
            ).response()
}
