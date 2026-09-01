package de.solidblocks.cloud.model.takeouts

import de.solidblocks.base.entities.NamedResourceEntity
import de.solidblocks.base.entities.TakeoutId
import de.solidblocks.base.entities.TakeoutName
import de.solidblocks.base.entities.TakeoutResourceId
import de.solidblocks.cloud.model.references.DeploymentEntityReference
import de.solidblocks.cloud.model.references.EnvironmentEntityReference
import de.solidblocks.cloud.model.references.ServiceEntityReference
import de.solidblocks.cloud.model.status.HasEntityStatus
import de.solidblocks.cloud.model.status.StatusEntity
import java.time.Instant

/**
 * A request to export everything a deployment's service holds, and the state of that
 * export. The archive itself lives in the blob store at an address derived from the
 * takeout (see the backend `TakeoutService`); [sha256] and [finished] say it is in place.
 *
 * Carries the [service] because that is what selects the manager doing the export and
 * the tenant the archive is filed under - a takeout of a superseded deployment therefore
 * exports the service's data as it is now, not as it was at that deployment.
 *
 * Carries the [environment] because a service runs in more than one at once, and each of
 * those holds its own data: the environment is what tells two takeouts of the same service
 * apart, so a list across all of a service's deployments can name where each came from.
 */
data class TakeoutEntity(
    override val id: TakeoutId,
    override val resourceId: TakeoutResourceId,
    val deployment: DeploymentEntityReference,
    val service: ServiceEntityReference,
    /** The environment the exported deployment runs in; the archive holds that one's data. */
    val environment: EnvironmentEntityReference,
    val status: StatusEntity<TakeoutStatus>,
    val sizeBytes: Long?,
    /** Hex sha256 of the archive, for verifying a download; set when the archive is in place. */
    val sha256: String?,
    val error: String?,
    val created: Instant,
    val started: Instant?,
    val finished: Instant?,
    val updated: Instant?,
) : NamedResourceEntity<TakeoutId, TakeoutResourceId, TakeoutName>,
    HasEntityStatus<TakeoutStatus> {
    override val statusType get() = TakeoutStatus::class

    override fun logText() = "takeout '${name.name}'"

    override val name get() = TakeoutName(service.name.name)

    val tenant get() = service.resourceGroup.tenant

    /** Whether this takeout still occupies its deployment's single takeout slot. */
    val isPending get() = status.status in TakeoutStatus.PENDING
}
