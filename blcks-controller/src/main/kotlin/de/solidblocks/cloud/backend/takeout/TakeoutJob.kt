package de.solidblocks.cloud.backend.takeout

import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.backend.jobs.BaseEntityStatusJob
import de.solidblocks.cloud.backend.service.ServiceManagerRegistry
import de.solidblocks.cloud.model.entities.TakeoutId
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.status.EntityStatus
import de.solidblocks.cloud.model.takeouts.TakeoutEntity
import de.solidblocks.cloud.model.takeouts.TakeoutsRepository
import org.quartz.JobDataMap
import org.springframework.context.ApplicationContext
import org.springframework.stereotype.Component
import java.nio.file.Path
import java.util.UUID

/**
 * Runs one takeout: asks the service's manager to write the archive, then records where
 * it landed.
 *
 * A status job rather than a sweeper, so the platform's own machinery carries the
 * outcome — [de.solidblocks.cloud.backend.status.EntityStatusService] writes the
 * activity log entry when the status changes, and the job stops once the takeout is no
 * longer pending.
 */
@Component
class TakeoutJob(
    applicationContext: ApplicationContext,
    private val takeouts: TakeoutsRepository,
    private val deploymentService: DeploymentService,
    private val serviceManagerRegistry: ServiceManagerRegistry,
    private val storage: TakeoutStorageManager,
) : BaseEntityStatusJob<TakeoutEntity, TakeoutId>(
        applicationContext,
        takeouts,
        TakeoutJob::class,
        // a takeout is exported once; ok and error are terminal
        setOf(EntityStatus.unknown, EntityStatus.pending),
    ) {
    override fun entityStatus(
        entity: TakeoutEntity,
        jobData: JobDataMap,
    ): EntityStatus {
        // claim it: the row only leaves `created` once, so a second runner finds nothing
        // to do even if it got past the lock
        if (!takeouts.markRunning(entity.id)) {
            logger.info { "takeout ${entity.resourceId.id} is no longer waiting to run" }
            return EntityStatus.ok
        }

        val deployment =
            deploymentService.get(entity.deployment.id, adminPermissions())
                ?: return fail(entity, null, "deployment ${entity.deployment.id.uuid} no longer exists")

        val manager =
            serviceManagerRegistry.byType(deployment.service.type)
                ?: return fail(entity, null, "no manager for service type '${deployment.service.type}'")

        var work: Path? = null
        return try {
            work = storage.prepare(entity.tenant.resourceId, entity.id)
            manager.createTakeout(deployment, work, adminPermissions())

            val path = storage.publish(work, entity.tenant.resourceId, entity.id)
            takeouts.markFinished(entity.id, path, storage.size(path), storage.sha256(path))
            logger.info { "takeout ${entity.resourceId.id} finished (${storage.size(path)} bytes)" }
            EntityStatus.ok
        } catch (e: Exception) {
            fail(entity, work, e.message ?: e::class.java.simpleName)
        }
    }

    private fun fail(
        entity: TakeoutEntity,
        work: Path?,
        reason: String,
    ): EntityStatus {
        storage.deleteQuietly(work)
        takeouts.markFailed(entity.id, reason)
        logger.error { "takeout ${entity.resourceId.id} failed: $reason" }
        return EntityStatus.error
    }

    /**
     * Exporting a service that is broken or still settling would archive a half-state, so
     * the job waits for it. Note this gates on the service's condition — what keeps two
     * exports of one service from running at once is [lockName].
     */
    override fun parentEntity(entity: TakeoutEntity) = entity.service

    /** Per service, not per takeout: one export of a service's data at a time. */
    override fun lockName(entity: TakeoutEntity) = "takeout-${entity.service.id.uuid}"

    /** Nothing left to do once the takeout reached a terminal state. */
    override fun onStatusChange(
        entity: TakeoutEntity,
        oldStatus: EntityStatus,
        newStatus: EntityStatus,
        jobData: JobDataMap,
    ) {
        if (newStatus == EntityStatus.ok || newStatus == EntityStatus.error) {
            jobManager.deleteAllJobsFor(entity.id.uuid)
        }
    }

    override fun entityId(uuid: UUID) = TakeoutId(uuid)
}
