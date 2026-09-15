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

/**
 * Takes the SBOM documents a machine reports after it installed its updates, authenticated with the
 * api secret of the reporting server (see [SolidblocksServerPrincipal]).
 *
 * One endpoint per format: the machine knows which pass it ran, and a document at the wrong
 * endpoint is a fault of the reporter and is refused.
 *
 * Hidden from the OpenAPI spec, because no generated client should call it.
 */
@Hidden
@RestController
// No `produces`: the endpoints below answer 204 and no body, so there is no media type to
// state. They are `@Hidden` intakes a machine posts to, and a media type here would only
// narrow what an `Accept` header may ask for.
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
