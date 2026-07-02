package de.solidblocks.cloud.model.services

import de.solidblocks.cloud.model.db.tables.references.RESOURCE_GROUPS
import de.solidblocks.cloud.model.db.tables.references.SERVICES
import de.solidblocks.cloud.model.db.tables.references.TENANTS
import de.solidblocks.cloud.model.entities.Entity
import de.solidblocks.cloud.model.entities.NamedResourceEntity
import de.solidblocks.cloud.model.entities.NamedResourceEntityReference
import de.solidblocks.cloud.model.entities.ResourceGroupId
import de.solidblocks.cloud.model.entities.ResourceGroupName
import de.solidblocks.cloud.model.entities.ResourceGroupResourceId
import de.solidblocks.cloud.model.entities.ServiceId
import de.solidblocks.cloud.model.entities.ServiceName
import de.solidblocks.cloud.model.entities.ServiceResourceId
import de.solidblocks.cloud.model.entities.TenantId
import de.solidblocks.cloud.model.entities.TenantName
import de.solidblocks.cloud.model.entities.TenantResourceId
import de.solidblocks.cloud.model.resourcegroups.ResourceGroupEntityReference
import de.solidblocks.cloud.model.status.EntityHealthRepository
import de.solidblocks.cloud.model.status.EntityStatusRepository
import de.solidblocks.cloud.model.status.HealthEntity
import de.solidblocks.cloud.model.status.StatusEntity
import de.solidblocks.cloud.model.tenants.TenantEntityReference

data class ServiceEntity(
    override val id: ServiceId,
    override val name: ServiceName,
    override val resourceId: ServiceResourceId,
    val health: HealthEntity,
    val status: StatusEntity,
    val type: String,
    val resourceGroup: ResourceGroupEntityReference,
    val links: List<ServiceLinkEntity> = emptyList(),
) : NamedResourceEntity<ServiceId, ServiceResourceId, ServiceName>

class ServiceEntityReference(
    id: ServiceId,
    resourceId: ServiceResourceId,
    name: ServiceName,
    val type: String,
    val resourceGroup: ResourceGroupEntityReference,
) : NamedResourceEntityReference<ServiceId, ServiceResourceId, ServiceName>(id, resourceId, name)

fun org.jooq.Record.toServiceEntity(
    entityHealthRepository: EntityHealthRepository,
    entityStatusRepository: EntityStatusRepository,
) = ServiceEntity(
    id = ServiceId(this.get(SERVICES.ID)!!),
    resourceId = ServiceResourceId(this.get(SERVICES.RESOURCE_ID)!!),
    name = ServiceName(this.get(SERVICES.NAME)!!),
    health = entityHealthRepository.toHealthOrDefault(this, this.get(SERVICES.ID)!!),
    status = entityStatusRepository.toStatusOrDefault(this, this.get(SERVICES.ID)!!),
    type = this.get(SERVICES.TYPE)!!,
    resourceGroup =
        ResourceGroupEntityReference(
            ResourceGroupId(this.get(RESOURCE_GROUPS.ID)!!),
            ResourceGroupResourceId(this.get(RESOURCE_GROUPS.RESOURCE_ID)!!),
            ResourceGroupName(this.get(RESOURCE_GROUPS.NAME)!!),
            TenantEntityReference(
                TenantId(this.get(TENANTS.ID)!!),
                TenantResourceId(this.get(TENANTS.RESOURCE_ID)!!),
                TenantName(this.get(TENANTS.NAME)!!),
            ),
        ),
)

/** A producer variable a consumer imports through a link; [alias] renames it, null keeps [name]. */
data class ServiceLinkVariable(
    val name: String,
    val alias: String? = null,
) {
    val effectiveName: String get() = alias ?: name
}

/** Write-side descriptor of a single link: its [target] and the producer variables the consumer imports. */
data class ServiceLink(
    val target: ServiceId,
    val variables: List<ServiceLinkVariable> = emptyList(),
)

data class ServiceLinkEntity(
    override val id: ServiceId,
    val name: ServiceName,
    val resourceId: ServiceResourceId,
    val type: String,
    val variables: List<ServiceLinkVariable> = emptyList(),
) : Entity<ServiceId>

fun org.jooq.Record.toServiceLink() =
    ServiceLinkEntity(
        id = ServiceId(this.get(SERVICES.ID)!!),
        name = ServiceName(this.get(SERVICES.NAME)!!),
        resourceId = ServiceResourceId(this.get(SERVICES.RESOURCE_ID)!!),
        type = this.get(SERVICES.TYPE)!!,
    )
