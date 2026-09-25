package de.solidblocks.cloud.controller.service

import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.cloud.backend.deployment.HostMetricCharts
import de.solidblocks.cloud.backend.model.PagedResponse
import de.solidblocks.cloud.backend.model.Paging
import de.solidblocks.cloud.backend.model.ValidationErrorResponse
import de.solidblocks.cloud.backend.model.toPagedResponse
import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import de.solidblocks.cloud.controller.service.model.ServiceFrontendConfiguration
import de.solidblocks.cloud.controller.service.model.ServiceLinkGroupResponse
import de.solidblocks.cloud.controller.service.model.ServiceMetricsConfigResponse
import de.solidblocks.cloud.controller.service.model.ServiceResponse
import de.solidblocks.cloud.controller.service.model.ServiceSecretRotationResponse
import de.solidblocks.cloud.controller.service.model.ServiceStatusResponse
import de.solidblocks.cloud.controller.service.model.ServiceVersionResponse
import de.solidblocks.cloud.controller.service.model.ValidateWizardStepRequest
import de.solidblocks.cloud.controller.service.model.metricsConfigResponse
import de.solidblocks.cloud.controller.service.model.toResponse
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.responses.ApiResponses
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
import java.util.UUID

@RestController
@RequestMapping("/api/v1", produces = [MediaType.APPLICATION_JSON_VALUE])
class ServicesController(
    private val serviceService: ServiceService,
    private val serviceLinkService: ServiceLinkService,
    private val serviceManagerRegistry: ServiceManagerRegistry,
    private val environmentStatusService: ServiceEnvironmentStatusService,
) {
    @Operation(operationId = "validateWizardStep")
    @PostMapping(value = ["/services/wizard/validate-step"], consumes = [MediaType.APPLICATION_JSON_VALUE])
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "Step is valid"),
        ApiResponse(
            responseCode = "400",
            description = "Step validation failed",
            content = [Content(schema = Schema(implementation = ValidationErrorResponse::class))],
        ),
    )
    fun validateWizardStep(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @RequestBody request: ValidateWizardStepRequest,
    ) {
        serviceService.validateWizardStep(request.type, request.stepId, request.attributes)
    }

    /**
     * The tenant's services, by name. [type] narrows the page to one service type, which is what a
     * caller that only handles one asks for. [name] narrows it to the services whose name contains
     * it, ignoring case and surrounding whitespace.
     */
    @Operation(operationId = "listServices")
    @GetMapping(value = ["/services"])
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "A page of the tenant's services"),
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
        @RequestParam(required = false) type: String? = null,
        @Parameter(
            description = "Keeps the services whose name contains it, ignoring case; blank or absent keeps every service.",
        )
        @RequestParam(required = false) name: String? = null,
    ): PagedResponse<ServiceResponse> {
        val permissions = principal.permissions()
        // one read for the whole list rather than a lookup per row
        val environments = environmentStatusService.forTenant(principal.tenant, permissions)

        return serviceService
            .page(
                tenant = principal.tenant,
                permissions = permissions,
                page = Paging.page(page),
                pageSize = Paging.pageSize(pageSize),
                type = type,
                name = name?.trim()?.takeIf { it.isNotEmpty() },
            ).toPagedResponse {
                it.toResponse(
                    serviceManagerRegistry.capabilities(it.type).toResponse(),
                    environments[it.id.uuid.toString()].orEmpty(),
                )
            }
    }

    @Operation(operationId = "uiConfigurations")
    @GetMapping(value = ["/services/wizard/configuration"])
    fun uiConfigurations(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
    ): List<ServiceFrontendConfiguration> = serviceManagerRegistry.frontendConfigurations()

    /**
     * What the service is doing, environment by environment. Superseded deployments are left out,
     * because their jobs are gone and their readings stand still while looking like an answer.
     */
    @Operation(operationId = "getServiceStatus")
    @GetMapping(value = ["/services/{id}/status"])
    fun status(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
    ): ServiceStatusResponse {
        val permissions = principal.permissions()
        val service =
            serviceService.get(ServiceId(id), permissions) ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

        return ServiceStatusResponse(environmentStatusService.forService(service.id, permissions))
    }

    @Operation(operationId = "listServiceVersions")
    @GetMapping(value = ["/services/{id}/versions"])
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "A page of the service's configuration versions, newest first"),
        ApiResponse(responseCode = "400", description = "A page or page size out of range"),
        ApiResponse(responseCode = "404", description = "No such service"),
    )
    fun versions(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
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
    ): PagedResponse<ServiceVersionResponse> =
        (
            serviceService.pageConfigurationVersions(
                id = ServiceId(id),
                permissions = principal.permissions(),
                page = Paging.page(page),
                pageSize = Paging.pageSize(pageSize),
            ) ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)
        ).toPagedResponse { ServiceVersionResponse(it.version, it.timestamp) }

    @Operation(operationId = "listServiceLinkVariables")
    @GetMapping(value = ["/services/{id}/link-variables"])
    fun linkVariables(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
    ): List<ServiceLinkGroupResponse> =
        (
            serviceLinkService.groups(ServiceId(id), principal.permissions())
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)
        ).map { it.toResponse() }

    @Operation(operationId = "getServiceMetricsConfig")
    @GetMapping(value = ["/services/{type}/metrics/config"])
    fun metricsConfig(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable type: String,
    ): ServiceMetricsConfigResponse {
        val manager =
            serviceManagerRegistry.byType(type)
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

        return metricsConfigResponse(manager.metricRanges(), HostMetricCharts.chartsOf(manager))
    }

    /**
     * Mints the next generation of every secret the type keeps for the service in one environment,
     * and answers the configuration version that carries them.
     *
     * The environment is in the path because the secrets are: a service holds its own set per
     * environment, and rotating one leaves the others alone. Nothing is deployed here; the running
     * deployment keeps its secrets, and the version answered has to be deployed.
     */
    @Operation(operationId = "rotateServiceSecrets")
    @PostMapping(value = ["/services/{id}/environments/{environmentId}/rotate-secrets"])
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "Secrets rotated"),
        ApiResponse(
            responseCode = "400",
            description = "The type keeps no secrets, or the service has never run in the environment",
            content = [Content(schema = Schema(implementation = ValidationErrorResponse::class))],
        ),
    )
    fun rotateServiceSecrets(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
        @PathVariable environmentId: UUID,
    ): ServiceSecretRotationResponse =
        (
            serviceService.rotateSecrets(ServiceId(id), EnvironmentId(environmentId), principal.permissions())
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)
        ).toResponse()

    @Operation(operationId = "deleteService")
    @DeleteMapping(value = ["/services/{id}"])
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @ApiResponses(
        ApiResponse(responseCode = "204", description = "Service deleted"),
        ApiResponse(
            responseCode = "400",
            description =
                "Service cannot be deleted yet: SERVICE_DEPLOYED (active deployment), DEPLOYMENT_UNDEPLOYING (undeploy not " +
                    "complete), SERVER_DELETING (a server is still being destroyed) or SERVICE_LINKED (another service links to it)",
            content = [Content(schema = Schema(implementation = ValidationErrorResponse::class))],
        ),
    )
    fun delete(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
    ) {
        if (!serviceService.delete(ServiceId(id), principal.permissions())) {
            throw ResponseStatusException(HttpStatus.NOT_FOUND)
        }
    }
}
