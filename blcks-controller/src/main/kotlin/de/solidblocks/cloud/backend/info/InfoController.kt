package de.solidblocks.cloud.backend.info

import de.solidblocks.cloud.backend.info.model.InfoResponse
import io.swagger.v3.oas.annotations.Operation
import org.springframework.http.MediaType
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1")
class InfoController {
    @Operation(operationId = "getInfo")
    @GetMapping(value = ["/info"], produces = [MediaType.APPLICATION_JSON_VALUE])
    fun getInfo(): InfoResponse = InfoResponse("hello world")
}
