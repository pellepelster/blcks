package de.solidblocks.cloud.controller.providers.aws

import de.solidblocks.cloud.backend.security.SolidblocksAdminPrincipal
import de.solidblocks.cloud.controller.providers.aws.model.AwsProviderResponse
import de.solidblocks.cloud.controller.providers.aws.model.CreateAwsProviderRequest
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import io.swagger.v3.oas.annotations.Operation
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/admin/providers/aws")
class AwsProviderController(
    private val awsProviderService: AwsProviderService,
) {
    @Operation(operationId = "adminCreateAwsProvider")
    @PostMapping(
        consumes = [MediaType.APPLICATION_JSON_VALUE],
        produces = [MediaType.APPLICATION_JSON_VALUE],
    )
    @ResponseStatus(HttpStatus.CREATED)
    fun create(
        @AuthenticationPrincipal principal: SolidblocksAdminPrincipal,
        @RequestBody request: CreateAwsProviderRequest,
    ): AwsProviderResponse {
        val provider =
            awsProviderService.create(
                request.name,
                request.accessKeyId,
                request.secretAccessKey,
                adminPermissions(),
                request.description,
            )
        return AwsProviderResponse(name = provider.name.name, type = provider.type, description = provider.description)
    }
}
