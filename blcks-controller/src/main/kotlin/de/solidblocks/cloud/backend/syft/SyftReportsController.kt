package de.solidblocks.cloud.backend.syft

import de.solidblocks.cloud.backend.security.SolidblocksAnsiblePrincipal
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

/**
 * Takes the SBOM documents a machine reports after it installed its updates, authenticated with
 * the api secret of the reporting server (see [SolidblocksAnsiblePrincipal]).
 *
 * One endpoint per format rather than one that reads whichever format arrived: the machine knows
 * which pass it ran, and a document that reaches the wrong endpoint is a fault of the reporter
 * that is better refused than quietly accepted.
 *
 * Hidden from the OpenAPI spec: this is a machine-to-machine endpoint that no generated client
 * should ever call.
 */
@Hidden
@RestController
@RequestMapping("/api/v1/syft/reports")
class SyftReportsController(
    private val syftReportsService: SyftReportsService,
) {
    @PostMapping("/cyclonedx", consumes = [MediaType.APPLICATION_JSON_VALUE])
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun cycloneDx(
        @AuthenticationPrincipal principal: SolidblocksAnsiblePrincipal,
        @RequestBody body: String,
    ) {
        val bom = parse("CycloneDX") { Sbom.CycloneDx(SbomParser.parseCycloneDx(body)) }
        syftReportsService.handle(principal.server, principal.serverName, bom, body)
    }

    @PostMapping("/spdx", consumes = [MediaType.APPLICATION_JSON_VALUE])
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun spdx(
        @AuthenticationPrincipal principal: SolidblocksAnsiblePrincipal,
        @RequestBody body: String,
    ) {
        val document = parse("SPDX") { Sbom.Spdx(SbomParser.parseSpdx(body)) }
        syftReportsService.handle(principal.server, principal.serverName, document, body)
    }

    /**
     * A document that does not parse is the fault of the caller, so it is refused rather than
     * logged and dropped: a machine whose report never arrives must be told.
     */
    private fun parse(
        format: String,
        block: () -> Sbom,
    ): Sbom =
        try {
            block()
        } catch (e: SbomParseException) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "unparseable $format report", e)
        } catch (e: IllegalArgumentException) {
            // kotlinx SerializationException extends IllegalArgumentException, and a body that is
            // not json at all fails before the parser wraps it
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "unparseable $format report", e)
        }
}
