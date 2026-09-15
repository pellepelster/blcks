package de.solidblocks.cloud.controller.providers.hetzner

import de.solidblocks.cloud.backend.model.ValidationErrorResponse
import de.solidblocks.cloud.backend.security.SolidblocksAdminPrincipal
import de.solidblocks.cloud.controller.providers.hetzner.model.CreateHetznerCloudProviderRequest
import de.solidblocks.cloud.controller.providers.hetzner.model.HetznerCloudProviderResponse
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.responses.ApiResponses
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1", produces = [MediaType.APPLICATION_JSON_VALUE])
class HetznerCloudProviderController(
    private val hetznerCloudProviderService: HetznerCloudProviderService,
) {
    @Operation(operationId = "adminCreateHetznerCloudProvider")
    @PostMapping(
        value = ["/admin/providers/hetzner-cloud"],
        consumes = [MediaType.APPLICATION_JSON_VALUE],
        produces = [MediaType.APPLICATION_JSON_VALUE],
    )
    @ResponseStatus(HttpStatus.CREATED)
    @ApiResponses(
        ApiResponse(responseCode = "201", description = "Provider created"),
        ApiResponse(
            responseCode = "400",
            description = "The name is taken, or the api token is not valid",
            content = [
                Content(
                    mediaType = MediaType.APPLICATION_JSON_VALUE,
                    schema = Schema(implementation = ValidationErrorResponse::class),
                ),
            ],
        ),
    )
    fun create(
        @AuthenticationPrincipal principal: SolidblocksAdminPrincipal,
        @RequestBody request: CreateHetznerCloudProviderRequest,
    ): HetznerCloudProviderResponse {
        val provider =
            hetznerCloudProviderService.create(request.name, request.apiKey, adminPermissions(), request.description)
        return HetznerCloudProviderResponse(
            name = provider.name.name,
            type = provider.type,
            description = provider.description,
        )
    }
}
