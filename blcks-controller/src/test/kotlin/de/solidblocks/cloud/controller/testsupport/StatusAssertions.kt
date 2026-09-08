package de.solidblocks.cloud.controller.testsupport

import de.solidblocks.base.entities.Entity
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.backend.health.EntityHealthService
import de.solidblocks.cloud.backend.status.EntityStatusService
import de.solidblocks.cloud.model.status.EntityStatusValue
import de.solidblocks.cloud.model.status.HasEntityStatus

/**
 * Puts an entity into the state a controller reports as healthy and ok: a status row and a health
 * row, which is what the endpoints read. Without both, an entity reports `unknown` forever.
 */
fun <E, S> seedOkStatus(
    entityStatusService: EntityStatusService,
    entityHealthService: EntityHealthService,
    entity: E,
    status: S,
) where E : Entity<*>, E : HasEntityStatus<S>, S : Enum<S>, S : EntityStatusValue {
    entityStatusService.updateStatus(entity, status)
    entityHealthService.updateStatus(entity.id, HealthStatus.healthy)
}
