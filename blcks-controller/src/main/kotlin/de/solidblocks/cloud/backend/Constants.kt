package de.solidblocks.cloud.backend

import de.solidblocks.cloud.model.entities.Entity
import net.javacrumbs.shedlock.core.LockConfiguration
import org.quartz.Job
import java.security.SecureRandom
import java.time.Duration
import java.time.Instant
import java.util.UUID

object Constants {
    const val JOB_DATA_ENTITY_ID_KEY = "entityId"

    const val JOB_DATA_FIRST_RUN_KEY = "firstRun"

    const val JOB_DATA_ACTIVITY_LOG_ID_KEY = "activityLogId"

    const val PLACEHOLDER_SSH_KEY = "placeholder"

    fun triggerName(jobClazz: Class<out Job>) = "${jobClazz.simpleName}-${UUID.randomUUID()}"

    fun jobName(jobClazz: Class<out Job>) = jobClazz.simpleName

    fun jobGroupName(entity: Entity<*>) = "${entity.id}"

    fun defaultLockConfig(lockName: String) =
        LockConfiguration(Instant.now(), lockName, Duration.ofMinutes(7), Duration.ofSeconds(0)).also {
            if (it.name.length > 65) {
                throw RuntimeException("lock name '${it.name}' too long")
            }
        }

    private fun generateBackupEncryptionKey(): String {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
