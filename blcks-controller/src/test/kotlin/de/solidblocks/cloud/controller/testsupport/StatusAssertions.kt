package de.solidblocks.cloud.controller.testsupport

import de.solidblocks.base.entities.Entity
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.backend.health.EntityHealthService
import de.solidblocks.cloud.backend.status.EntityStatusService
import de.solidblocks.cloud.model.status.EntityStatusValue
import de.solidblocks.cloud.model.status.HasEntityStatus

fun <E, S> seedOkStatus(
    entityStatusService: EntityStatusService,
    entityHealthService: EntityHealthService,
    entity: E,
    status: S,
) where E : Entity<*>, E : HasEntityStatus<S>, S : Enum<S>, S : EntityStatusValue {
    entityStatusService.updateStatus(entity, status)
    entityHealthService.updateStatus(entity.id, HealthStatus.healthy)
}
