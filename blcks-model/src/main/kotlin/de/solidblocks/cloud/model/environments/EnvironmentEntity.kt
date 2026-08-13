package de.solidblocks.cloud.model.environments

import de.solidblocks.cloud.model.entities.EnvironmentId
import de.solidblocks.cloud.model.entities.EnvironmentName
import de.solidblocks.cloud.model.entities.EnvironmentResourceId
import de.solidblocks.cloud.model.entities.NamedResourceEntity
import de.solidblocks.cloud.model.entities.NamedResourceEntityReference
import de.solidblocks.cloud.model.status.HasEntityStatus
import de.solidblocks.cloud.model.status.HealthEntity
import de.solidblocks.cloud.model.status.StatusEntity
import de.solidblocks.cloud.model.tenants.TenantEntityReference
import java.time.Instant

data class EnvironmentEntity(
    override val id: EnvironmentId,
    override val name: EnvironmentName,
    override val resourceId: EnvironmentResourceId,
    val health: HealthEntity,
    val status: StatusEntity<EnvironmentStatus>,
    val tenant: TenantEntityReference,
    val publicDefault: Boolean,
    val created: Instant,
) : NamedResourceEntity<EnvironmentId, EnvironmentResourceId, EnvironmentName>,
    HasEntityStatus<EnvironmentStatus> {
    override val statusType get() = EnvironmentStatus::class

    fun toReference() = EnvironmentEntityReference(this.id, this.resourceId, this.name, this.tenant)
}

class EnvironmentEntityReference(
    id: EnvironmentId,
    resourceId: EnvironmentResourceId,
    name: EnvironmentName,
    val tenant: TenantEntityReference,
) : NamedResourceEntityReference<EnvironmentId, EnvironmentResourceId, EnvironmentName>(id, resourceId, name)
