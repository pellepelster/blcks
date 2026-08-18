package de.solidblocks.cloud.model.takeouts

import de.solidblocks.cloud.model.entities.DeploymentId
import de.solidblocks.cloud.model.entities.DeploymentResourceId
import de.solidblocks.cloud.model.entities.Entity
import de.solidblocks.cloud.model.entities.ResourceEntityReference
import de.solidblocks.cloud.model.entities.TakeoutId
import de.solidblocks.cloud.model.entities.TakeoutResourceId
import de.solidblocks.cloud.model.services.ServiceEntityReference
import de.solidblocks.cloud.model.status.HasEntityStatus
import java.time.Instant

/**
 * A request to export everything a deployment's service holds, and the state of that
 * export. The archive itself lives on disk; [path] locates it relative to the storage
 * root and is only set once the file is in place.
 *
 * Carries the [service] because that is what selects the manager doing the export and
 * the tenant the archive is filed under - a takeout of a superseded deployment therefore
 * exports the service's data as it is now, not as it was at that deployment.
 */
data class TakeoutEntity(
    override val id: TakeoutId,
    val resourceId: TakeoutResourceId,
    val deployment: ResourceEntityReference<DeploymentId, DeploymentResourceId>,
    val service: ServiceEntityReference,
    val status: TakeoutStatus,
    val path: String?,
    val sizeBytes: Long?,
    /** Hex sha256 of the archive, for verifying a download; set together with [path]. */
    val sha256: String?,
    val error: String?,
    val created: Instant,
    val started: Instant?,
    val finished: Instant?,
    val updated: Instant?,
) : Entity<TakeoutId>,
    HasEntityStatus<TakeoutStatus> {
    override val statusType get() = TakeoutStatus::class

    val tenant get() = service.resourceGroup.tenant

    /** Whether this takeout still occupies its deployment's single takeout slot. */
    val isPending get() = status in TakeoutStatus.PENDING
}
