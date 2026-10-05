package de.solidblocks.cloud.backend.syft

import de.solidblocks.cloud.backend.model.Paging
import de.solidblocks.cloud.model.Page
import de.solidblocks.cloud.model.servers.BaseServerEntity
import de.solidblocks.cloud.model.syft.ServerSyftReportsRepository
import de.solidblocks.syft.SbomParseException
import de.solidblocks.syft.diff.SbomPackage
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.stereotype.Service
import java.time.Instant
import java.util.Locale

data class SbomPackageEntry(
    val server: BaseServerEntity,
    val reportCreated: Instant,
    val sbomPackage: SbomPackage,
)

@Service
class ServerSbomService(
    private val serverSyftReportsRepository: ServerSyftReportsRepository,
    private val snapshots: SbomSnapshotCache,
) {
    private val logger = KotlinLogging.logger {}

    fun packages(
        servers: List<BaseServerEntity>,
        search: String? = null,
        page: Int = DEFAULT_PAGE,
        pageSize: Int = MAX_PAGE_SIZE,
    ): Page<SbomPackageEntry> {
        val resolvedPageSize = pageSize.coerceIn(1, MAX_PAGE_SIZE)
        val resolvedPage = page.coerceAtLeast(0)
        val needle = search?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }

        val matching =
            servers
                .flatMap { entries(it) }
                .filter { needle == null || it.sbomPackage.matches(needle) }
                .sortedWith(ORDER)

        return Page.of(matching, resolvedPage, resolvedPageSize)
    }

    private fun entries(server: BaseServerEntity): List<SbomPackageEntry> {
        val report = serverSyftReportsRepository.latest(server.id) ?: return emptyList()

        val snapshot =
            try {
                snapshots.snapshot(report)
            } catch (e: SbomParseException) {
                logger.warn(e) { "stored syft report ${report.id} of server ${server.id.uuid} does not parse" }
                return emptyList()
            }

        return snapshot.packages.map { SbomPackageEntry(server, report.reportCreated, it) }
    }

    private fun SbomPackage.matches(needle: String) =
        name.contains(needle, ignoreCase = true) ||
            version?.contains(needle, ignoreCase = true) == true ||
            purl?.value?.contains(needle, ignoreCase = true) == true

    companion object {
        const val DEFAULT_PAGE = Paging.DEFAULT_PAGE

        const val MAX_PAGE_SIZE = 25

        private val ORDER =
            compareBy<SbomPackageEntry, String>(String.CASE_INSENSITIVE_ORDER) { it.sbomPackage.name }
                .thenBy { it.sbomPackage.version ?: "" }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.server.name.name }
    }
}
