package de.solidblocks.cloud.backend.status

import de.solidblocks.cloud.model.entities.Entity
import de.solidblocks.cloud.model.entities.EntityId
import de.solidblocks.cloud.model.entities.StatusId
import de.solidblocks.cloud.model.status.EntityStatus
import de.solidblocks.cloud.model.status.EntityStatusRepository
import de.solidblocks.cloud.model.status.StatusEntity
import de.solidblocks.cloud.backend.utils.isOpenApiProfile
import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.annotation.PostConstruct
import org.springframework.core.env.Environment
import org.springframework.stereotype.Component
import java.time.Instant
import java.util.*

@Component
class EntityStatusService(
    val repository: EntityStatusRepository,
    private val environment: Environment,
) {

    private val logger = KotlinLogging.logger {}

    fun latest(entity: Entity<*>) = latest(entity.id)

    fun latest(id: EntityId) = latest(id.uuid)

    fun latest(id: UUID) = repository.latest(id)?.let {
        StatusEntity(
            StatusId(id), EntityStatus.unknown, Instant.now()
        )
    }


    fun updateStatus(id: EntityId, status: EntityStatus) = repository.updateStatus(id, status)

    fun updateStatus(entity: Entity<*>, status: EntityStatus) = repository.updateStatus(entity.id, status)

    @PostConstruct
    fun cleanupEphemeralData() {
        if (environment.isOpenApiProfile()) {
            return
        }

        logger.info { "cleaning up all status information" }
        repository.cleanupEphemeralData()
    }
}