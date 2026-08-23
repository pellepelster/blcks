package de.solidblocks.cloud.model.environments

import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.EnvironmentName
import de.solidblocks.base.entities.EnvironmentResourceId
import de.solidblocks.base.entities.NamedResourceEntity
import de.solidblocks.cloud.model.references.EnvironmentEntityReference
import de.solidblocks.cloud.model.references.TenantEntityReference
import de.solidblocks.cloud.model.status.HasEntityStatus
import de.solidblocks.cloud.model.status.HealthEntity
import de.solidblocks.cloud.model.status.StatusEntity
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

    override fun logText() = "environment '${name.name}'"

    fun toReference() = EnvironmentEntityReference(this.id, this.resourceId, this.name, this.tenant)
}
