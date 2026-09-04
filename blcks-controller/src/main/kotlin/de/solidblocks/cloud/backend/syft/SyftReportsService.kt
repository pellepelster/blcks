package de.solidblocks.cloud.backend.syft

import de.solidblocks.base.entities.ServerId
import de.solidblocks.base.entities.ServerName
import de.solidblocks.cloud.model.syft.ServerSyftReportEntity
import de.solidblocks.cloud.model.syft.ServerSyftReportsRepository
import de.solidblocks.cloud.model.syft.SyftReportType
import de.solidblocks.syft.Sbom
import de.solidblocks.syft.SbomFormat
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.stereotype.Service
import java.time.Instant

/**
 * Takes the SBOM a machine reports of what it has installed and keeps it against the server that
 * made it.
 *
 * The server is the one the api secret of the request resolved to: a machine reports its own SBOM
 * and no other, so nothing in the body says which server it belongs to and nothing in the body
 * could change it.
 */
@Service
class SyftReportsService(
    private val serverSyftReportsRepository: ServerSyftReportsRepository,
) {
    private val logger = KotlinLogging.logger {}

    /**
     * Stores the [sbom] that [server] reported, as the machine wrote it in [document].
     *
     * What is stored is [document] itself, because a later diff between two reports needs what the
     * machine wrote. The parsed [sbom] gives the format, the moment of the scan and the count for
     * the log line.
     *
     * The row is timed by the document rather than by the clock here: a report that was made
     * before the machine could reach the controller still belongs at the moment it was scanned. A
     * CycloneDX BOM may carry no timestamp at all, and only then does the row fall back to now.
     */
    fun handle(
        server: ServerId,
        serverName: ServerName,
        sbom: Sbom,
        document: String,
    ): ServerSyftReportEntity {
        val stored =
            serverSyftReportsRepository.create(
                server,
                sbom.format.reportType,
                document,
                sbom.timestamp ?: Instant.now(),
            )

        // the document itself is not logged: it names every package of the machine, which makes it
        // long, and a log line is not where a reader looks for one
        logger.info {
            "syft ${stored.type.wireName} report ${stored.id} for server '${serverName.name}' " +
                "(${server.uuid}): ${sbom.packageCount} packages"
        }

        return stored
    }

    /** How many packages the document names, whichever format it has. */
    private val Sbom.packageCount: Int
        get() =
            when (this) {
                is Sbom.CycloneDx -> bom.allComponents.size
                is Sbom.Spdx -> document.packages.size
            }

    private val SbomFormat.reportType: SyftReportType
        get() =
            when (this) {
                SbomFormat.CYCLONE_DX -> SyftReportType.CYCLONEDX
                SbomFormat.SPDX -> SyftReportType.SPDX
            }
}
