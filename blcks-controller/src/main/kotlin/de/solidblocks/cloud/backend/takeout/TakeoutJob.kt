package de.solidblocks.cloud.backend.takeout

import de.solidblocks.base.entities.TakeoutId
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.controller.jobs.BaseEntityStatusJob
import de.solidblocks.cloud.controller.service.ServiceManagerRegistry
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
        TakeoutStatus.PENDING,
    ) {
    override fun entityStatus(
        entity: TakeoutEntity,
        currentStatus: TakeoutStatus?,
        jobData: JobDataMap,
    ): TakeoutStatus {
        if (!takeouts.markRunning(entity.id)) {
            logger.info { "${entity.logText()} is no longer waiting to run" }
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
            val digest = MessageDigest.getInstance("SHA-256")
            val info =
                storage.write(path) { target ->
                    DigestOutputStream(target, digest).use { digesting ->
                        writeTakeoutZip(digesting) { zip ->
                            manager.createTakeout(deployment, zip, adminPermissions())
                        }
                    }
                }

            takeouts.markFinished(entity.id, info.size, digest.digest().toHex())
            logger.info { "${entity.logText()} finished (${info.size} bytes)" }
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
        logger.error { "${entity.logText()} failed: $reason" }
        return TakeoutStatus.failed
    }

    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }

    override fun parentEntity(entity: TakeoutEntity): ParentStatusReference<*> = entity.service.asStatusParent()

    override fun lockName(entity: TakeoutEntity) = "takeout-${entity.service.id.uuid}"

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
