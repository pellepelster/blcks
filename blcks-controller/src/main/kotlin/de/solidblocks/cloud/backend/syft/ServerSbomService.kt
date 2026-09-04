package de.solidblocks.cloud.backend.syft

import de.solidblocks.cloud.model.servers.BaseServerEntity
import de.solidblocks.cloud.model.syft.ServerSyftReportsRepository
import de.solidblocks.syft.SbomParseException
import de.solidblocks.syft.diff.SbomPackage
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.stereotype.Service
import java.time.Instant
import java.util.Locale

/**
 * One package a machine reported, with the machine and the scan it was read from.
 *
 * The scan is carried per row rather than per page because a page can hold the packages of several
 * machines, and each of them was scanned at its own moment.
 */
data class SbomPackageEntry(
    val server: BaseServerEntity,
    /** When the scan this package was read from was made, as the document itself says. */
    val reportCreated: Instant,
    val sbomPackage: SbomPackage,
)

/**
 * A window into the packages, and how many there are in total, so a reader can page through them.
 */
data class SbomPackagePage(
    val entries: List<SbomPackageEntry>,
    /** How many packages match, not how many are in this window. */
    val total: Int,
    /** The 0-based page this window is. */
    val page: Int,
    /** How many entries a page holds, after [ServerSbomService.MAX_PAGE_SIZE] was applied. */
    val pageSize: Int,
)

/**
 * The packages the machines have installed, read out of the SBOMs they report.
 *
 * Only the newest report of each machine is read. An older report says what a machine had
 * installed at some point in the past, which is what a diff between two of them is for; a reader
 * asking what is installed wants what is installed now.
 *
 * The search and the paging happen here rather than in the database: a report is stored as the
 * whole document the machine wrote (see `ServerSyftReportsRepository`), so there is no package row
 * to select from. The parsing that this costs is paid once per report, by [SbomSnapshotCache].
 */
@Service
class ServerSbomService(
    private val serverSyftReportsRepository: ServerSyftReportsRepository,
    private val snapshots: SbomSnapshotCache,
) {
    private val logger = KotlinLogging.logger {}

    /**
     * The packages of [servers], newest report of each, as one list a reader pages through.
     *
     * [search] keeps the packages whose name, version or package URL contain it, ignoring case
     * and surrounding whitespace. Blank or absent, everything is kept. Only those three fields
     * are matched: they are what names a package, and a reader looking for `openssl` does not
     * want every package whose description happens to mention it.
     *
     * [page] is 0-based and [pageSize] is held to [MAX_PAGE_SIZE]. A page past the end is empty
     * rather than an error - a reader whose search narrowed the list under the page they stood on
     * is told there is nothing there, not refused.
     *
     * The order is by package name, then version, then the name of the machine, so a package that
     * two machines have reads as two rows next to each other, and so the same page holds the same
     * rows when it is asked for twice.
     */
    fun packages(
        servers: List<BaseServerEntity>,
        search: String? = null,
        page: Int = DEFAULT_PAGE,
        pageSize: Int = MAX_PAGE_SIZE,
    ): SbomPackagePage {
        val resolvedPageSize = pageSize.coerceIn(1, MAX_PAGE_SIZE)
        val resolvedPage = page.coerceAtLeast(0)
        val needle = search?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }

        val matching =
            servers
                .flatMap { entries(it) }
                .filter { needle == null || it.sbomPackage.matches(needle) }
                .sortedWith(ORDER)

        return SbomPackagePage(
            entries = matching.drop(resolvedPage * resolvedPageSize).take(resolvedPageSize),
            total = matching.size,
            page = resolvedPage,
            pageSize = resolvedPageSize,
        )
    }

    /**
     * What [server] last reported, or nothing where it never reported or where what it reported
     * does not parse.
     *
     * A document that does not parse is logged and left out rather than raised: it was parsed once
     * before it was stored, so a row that no longer parses is a fault of this controller and not
     * of the request, and one such row must not take the list away from every other machine.
     */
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

    /** [needle] is already trimmed and lower case; see [packages]. */
    private fun SbomPackage.matches(needle: String) =
        name.contains(needle, ignoreCase = true) ||
            version?.contains(needle, ignoreCase = true) == true ||
            purl?.value?.contains(needle, ignoreCase = true) == true

    companion object {
        const val DEFAULT_PAGE = 0

        /**
         * The largest page anybody gets, and what a caller that names no size is given.
         *
         * A page is rendered as a table a reader scrolls, and every entry of it was read out of a
         * parsed document held in memory, so the cap is what keeps one request from asking for a
         * machine's whole package list.
         */
        const val MAX_PAGE_SIZE = 25

        private val ORDER =
            compareBy<SbomPackageEntry, String>(String.CASE_INSENSITIVE_ORDER) { it.sbomPackage.name }
                .thenBy { it.sbomPackage.version ?: "" }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.server.name.name }
    }
}
