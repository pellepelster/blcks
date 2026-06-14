package de.solidblocks.model.services

import de.solidblocks.model.db.tables.references.SERVICES
import de.solidblocks.model.entities.NamedResourceEntity
import de.solidblocks.model.entities.ResourceGroupId
import de.solidblocks.model.entities.ServiceId
import de.solidblocks.model.entities.ServiceName
import de.solidblocks.model.entities.ServiceResourceId
import de.solidblocks.model.resourcegroups.ResourceGroupEntity
import de.solidblocks.model.resourcegroups.ResourceGroupsRepository
import de.solidblocks.model.resources.ResourcePermissions
import de.solidblocks.model.status.EntityHealthRepository
import de.solidblocks.model.status.HealthEntity

data class ServiceEntity(
    override val id: ServiceId,
    override val name: ServiceName,
    override val resourceId: ServiceResourceId,
    val health: HealthEntity,
    val type: String,
    val resourceGroup: ResourceGroupEntity,
) : NamedResourceEntity<ServiceId, ServiceResourceId, ServiceName>

fun org.jooq.Record.toServiceEntity(
    resourceGroupsRepository: ResourceGroupsRepository,
    entityHealthRepository: EntityHealthRepository,
    permissions: ResourcePermissions,
) = ServiceEntity(
    id = ServiceId(this.get(SERVICES.ID)!!),
    resourceId = ServiceResourceId(this.get(SERVICES.RESOURCE_ID)!!),
    name = ServiceName(this.get(SERVICES.NAME)!!),
    health = entityHealthRepository.latestWithDefault(this.get(SERVICES.ID)!!),
    type = this.get(SERVICES.TYPE)!!,
    resourceGroup =
        resourceGroupsRepository.get(
            ResourceGroupId(this.get(SERVICES.RESOURCE_GROUP)!!),
            permissions,
        ) ?: throw RuntimeException("no resource group found for service ${this.get(SERVICES.ID)}"),
)
