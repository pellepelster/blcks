package de.solidblocks.cloud.model.serviceenvironments

import de.solidblocks.base.entities.Entity
import de.solidblocks.base.entities.ServiceEnvironmentId
import de.solidblocks.base.entities.ServiceEnvironmentServerId
import de.solidblocks.cloud.model.references.ServerEntityReference
import java.time.Instant

data class ServiceEnvironmentServerEntity(
    override val id: ServiceEnvironmentServerId,
    val serviceEnvironment: ServiceEnvironmentId,
    val server: ServerEntityReference,
    val role: String,
    val index: Int,
    val serverDeleted: Instant?,
    val created: Instant,
    val updated: Instant?,
) : Entity<ServiceEnvironmentServerId> {
    val vacant: Boolean get() = serverDeleted != null

    override fun logText() = "server '${server.name.name}' as slot $role/$index"
}
