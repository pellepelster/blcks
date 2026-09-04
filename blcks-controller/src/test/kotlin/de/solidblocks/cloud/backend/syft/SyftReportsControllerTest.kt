package de.solidblocks.cloud.backend.syft

import de.solidblocks.base.entities.ServerId
import de.solidblocks.base.entities.ServerName
import de.solidblocks.cloud.backend.security.SolidblocksAnsiblePrincipal
import de.solidblocks.syft.Sbom
import de.solidblocks.syft.SbomParser
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.springframework.http.HttpStatus
import org.springframework.web.server.ResponseStatusException
import java.util.UUID

class SyftReportsControllerTest {
    private val syftReportsService = mock(SyftReportsService::class.java)
    private val controller = SyftReportsController(syftReportsService)
    private val principal = SolidblocksAnsiblePrincipal(ServerId(UUID.randomUUID()), ServerName("web-1"))

    @Test
    fun `takes a cyclonedx report and attributes it to the calling server`() {
        controller.cycloneDx(principal, CYCLONE_DX)

        verify(syftReportsService).handle(
            principal.server,
            principal.serverName,
            Sbom.CycloneDx(SbomParser.parseCycloneDx(CYCLONE_DX)),
            // handed on as it arrived as well: what is stored is the document the machine wrote
            CYCLONE_DX,
        )
    }

    @Test
    fun `takes an spdx report and attributes it to the calling server`() {
        controller.spdx(principal, SPDX)

        verify(syftReportsService).handle(
            principal.server,
            principal.serverName,
            Sbom.Spdx(SbomParser.parseSpdx(SPDX)),
            SPDX,
        )
    }

    @Test
    fun `refuses a body that is not json`() {
        shouldThrow<ResponseStatusException> {
            controller.cycloneDx(principal, "not json")
        }.statusCode shouldBe HttpStatus.BAD_REQUEST

        shouldThrow<ResponseStatusException> {
            controller.spdx(principal, "not json")
        }.statusCode shouldBe HttpStatus.BAD_REQUEST

        verifyNoInteractions(syftReportsService)
    }

    /** A machine that posts the one format to the endpoint of the other is told, not accepted. */
    @Test
    fun `refuses a report in the format of the other endpoint`() {
        shouldThrow<ResponseStatusException> {
            controller.cycloneDx(principal, SPDX)
        }.statusCode shouldBe HttpStatus.BAD_REQUEST

        verifyNoInteractions(syftReportsService)
    }

    companion object {
        private val CYCLONE_DX =
            """
            {
              "bomFormat": "CycloneDX",
              "specVersion": "1.7",
              "version": 1,
              "components": [
                {"type": "library", "name": "bash", "version": "5.2.37-2"}
              ]
            }
            """.trimIndent()

        private val SPDX =
            """
            {
              "spdxVersion": "SPDX-2.3",
              "dataLicense": "CC0-1.0",
              "SPDXID": "SPDXRef-DOCUMENT",
              "name": "web-1",
              "documentNamespace": "https://anchore.com/syft/dir/web-1",
              "creationInfo": {
                "created": "2026-09-04T00:00:00Z",
                "creators": ["Tool: syft-1.51.1"]
              },
              "packages": [
                {
                  "SPDXID": "SPDXRef-Package-deb-bash",
                  "name": "bash",
                  "versionInfo": "5.2.37-2",
                  "downloadLocation": "NOASSERTION"
                }
              ]
            }
            """.trimIndent()
    }
}
