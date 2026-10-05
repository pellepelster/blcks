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

data class TakeoutEntity(
    override val id: TakeoutId,
    override val resourceId: TakeoutResourceId,
    val deployment: DeploymentEntityReference,
    val service: ServiceEntityReference,
    val environment: EnvironmentEntityReference,
    val status: StatusEntity<TakeoutStatus>,
    val sizeBytes: Long?,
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

    val isPending get() = status.status in TakeoutStatus.PENDING
}
