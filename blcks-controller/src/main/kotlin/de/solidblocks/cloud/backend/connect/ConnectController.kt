package de.solidblocks.cloud.backend.connect

import de.solidblocks.base.entities.ConnectDeviceId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.cloud.backend.connect.model.ConnectDeviceResponse
import de.solidblocks.cloud.backend.connect.model.ConnectInfoResponse
import de.solidblocks.cloud.backend.connect.model.ConnectRequest
import de.solidblocks.cloud.backend.connect.model.ConnectResponse
import de.solidblocks.cloud.backend.connect.model.toResponse
import de.solidblocks.cloud.backend.model.PagedResponse
import de.solidblocks.cloud.backend.model.Paging
import de.solidblocks.cloud.backend.model.ValidationErrorResponse
import de.solidblocks.cloud.backend.model.toPagedResponse
import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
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
class ConnectController(
    private val connectService: ConnectService,
) {
    /**
     * What connecting to this service would involve: the ports it exports and the environments it
     * runs in. Read-only, which is what the console needs, because the POST below enrols a device
     * and a browser has no device key.
     */
    @Operation(operationId = "getServiceConnectInfo")
    @GetMapping(value = ["/services/{id}/connect"])
    fun info(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
    ): ConnectInfoResponse =
        connectService.info(ServiceId(id), principal.permissions())?.toResponse()
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

    /**
     * Asks for access to a service from this machine, enrolling it when its key is new, so there is
     * no separate enrolment call. Safe to repeat: an enrolled key finds its own device, and
     * repeating is how a caller waits out a `pending` answer.
     */
    @Operation(operationId = "connectToService")
    @PostMapping(value = ["/services/{id}/connect"], consumes = [MediaType.APPLICATION_JSON_VALUE])
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "Where to connect, and whether the device is installed yet"),
        ApiResponse(
            responseCode = "400",
            description =
                "The service is not deployed, its type exports no ports, the environment is ambiguous or not one it " +
                    "runs in, the deployment is not reachable yet, or the key is not a wireguard key",
            content = [Content(schema = Schema(implementation = ValidationErrorResponse::class))],
        ),
        ApiResponse(responseCode = "404", description = "No such service", content = [Content()]),
    )
    fun connect(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
        @RequestBody request: ConnectRequest,
    ): ConnectResponse =
        connectService
            .connect(
                principal.tenant,
                ServiceId(id),
                request.environment,
                request.publicKey,
                request.deviceName,
                principal.permissions(),
            ).toResponse()

    @Operation(operationId = "listConnectDevices")
    @GetMapping(value = ["/connect/devices"])
    @ApiResponses(
        ApiResponse(responseCode = "200", description = "A page of the tenant's connect devices"),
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
    ): PagedResponse<ConnectDeviceResponse> =
        connectService
            .page(
                tenant = principal.tenant,
                permissions = principal.permissions(),
                page = Paging.page(page),
                pageSize = Paging.pageSize(pageSize),
            ).toPagedResponse { it.toResponse() }

    @Operation(operationId = "getConnectDevice")
    @GetMapping(value = ["/connect/devices/{id}"])
    fun get(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
    ): ConnectDeviceResponse =
        connectService.get(ConnectDeviceId(id), principal.permissions())?.toResponse()
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND)

    /**
     * Retires a device. The peer is gone from each machine once it is reconciled, so a device
     * removed here stops being able to connect within the reconcile window rather than at once.
     */
    @Operation(operationId = "deleteConnectDevice")
    @DeleteMapping(value = ["/connect/devices/{id}"])
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @ApiResponses(
        ApiResponse(responseCode = "204", description = "Device removed"),
        // Declared so this operation offers a json response at all: an endpoint whose every
        // response is empty is generated with the any-media type alone, and a client then reads a
        // refusal as bytes it can get no message out of. `ApiExceptionHandler` answers the
        // validation errors of every route with this body.
        ApiResponse(
            responseCode = "400",
            description = "The device cannot be removed",
            content = [Content(schema = Schema(implementation = ValidationErrorResponse::class))],
        ),
    )
    fun delete(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
    ) {
        if (!connectService.delete(ConnectDeviceId(id), principal.permissions())) {
            throw ResponseStatusException(HttpStatus.NOT_FOUND)
        }
    }
}
