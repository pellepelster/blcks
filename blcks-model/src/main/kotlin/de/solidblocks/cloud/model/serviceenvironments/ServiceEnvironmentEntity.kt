package de.solidblocks.cloud.model.serviceenvironments

import de.solidblocks.base.entities.ResourceEntity
import de.solidblocks.base.entities.ServiceEnvironmentId
import de.solidblocks.base.entities.ServiceEnvironmentResourceId
import de.solidblocks.cloud.model.references.EnvironmentEntityReference
import de.solidblocks.cloud.model.references.ServerEntityReference
import de.solidblocks.cloud.model.references.ServiceEntityReference
import java.time.Instant

data class ServiceEnvironmentEntity(
    override val id: ServiceEnvironmentId,
    override val resourceId: ServiceEnvironmentResourceId,
    val service: ServiceEntityReference,
    val environment: EnvironmentEntityReference,
    val servers: List<ServiceEnvironmentServerEntity>,
    val created: Instant,
    val updated: Instant?,
) : ResourceEntity<ServiceEnvironmentId, ServiceEnvironmentResourceId> {
    val server: ServerEntityReference? get() = servers.firstOrNull { !it.vacant }?.server

    override fun logText() = "service '${service.name.name}' in environment '${environment.name.name}'"
}
