package de.solidblocks.cloud.model.services

import de.solidblocks.base.entities.NamedResourceEntity
import de.solidblocks.base.entities.NamedResourceEntityReference
import de.solidblocks.base.entities.ResourceGroupId
import de.solidblocks.base.entities.ResourceGroupName
import de.solidblocks.base.entities.ResourceGroupResourceId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.base.entities.ServiceName
import de.solidblocks.base.entities.ServiceResourceId
import de.solidblocks.cloud.model.db.tables.references.RESOURCE_GROUPS
import de.solidblocks.cloud.model.db.tables.references.SERVICES
import de.solidblocks.cloud.model.resourcegroups.ResourceGroupEntityReference
import de.solidblocks.cloud.model.status.EntityHealthRepository
import de.solidblocks.cloud.model.status.EntityStatusRepository
import de.solidblocks.cloud.model.status.HasEntityStatus
import de.solidblocks.cloud.model.status.HealthEntity
import de.solidblocks.cloud.model.status.StatusEntity
import de.solidblocks.cloud.model.tenants.toTenantEntityReference
import java.time.Instant

data class ServiceEntity(
    override val id: ServiceId,
    override val name: ServiceName,
    override val resourceId: ServiceResourceId,
    val health: HealthEntity,
    val status: StatusEntity<ServiceStatus>,
    val type: String,
    /** The newest configuration version; a service is born at 0, and each saved update bumps it. */
    val version: Int,
    val created: Instant,
    val updated: Instant?,
    val resourceGroup: ResourceGroupEntityReference,
) : NamedResourceEntity<ServiceId, ServiceResourceId, ServiceName>,
    HasEntityStatus<ServiceStatus> {
    override val statusType get() = ServiceStatus::class
}

class ServiceEntityReference(
    id: ServiceId,
    resourceId: ServiceResourceId,
    name: ServiceName,
    val type: String,
    val resourceGroup: ResourceGroupEntityReference,
) : NamedResourceEntityReference<ServiceId, ServiceResourceId, ServiceName>(id, resourceId, name),
    HasEntityStatus<ServiceStatus> {
    override val statusType get() = ServiceStatus::class
}

fun org.jooq.Record.toServiceEntity(
    entityHealthRepository: EntityHealthRepository,
    entityStatusRepository: EntityStatusRepository,
) = ServiceEntity(
    id = ServiceId(this.get(SERVICES.ID)!!),
    resourceId = ServiceResourceId(this.get(SERVICES.RESOURCE_ID)!!),
    name = ServiceName(this.get(SERVICES.NAME)!!),
    health = entityHealthRepository.toHealthOrDefault(this, this.get(SERVICES.ID)!!),
    status = entityStatusRepository.toStatusOrDefault(this, this.get(SERVICES.ID)!!, ServiceStatus.unknown),
    type = this.get(SERVICES.TYPE)!!,
    version = this.get(SERVICES.VERSION)!!,
    created = this.get(SERVICES.CREATED)!!.toInstant(),
    updated = this.get(SERVICES.UPDATED)?.toInstant(),
    resourceGroup =
        ResourceGroupEntityReference(
            ResourceGroupId(this.get(RESOURCE_GROUPS.ID)!!),
            ResourceGroupResourceId(this.get(RESOURCE_GROUPS.RESOURCE_ID)!!),
            ResourceGroupName(this.get(RESOURCE_GROUPS.NAME)!!),
            this.toTenantEntityReference(),
        ),
)
