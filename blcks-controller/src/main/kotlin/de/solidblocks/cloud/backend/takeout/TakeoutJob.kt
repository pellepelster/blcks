package de.solidblocks.cloud.backend.takeout

import de.solidblocks.base.entities.TakeoutId
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.backend.service.ServiceManagerRegistry
import de.solidblocks.cloud.controller.jobs.BaseEntityStatusJob
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.status.ParentStatusReference
import de.solidblocks.cloud.model.status.asStatusParent
import de.solidblocks.cloud.model.takeouts.TakeoutEntity
import de.solidblocks.cloud.model.takeouts.TakeoutStatus
import de.solidblocks.cloud.model.takeouts.TakeoutsRepository
import de.solidblocks.storage.BinaryStorage
import org.quartz.JobDataMap
import org.springframework.context.ApplicationContext
import org.springframework.stereotype.Component
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.util.UUID

/**
 * Runs one takeout: asks the service's manager to write the archive, then records where
 * it landed.
 *
 * A status job rather than a sweeper, so the platform's own machinery carries the
 * outcome - [de.solidblocks.cloud.backend.status.EntityStatusService] writes the
 * activity log entry when the status changes, and the job stops once the takeout is no
 * longer pending.
 */
@Component
class TakeoutJob(
    applicationContext: ApplicationContext,
    private val takeouts: TakeoutsRepository,
    private val deploymentService: DeploymentService,
    private val serviceManagerRegistry: ServiceManagerRegistry,
    private val storage: BinaryStorage,
) : BaseEntityStatusJob<TakeoutEntity, TakeoutId, TakeoutStatus>(
        applicationContext,
        takeouts,
        TakeoutJob::class,
        TakeoutStatus.failed,
        // a takeout is exported once; finished and failed are terminal
        TakeoutStatus.PENDING,
    ) {
    override fun entityStatus(
        entity: TakeoutEntity,
        jobData: JobDataMap,
    ): TakeoutStatus {
        // claim it: the row only leaves `created` once, so a second runner finds nothing
        // to do even if it got past the lock
        if (!takeouts.markRunning(entity.id)) {
            logger.info { "takeout ${entity.resourceId.id} is no longer waiting to run" }
            return TakeoutStatus.finished
        }

        val deployment =
            deploymentService.get(entity.deployment.id, adminPermissions())
                ?: return fail(entity, "deployment ${entity.deployment.id.uuid} no longer exists")

        val manager =
            serviceManagerRegistry.byType(deployment.service.type)
                ?: return fail(entity, "no manager for service type '${deployment.service.type}'")

        val path = takeoutBlobPath(entity)

        return try {
            // the archive streams straight into the blob store, digested on its way through:
            // nothing is written twice, and a manager that throws leaves no blob to clean up
            val digest = MessageDigest.getInstance("SHA-256")
            val info =
                storage.write(path) { target ->
                    DigestOutputStream(target, digest).use { digesting ->
                        writeTakeoutZip(digesting) { zip ->
                            manager.createTakeout(deployment, zip, adminPermissions())
                        }
                    }
                }

            takeouts.markFinished(entity.id, path.toString(), info.size, digest.digest().toHex())
            logger.info { "takeout ${entity.resourceId.id} finished (${info.size} bytes)" }
            TakeoutStatus.finished
        } catch (e: Exception) {
            fail(entity, e.message ?: e::class.java.simpleName)
        }
    }

    private fun fail(
        entity: TakeoutEntity,
        reason: String,
    ): TakeoutStatus {
        takeouts.markFailed(entity.id, reason)
        logger.error { "takeout ${entity.resourceId.id} failed: $reason" }
        return TakeoutStatus.failed
    }

    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }

    /**
     * Exporting a service that is broken or still settling would archive a half-state, so
     * the job waits for it. Note this gates on the service's condition - what keeps two
     * exports of one service from running at once is [lockName].
     */
    override fun parentEntity(entity: TakeoutEntity): ParentStatusReference<*> = entity.service.asStatusParent()

    /** Per service, not per takeout: one export of a service's data at a time. */
    override fun lockName(entity: TakeoutEntity) = "takeout-${entity.service.id.uuid}"

    /** Nothing left to do once the takeout reached a terminal state. */
    override fun onStatusChange(
        entity: TakeoutEntity,
        oldStatus: TakeoutStatus?,
        newStatus: TakeoutStatus,
        jobData: JobDataMap,
    ) {
        if (newStatus !in TakeoutStatus.PENDING) {
            jobManager.deleteAllJobsFor(entity.id.uuid)
        }
    }

    override fun entityId(uuid: UUID) = TakeoutId(uuid)
}
