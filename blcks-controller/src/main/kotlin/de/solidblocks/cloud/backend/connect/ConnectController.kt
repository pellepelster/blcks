package de.solidblocks.cloud.backend.connect

import de.solidblocks.base.entities.ConnectDeviceId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.cloud.backend.connect.model.ConnectDeviceResponse
import de.solidblocks.cloud.backend.connect.model.ConnectInfoResponse
import de.solidblocks.cloud.backend.connect.model.ConnectRequest
import de.solidblocks.cloud.backend.connect.model.ConnectResponse
import de.solidblocks.cloud.backend.connect.model.toResponse
import de.solidblocks.cloud.backend.model.ValidationErrorResponse
import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import io.swagger.v3.oas.annotations.Operation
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
     * What connecting to this service would involve: which ports it exports and which environments
     * it runs in. Read-only, which is what the console needs - the POST below enrols a device, and
     * a browser has no device key to enrol.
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
     * Asks for access to a service from this machine.
     *
     * Also enrols the machine when its key is new, so there is no separate enrolment call. It is
     * safe to repeat: a key already enrolled finds its own device rather than making a second, and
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
    fun list(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
    ): List<ConnectDeviceResponse> = connectService.list(principal.tenant, principal.permissions()).map { it.toResponse() }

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
    fun delete(
        @AuthenticationPrincipal principal: SolidblocksJwtPrincipal,
        @PathVariable id: UUID,
    ) {
        if (!connectService.delete(ConnectDeviceId(id), principal.permissions())) {
            throw ResponseStatusException(HttpStatus.NOT_FOUND)
        }
    }
}
