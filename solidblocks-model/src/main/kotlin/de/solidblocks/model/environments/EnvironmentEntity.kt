package de.solidblocks.model.environments

import de.solidblocks.model.deployments.DeploymentEntity
import de.solidblocks.model.entities.EnvironmentId
import de.solidblocks.model.entities.EnvironmentName
import de.solidblocks.model.entities.EnvironmentResourceId
import de.solidblocks.model.entities.NamedResourceEntity
import de.solidblocks.model.entities.NamedResourceEntityBreadcrumb
import de.solidblocks.model.status.HealthEntity
import de.solidblocks.model.tenants.TenantEntity
import de.solidblocks.model.tenants.TenantEntityBreadcrumb
import de.solidblocks.model.tenants.toTenantBreadcrumb
import java.time.Instant

data class EnvironmentEntity(
    override val id: EnvironmentId,
    override val name: EnvironmentName,
    override val resourceId: EnvironmentResourceId,
    val health: HealthEntity,
    val cidrBlock: String,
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
