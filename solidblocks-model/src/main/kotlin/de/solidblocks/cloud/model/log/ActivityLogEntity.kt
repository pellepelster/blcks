package de.solidblocks.cloud.model.log

import de.solidblocks.cloud.model.entities.ActivityLogId
import de.solidblocks.cloud.model.entities.DeploymentId
import de.solidblocks.cloud.model.entities.DeploymentName
import de.solidblocks.cloud.model.entities.DeploymentResourceId
import de.solidblocks.cloud.model.entities.Entity
import de.solidblocks.cloud.model.entities.EnvironmentId
import de.solidblocks.cloud.model.entities.EnvironmentName
import de.solidblocks.cloud.model.entities.EnvironmentResourceId
import de.solidblocks.cloud.model.entities.NamedResourceEntityReference
import de.solidblocks.cloud.model.entities.ResourceGroupId
import de.solidblocks.cloud.model.entities.ResourceGroupName
import de.solidblocks.cloud.model.entities.ResourceGroupResourceId
import de.solidblocks.cloud.model.entities.ServerId
import de.solidblocks.cloud.model.entities.ServerName
import de.solidblocks.cloud.model.entities.ServerResourceId
import de.solidblocks.cloud.model.entities.ServiceId
import de.solidblocks.cloud.model.entities.ServiceName
import de.solidblocks.cloud.model.entities.ServiceResourceId
import de.solidblocks.cloud.model.entities.TenantId
import de.solidblocks.cloud.model.entities.TenantName
import de.solidblocks.cloud.model.entities.TenantResourceId
import de.solidblocks.cloud.model.entities.UserId
import java.time.Instant

data class ActivityLogEntity(
    override val id: ActivityLogId,
    val line: String,
    val severity: ActivityLogSeverity,
    val timestamp: Instant,
    val tenant: NamedResourceEntityReference<TenantId, TenantResourceId, TenantName>?,
    val resourceGroup: NamedResourceEntityReference<ResourceGroupId, ResourceGroupResourceId, ResourceGroupName>?,
    val environment: NamedResourceEntityReference<EnvironmentId, EnvironmentResourceId, EnvironmentName>?,
    val service: NamedResourceEntityReference<ServiceId, ServiceResourceId, ServiceName>?,
    val deployment: NamedResourceEntityReference<DeploymentId, DeploymentResourceId, DeploymentName>?,
    val server: NamedResourceEntityReference<ServerId, ServerResourceId, ServerName>?,
    val actor: UserId?,
) : Entity<ActivityLogId>
