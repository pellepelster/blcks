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
import de.solidblocks.cloud.backend.model.ValidationErrorResponse
import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import de.solidblocks.cloud.controller.service.ServiceManagerRegistry
import de.solidblocks.cloud.controller.service.model.toResponse
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.victorialogs.VictoriaLogsException
import de.solidblocks.victorialogs.VictoriaMetricsException
import io.swagger.v3.oas.annotations.Operation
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
    @Operation(operationId = "listDeployments")
    @GetMapping(value = ["/deployments"])
    fun list(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
    ): List<DeploymentResponse> = deploymentService.list(principal.permissions()).map { it.response() }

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
     * The journal of the deployment's machine, newest first. A page reads a window that ends at
     * [until] - the first page answers the end it used as `windowEnd`, the following pages hand
     * it back, so the offsets stay put while records arrive. [since] instead answers what came
     * after a point in time, for a view that follows along; it does not page.
     *
     * [deploymentOnly] defaults to true, which is this deployment's own records. False widens the
     * read to every deployment of the same service in the same environment, so a service's log
     * can be followed across the rollouts it went through.
     */
    @Operation(operationId = "getDeploymentLogs")
    @GetMapping(value = ["/deployments/{id}/logs"])
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "A page of the deployment's log"),
        ApiResponse(responseCode = "400", description = "since and until together, or a page out of range"),
        ApiResponse(responseCode = "503", description = "The log store is unavailable"),
    )
    fun logs(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
        @RequestParam(required = false) page: Int?,
        @RequestParam(required = false) pageSize: Int?,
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
        val size = pageSize ?: DeploymentLogsService.DEFAULT_PAGE_SIZE
        if ((page ?: 0) < 0 || size !in 1..DeploymentLogsService.MAX_PAGE_SIZE) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "page out of range")
        }
        val term = search?.takeIf { it.isNotBlank() }
        val own = deploymentOnly ?: true

        return try {
            if (since != null) {
                deploymentLogsService.since(deployment, since, size, term, own)
            } else {
                deploymentLogsService.page(deployment, page ?: 0, size, term, until, own)
            }.toResponse()
        } catch (e: VictoriaLogsException) {
            throw ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "the log store rejected the query", e)
        } catch (e: IOException) {
            throw ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "the log store is not reachable", e)
        }
    }

    /**
     * What the deployment's machine was doing over [range]: how hot, how full, how busy. The
     * readings are the ones the machine's own shipper writes, so a deployment older than that
     * shipper answers empty charts rather than an error - there is nothing to show, and that is
     * not a failure.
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
     * Asks for the deployment to be undeployed, and answers it with the request recorded. The
     * refusals (superseded or deleted, a takeout in progress, a linked service) come back as
     * validation errors with their own codes.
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
     * Deploys a service into an environment. A service or environment the body names and this
     * caller cannot see is a 404, the same as asking for it directly; everything the request got
     * wrong - the configuration version, the server type, a redeploy of what already runs - comes
     * back as a validation error with its own code.
     */
    @Operation(operationId = "createDeployment")
    @PostMapping(value = ["/deployments"], consumes = [MediaType.APPLICATION_JSON_VALUE])
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "The deployment, recorded and scheduled"),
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
