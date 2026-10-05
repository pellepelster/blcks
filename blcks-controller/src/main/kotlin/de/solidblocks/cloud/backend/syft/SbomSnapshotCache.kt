package de.solidblocks.cloud.backend.syft

import de.solidblocks.cloud.backend.cache.CacheConfiguration
import de.solidblocks.cloud.model.syft.ServerSyftReportEntity
import de.solidblocks.syft.SbomParser
import de.solidblocks.syft.diff.SbomSnapshot
import org.springframework.cache.annotation.Cacheable
import org.springframework.stereotype.Component

@Component
class SbomSnapshotCache {
    @Cacheable(CacheConfiguration.SBOM_SNAPSHOTS, key = "#report.id")
    fun snapshot(report: ServerSyftReportEntity): SbomSnapshot = SbomSnapshot.of(SbomParser.parse(report.report))
}
