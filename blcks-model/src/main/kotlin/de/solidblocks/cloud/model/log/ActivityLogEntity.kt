package de.solidblocks.cloud.model.log

import de.solidblocks.base.entities.ActivityLogId
import de.solidblocks.base.entities.Entity
import de.solidblocks.base.entities.UserId
import de.solidblocks.cloud.model.references.DeploymentEntityReference
import de.solidblocks.cloud.model.references.DomainEntityReference
import de.solidblocks.cloud.model.references.EnvironmentEntityReference
import de.solidblocks.cloud.model.references.ResourceGroupEntityReference
import de.solidblocks.cloud.model.references.ServerEntityReference
import de.solidblocks.cloud.model.references.ServiceEntityReference
import de.solidblocks.cloud.model.references.TenantEntityReference
import java.time.Instant

data class ActivityLogEntity(
    override val id: ActivityLogId,
    val line: String,
    val severity: ActivityLogSeverity,
    val timestamp: Instant,
    /** The entry this one hangs under; null for a root entry. */
    val parent: ActivityLogId?,
    val tenant: TenantEntityReference?,
    val resourceGroup: ResourceGroupEntityReference?,
    val environment: EnvironmentEntityReference?,
    val service: ServiceEntityReference?,
    val deployment: DeploymentEntityReference?,
    val server: ServerEntityReference?,
    val domain: DomainEntityReference?,
    val actor: UserId?,
) : Entity<ActivityLogId> {
    override fun logText() = "activity log (${id.uuid})"
}
