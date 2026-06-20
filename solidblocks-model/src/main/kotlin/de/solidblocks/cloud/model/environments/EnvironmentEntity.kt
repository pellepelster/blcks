package de.solidblocks.cloud.model.environments

import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.entities.EnvironmentId
import de.solidblocks.cloud.model.entities.EnvironmentName
import de.solidblocks.cloud.model.entities.EnvironmentResourceId
import de.solidblocks.cloud.model.entities.NamedResourceEntity
import de.solidblocks.cloud.model.entities.NamedResourceEntityBreadcrumb
import de.solidblocks.cloud.model.status.HealthEntity
import de.solidblocks.cloud.model.tenants.TenantEntity
import de.solidblocks.cloud.model.tenants.TenantEntityBreadcrumb
import de.solidblocks.cloud.model.tenants.toTenantBreadcrumb
import java.time.Instant

data class EnvironmentEntity(
    override val id: EnvironmentId,
    override val name: EnvironmentName,
    override val resourceId: EnvironmentResourceId,
    val health: HealthEntity,
    val sshPrivateKey: String,
    val sshPublicKey: String,
    val tenant: TenantEntity,
    val publicDefault: Boolean,
    val activeDeployments: List<DeploymentEntity>,
    val created: Instant,
    val deleted: Instant?,
) : NamedResourceEntity<EnvironmentId, EnvironmentResourceId, EnvironmentName>

class EnvironmentEntityBreadcrumb(
    id: EnvironmentId,
    resourceId: EnvironmentResourceId,
    name: EnvironmentName,
    val publicDefault: Boolean,
    val tenant: TenantEntityBreadcrumb,
) : NamedResourceEntityBreadcrumb<EnvironmentId, EnvironmentResourceId, EnvironmentName>(id, resourceId, name)

fun EnvironmentEntity.toEnvironmentBreadcrumb() =
    EnvironmentEntityBreadcrumb(id, resourceId, name, publicDefault, tenant.toTenantBreadcrumb())
