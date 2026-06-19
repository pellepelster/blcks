package de.solidblocks.backend.service

import de.solidblocks.backend.error.ErrorMessage
import de.solidblocks.backend.error.ValidationErrorsException
import de.solidblocks.backend.model.ValidationErrorResponse
import de.solidblocks.backend.security.SolidblocksPrincipal
import de.solidblocks.backend.service.model.CreateServiceRequest
import de.solidblocks.backend.service.model.DropdownChoice
import de.solidblocks.backend.service.model.LinkVariableResponse
import de.solidblocks.backend.service.model.LinkVariableSelectionResponse
import de.solidblocks.backend.service.model.LinkableServiceVariablesResponse
import de.solidblocks.backend.service.model.ServiceFrontendConfiguration
import de.solidblocks.backend.service.model.ServiceLinkRequest
import de.solidblocks.backend.service.model.ServiceReferenceResponse
import de.solidblocks.backend.service.model.ServiceResponse
import de.solidblocks.backend.service.model.UpdateServiceRequest
import de.solidblocks.backend.service.model.ValidateWizardStepRequest
import de.solidblocks.model.entities.ServiceId
import de.solidblocks.model.resources.ResourcePermissions
import de.solidblocks.model.services.ServiceEntity
import de.solidblocks.model.services.ServiceEntityReference
import de.solidblocks.model.services.ServiceLink
import de.solidblocks.model.services.ServiceLinkVariable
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
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException
import java.util.UUID

@RestController
@RequestMapping("/api/v1", produces = [MediaType.APPLICATION_JSON_VALUE])
class ServicesController(
    private val servicesService: ServicesService,
    private val serviceManagerRegistry: ServiceManagerRegistry,
) {
    @PostMapping(value = ["/services"], consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun createFromWizard(
        @AuthenticationPrincipal principal: SolidblocksPrincipal,
        @RequestBody request: CreateServiceRequest,
    ): ServiceResponse =
        servicesService
            .createFromWizard(
                principal.tenant,
                request.type,
                request.name,
                request.configuration,
                request.links.toServiceLinks(),
                permissions(principal),
            ).toResponse()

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
        @AuthenticationPrincipal principal: SolidblocksPrincipal,
        @RequestBody request: ValidateWizardStepRequest,
    ) {
        servicesService.validateWizardStep(request.type, request.stepId, request.attributes)
    }

    @GetMapping(value = ["/services"])
    fun list(
        @AuthenticationPrincipal principal: SolidblocksPrincipal,
    ): List<ServiceResponse> = servicesService.list(principal.tenant, permissions(principal)).map { it.toResponse() }

    @GetMapping(value = ["/services/ui/configuration"])
    fun uiConfigurations(
        @AuthenticationPrincipal principal: SolidblocksPrincipal,
    ): List<ServiceFrontendConfiguration> = serviceManagerRegistry.frontendConfigurations()

    @GetMapping(value = ["/services/types/{type}/links"])
    fun linkableServices(
        @AuthenticationPrincipal principal: SolidblocksPrincipal,
        @PathVariable type: String,
    ): List<DropdownChoice> =
        servicesService
            .linkableServices(principal.tenant, type, permissions(principal))
            .map { DropdownChoice(it.name.name, it.id.uuid.toString()) }

    @GetMapping(value = ["/services/types/{type}/link-variables"])
    fun linkVariables(
        @AuthenticationPrincipal principal: SolidblocksPrincipal,
        @PathVariable type: String,
    ): List<LinkableServiceVariablesResponse> =
        servicesService
            .linkableServices(principal.tenant, type, permissions(principal))
            .mapNotNull { service ->
                val variables = serviceManagerRegistry.byType(service.type)?.linkVariables(type).orEmpty()
                variables
                    .takeIf { it.isNotEmpty() }
                    ?.let { vars ->
                        LinkableServiceVariablesResponse(
                            service.id.uuid.toString(),
                            service.name.name,
                            vars.map { LinkVariableResponse(it.name, it.description) },
                        )
                    }
            }

    @GetMapping(value = ["/services/{id}"])
    fun get(
        @AuthenticationPrincipal principal: SolidblocksPrincipal,
        @PathVariable id: UUID,
    ): ServiceResponse {
        val permissions = permissions(principal)
        val service =
            servicesService.get(ServiceId(id), permissions) ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)
        return service.toResponse(servicesService.getConfiguration(ServiceId(id), permissions) ?: emptyMap())
    }

    @PutMapping(value = ["/services/{id}"], consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun update(
        @AuthenticationPrincipal principal: SolidblocksPrincipal,
        @PathVariable id: UUID,
        @RequestBody request: UpdateServiceRequest,
    ): ServiceResponse {
        val permissions = permissions(principal)
        val service =
            servicesService.update(ServiceId(id), request.name, request.configuration, request.links?.toServiceLinks(), permissions)
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)
        return service.toResponse(servicesService.getConfiguration(ServiceId(id), permissions) ?: emptyMap())
    }

    @DeleteMapping(value = ["/services/{id}"])
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @ApiResponses(
        ApiResponse(responseCode = "204", description = "Service deleted"),
        ApiResponse(
            responseCode = "400",
            description = "Service is still linked by another service",
            content = [Content(schema = Schema(implementation = ValidationErrorResponse::class))],
        ),
    )
    fun delete(
        @AuthenticationPrincipal principal: SolidblocksPrincipal,
        @PathVariable id: UUID,
    ) {
        if (!servicesService.delete(ServiceId(id), permissions(principal))) {
            throw ResponseStatusException(HttpStatus.NOT_FOUND)
        }
    }

    private fun permissions(principal: SolidblocksPrincipal) = ResourcePermissions.tenantPermissions(principal.tenantName)

    private fun List<ServiceLinkRequest>.toServiceLinks(): List<ServiceLink> =
        map { link ->
            ServiceLink(
                link.service.toServiceId(),
                link.variables.map { ServiceLinkVariable(it.name, it.alias) },
            )
        }

    private fun String.toServiceId(): ServiceId =
        try {
            ServiceId(UUID.fromString(this))
        } catch (_: IllegalArgumentException) {
            throw ValidationErrorsException(
                listOf(ErrorMessage("UNKNOWN_LINK", "links", "linked service '$this' is not a valid id")),
            )
        }

    private fun ServiceEntity.toResponse(configuration: Map<String, Any> = emptyMap()) =
        ServiceResponse(id.uuid.toString(), name.name, type, version, links.map { it.toReferenceResponse() })
            .apply { this.configuration.putAll(configuration) }

    private fun ServiceEntityReference.toReferenceResponse() =
        ServiceReferenceResponse(
            id.uuid.toString(),
            name.name,
            type,
            resourceId.id,
            variables.map { LinkVariableSelectionResponse(it.name, it.alias) },
        )
}
