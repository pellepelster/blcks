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

@Service
class SyftReportsService(
    private val serverSyftReportsRepository: ServerSyftReportsRepository,
) {
    private val logger = KotlinLogging.logger {}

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

        logger.info {
            "syft ${stored.type.wireName} report ${stored.id} for server '${serverName.name}' " +
                "(${server.uuid}): ${sbom.packageCount} packages"
        }

        return stored
    }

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
