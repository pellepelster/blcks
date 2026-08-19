package de.solidblocks.cloud.model.log

import de.solidblocks.base.entities.ActivityLogId
import de.solidblocks.base.entities.DeploymentId
import de.solidblocks.base.entities.DeploymentName
import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.base.entities.Entity
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.EnvironmentName
import de.solidblocks.base.entities.EnvironmentResourceId
import de.solidblocks.base.entities.NamedResourceEntityReference
import de.solidblocks.base.entities.ResourceGroupId
import de.solidblocks.base.entities.ResourceGroupName
import de.solidblocks.base.entities.ResourceGroupResourceId
import de.solidblocks.base.entities.ServerId
import de.solidblocks.base.entities.ServerName
import de.solidblocks.base.entities.ServerResourceId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.base.entities.ServiceName
import de.solidblocks.base.entities.ServiceResourceId
import de.solidblocks.base.entities.TenantId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.base.entities.TenantResourceId
import de.solidblocks.base.entities.UserId
import java.time.Instant

data class ActivityLogEntity(
    override val id: ActivityLogId,
    val line: String,
    val severity: ActivityLogSeverity,
    val timestamp: Instant,
    /** The entry this one hangs under; null for a root entry. */
    val parent: ActivityLogId?,
    val tenant: NamedResourceEntityReference<TenantId, TenantResourceId, TenantName>?,
    val resourceGroup: NamedResourceEntityReference<ResourceGroupId, ResourceGroupResourceId, ResourceGroupName>?,
    val environment: NamedResourceEntityReference<EnvironmentId, EnvironmentResourceId, EnvironmentName>?,
    val service: NamedResourceEntityReference<ServiceId, ServiceResourceId, ServiceName>?,
    val deployment: NamedResourceEntityReference<DeploymentId, DeploymentResourceId, DeploymentName>?,
    val server: NamedResourceEntityReference<ServerId, ServerResourceId, ServerName>?,
    val actor: UserId?,
) : Entity<ActivityLogId>
