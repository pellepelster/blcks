package de.solidblocks.cloud.backend.syft

import de.solidblocks.cloud.backend.cache.CacheConfiguration
import de.solidblocks.cloud.model.syft.ServerSyftReportEntity
import de.solidblocks.syft.SbomParser
import de.solidblocks.syft.diff.SbomSnapshot
import org.springframework.cache.annotation.Cacheable
import org.springframework.stereotype.Component

/**
 * The packages of a stored report, read out of the document once.
 *
 * A report is a whole SBOM document and holds every package of a machine, which makes it large -
 * megabytes for a full workstation scan. A reader who types in the search box asks for a page per
 * keystroke, and each of those reads would otherwise parse the document again.
 *
 * A row is immutable once written, so the report id is the whole key: an entry can only ever be
 * evicted, never wrong. The cache's size and lifetime are stated in [CacheConfiguration].
 *
 * Its own bean rather than a method of [ServerSbomService], because Spring's cache runs in a proxy
 * and a call a bean makes to itself does not go through one.
 */
@Component
class SbomSnapshotCache {
    /**
     * The normalized packages of [report].
     *
     * Either format gives the same packages, so nothing here needs to know which format the
     * document has. Which of a scan's two documents is read is decided where the report is picked
     * (see `ServerSyftReportsRepository.latest`), because the two do not describe those packages
     * equally well.
     *
     * @throws de.solidblocks.syft.SbomParseException where the stored document does not parse.
     */
    @Cacheable(CacheConfiguration.SBOM_SNAPSHOTS, key = "#report.id")
    fun snapshot(report: ServerSyftReportEntity): SbomSnapshot = SbomSnapshot.of(SbomParser.parse(report.report))
}
