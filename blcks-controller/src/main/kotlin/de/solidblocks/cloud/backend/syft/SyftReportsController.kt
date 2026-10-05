package de.solidblocks.cloud.backend.syft

import de.solidblocks.cloud.backend.security.SolidblocksServerPrincipal
import de.solidblocks.syft.Sbom
import de.solidblocks.syft.SbomParseException
import de.solidblocks.syft.SbomParser
import io.swagger.v3.oas.annotations.Hidden
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException

@Hidden
@RestController
@RequestMapping("/api/v1")
class SyftReportsController(
    private val syftReportsService: SyftReportsService,
) {
    @PostMapping("/syft/reports/cyclonedx", consumes = [MediaType.APPLICATION_JSON_VALUE])
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun cycloneDx(
        @AuthenticationPrincipal principal: SolidblocksServerPrincipal,
        @RequestBody body: String,
    ) {
        val bom = parse("CycloneDX") { Sbom.CycloneDx(SbomParser.parseCycloneDx(body)) }
        syftReportsService.handle(principal.server, principal.serverName, bom, body)
    }

    @PostMapping("/syft/reports/spdx", consumes = [MediaType.APPLICATION_JSON_VALUE])
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun spdx(
        @AuthenticationPrincipal principal: SolidblocksServerPrincipal,
        @RequestBody body: String,
    ) {
        val document = parse("SPDX") { Sbom.Spdx(SbomParser.parseSpdx(body)) }
        syftReportsService.handle(principal.server, principal.serverName, document, body)
    }

    private fun parse(
        format: String,
        block: () -> Sbom,
    ): Sbom =
        try {
            block()
        } catch (e: SbomParseException) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "unparseable $format report", e)
        } catch (e: IllegalArgumentException) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "unparseable $format report", e)
        }
}
