package de.solidblocks.cloud.backend

import de.solidblocks.base.entities.Entity
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import net.javacrumbs.shedlock.core.LockConfiguration
import org.quartz.Job
import java.time.Duration
import java.time.Instant
import java.util.UUID

object Constants {
    const val JOB_DATA_ENTITY_ID_KEY = "entityId"

    const val JOB_DATA_ACTIVITY_LOG_ID_KEY = "activityLogId"

    fun triggerName(jobClazz: Class<out Job>) = "${jobClazz.simpleName}-${UUID.randomUUID()}"

    fun jobName(jobClazz: Class<out Job>) = jobClazz.simpleName

    fun jobGroupName(entity: Entity<*>): String =
        when (entity) {
            is DeploymentEntity -> "${entity.environment.tenant.resourceId}-${entity.environment.resourceId}-${entity.service.resourceId}"
            else -> entity.id.uuid.toString()
        }

    /**
     * [lockAtMostFor] is passed in rather than fixed here: how long a run may hold its lock is
     * configured, see [de.solidblocks.base.SolidblocksJobsConfiguration].
     */
    fun defaultLockConfig(
        lockName: String,
        lockAtMostFor: Duration,
    ) = LockConfiguration(Instant.now(), lockName, lockAtMostFor, Duration.ofSeconds(0)).also {
        if (it.name.length > 65) {
            throw RuntimeException("lock name '${it.name}' too long")
        }
    }
}
