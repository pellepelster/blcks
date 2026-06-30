package de.solidblocks.cloud.backend

import de.solidblocks.cloud.model.entities.Entity
import net.javacrumbs.shedlock.core.LockConfiguration
import org.quartz.Job
import java.time.Duration
import java.time.Instant
import java.util.*

object Constants {

    const val jobDataEntityIdKey = "entityId"

    const val jobDataFirstRunKey = "firstRun"

    const val jobDataActivityLogIdKey = "activityLogId"

    fun triggerName(jobClazz: Class<out Job>) = "${jobClazz.simpleName}-${UUID.randomUUID()}"

    fun jobName(jobClazz: Class<out Job>) = jobClazz.simpleName

    fun jobGroupName(entity: Entity<*>) = "${entity.id}"

    fun defaultLockConfig(lockName: String) =
        LockConfiguration(Instant.now(), lockName, Duration.ofMinutes(7), Duration.ofSeconds(0)).also {
            if (it.name.length > 65) {
                throw RuntimeException("lock name '${it.name}' too long")
            }
        }
}