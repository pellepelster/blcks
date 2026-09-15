package de.solidblocks.cloud.backend.info

import de.solidblocks.base.SolidblocksBaseConfiguration
import de.solidblocks.cloud.backend.info.model.InfoResponse
import io.swagger.v3.oas.annotations.Operation
import org.springframework.http.MediaType
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/**
 * The installation's public facts. Unauthenticated on purpose (see `SecurityConfig`): the anonymous
 * pages read it, and it answers nothing that is not already visible in the addresses this
 * installation serves.
 */
@RestController
@RequestMapping("/api/v1", produces = [MediaType.APPLICATION_JSON_VALUE])
class InfoController(
    private val baseConfiguration: SolidblocksBaseConfiguration,
    private val controllerVersion: ControllerVersion,
) {
    @Operation(operationId = "getInfo")
    @GetMapping(value = ["/info"], produces = [MediaType.APPLICATION_JSON_VALUE])
    fun getInfo(): InfoResponse = InfoResponse(baseConfiguration.rootDomain, controllerVersion.version)
}
