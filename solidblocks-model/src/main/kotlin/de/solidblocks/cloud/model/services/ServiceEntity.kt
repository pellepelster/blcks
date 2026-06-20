package de.solidblocks.cloud.model.services

import de.solidblocks.cloud.model.db.tables.references.SERVICES
import de.solidblocks.cloud.model.entities.NamedResourceEntity
import de.solidblocks.cloud.model.entities.ResourceGroupId
import de.solidblocks.cloud.model.entities.ServiceId
import de.solidblocks.cloud.model.entities.ServiceName
import de.solidblocks.cloud.model.entities.ServiceResourceId
import de.solidblocks.cloud.model.resourcegroups.ResourceGroupEntity
import de.solidblocks.cloud.model.resourcegroups.ResourceGroupsRepository
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.status.EntityHealthRepository
import de.solidblocks.cloud.model.status.HealthEntity

data class ServiceEntity(
    override val id: ServiceId,
    override val name: ServiceName,
    override val resourceId: ServiceResourceId,
    val health: HealthEntity,
    val type: String,
    val version: Int,
    val resourceGroup: ResourceGroupEntity,
    val links: List<ServiceEntityReference> = emptyList(),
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
    version = this.get(SERVICES.VERSION)!!,
    resourceGroup =
        resourceGroupsRepository.get(
            ResourceGroupId(this.get(SERVICES.RESOURCE_GROUP)!!),
            permissions,
        ) ?: throw RuntimeException("no resource group found for service ${this.get(SERVICES.ID)}"),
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

/**
 * Lightweight handle to a service, built straight from a `services` row. Used for the list of
 * services a service links to, so linked services are not deep-loaded (no health, resource group or
 * transitive links). [variables] are the producer variables this link imports.
 */
data class ServiceEntityReference(
    val id: ServiceId,
    val name: ServiceName,
    val resourceId: ServiceResourceId,
    val type: String,
    val variables: List<ServiceLinkVariable> = emptyList(),
)

fun org.jooq.Record.toServiceEntityReference() =
    ServiceEntityReference(
        id = ServiceId(this.get(SERVICES.ID)!!),
        name = ServiceName(this.get(SERVICES.NAME)!!),
        resourceId = ServiceResourceId(this.get(SERVICES.RESOURCE_ID)!!),
        type = this.get(SERVICES.TYPE)!!,
    )
