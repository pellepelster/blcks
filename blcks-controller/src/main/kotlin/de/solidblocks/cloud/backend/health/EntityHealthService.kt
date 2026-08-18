package de.solidblocks.cloud.backend.health

import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.model.entities.Entity
import de.solidblocks.cloud.model.entities.EntityId
import de.solidblocks.cloud.model.status.EntityHealthRepository
import org.springframework.stereotype.Component
import java.util.UUID

/**
 * The one service touching [EntityHealthRepository] for every entity type - like the status
 * it stores, health is the entity-agnostic concern, so the CLAUDE.md rule that a service owns
 * exactly one entity's repository does not apply.
 *
 * Unlike status, health rows survive a restart: nothing wipes them on boot.
 */
@Component
class EntityHealthService(
    val repository: EntityHealthRepository,
) {
    fun latest(id: EntityId) = latest(id.uuid)

    fun latest(entity: Entity<*>) = latest(entity.id)

    fun latest(id: UUID) = repository.latest(id)

    fun updateStatus(
        id: EntityId,
        status: HealthStatus,
    ) = repository.updateStatus(id, status)

    fun updateStatus(
        entity: Entity<*>,
        health: HealthStatus,
    ) = updateStatus(entity.id, health)
}
