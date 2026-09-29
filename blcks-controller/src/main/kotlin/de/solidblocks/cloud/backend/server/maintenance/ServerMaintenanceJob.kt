package de.solidblocks.cloud.backend.server.maintenance

import de.solidblocks.base.SolidblocksJobsConfiguration
import de.solidblocks.base.SolidblocksServersConfiguration
import de.solidblocks.base.entities.ServerId
import de.solidblocks.cloud.backend.health.EntityHealthService
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.backend.server.ServerService
import de.solidblocks.cloud.controller.jobs.BaseEntityJob
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.maintenance.MaintenanceWindowsRepository
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.servers.EnvironmentServerEntity
import de.solidblocks.cloud.model.servers.EnvironmentServersRepository
import de.solidblocks.cloud.model.servers.ServerStatus
import de.solidblocks.cloud.model.status.ParentStatusReference
import org.quartz.JobDataMap
import org.springframework.context.ApplicationContext
import org.springframework.stereotype.Component
import java.time.Duration
import java.time.Instant
import java.util.UUID
import kotlin.time.toJavaDuration

/**
 * Restarts a server that needs it, inside the maintenance window of its environment; which server
 * is restarted when is [decide]'s. Scheduled by [ServerService.createJobs] every
 * `solidblocks.servers.maintenance-interval`.
 *
 * The job holds the lock of the server, the one its diff and apply and the deployments on it take,
 * from before the restart until the server is back, so no rollout runs into a machine going down.
 * The health check skips the server for as long ([ServerMaintenanceStateStore.isRestarting]).
 *
 * The activity log says what was done, but not which kernel: that goes to the log of the
 * controller, and the maintenance tab of the server shows the check.
 */
@Component
class ServerMaintenanceJob(
    applicationContext: ApplicationContext,
    repository: EnvironmentServersRepository,
    private val serverService: ServerService,
    private val check: ServerMaintenanceCheck,
    private val reboot: ServerReboot,
    private val store: ServerMaintenanceStateStore,
    private val maintenanceWindows: MaintenanceWindowsRepository,
    private val entityHealthService: EntityHealthService,
    private val activityLogService: ActivityLogService,
    private val configuration: SolidblocksServersConfiguration,
    jobs: SolidblocksJobsConfiguration,
) : BaseEntityJob<EnvironmentServerEntity, ServerId>(
        applicationContext,
        repository,
        ServerMaintenanceJob::class,
    ) {
    private val rebootTimeout = Duration.ofSeconds(configuration.maintenanceRebootTimeout.toLong())

    init {
        // the lock has to outlast the restart and the two checks around it, or an apply could
        // start on a server that is going down
        val longestRun = rebootTimeout.plus(ServerMaintenanceCheck.TIMEOUT.toJavaDuration().multipliedBy(2))
        require(longestRun < jobs.lockDuration) {
            "solidblocks.servers.maintenance-reboot-timeout plus two checks ($longestRun) must be shorter than " +
                "solidblocks.jobs.lock-duration (${jobs.lockDuration})"
        }
    }

    /** A server that was never healthy is still being provisioned. */
    override fun skipReason(entity: EnvironmentServerEntity): String? =
        if (entityHealthService.wasEverHealthy(entity.id)) null else "the server was never healthy"

    override fun executeForEntity(
        entity: EnvironmentServerEntity,
        jobData: JobDataMap,
    ): Boolean {
        val access = serverService.sshAccess(entity)
        if (access == null) {
            logger.info { "${entity.logText()} is not reachable over ssh yet, skipping maintenance" }
            return true
        }

        val now = Instant.now()
        val input =
            ServerMaintenanceInput(
                enabled = configuration.maintenanceRebootEnabled,
                window = maintenanceWindows.get(entity.environment.id, adminPermissions()),
                status = entityStatusService.latestRaw(entity.id)?.status?.let { ServerStatus.entries.find { s -> s.name == it } },
                health = entityHealthService.latest(entity)?.status,
                lastReboot = store.lastReboot(entity.id),
                now = now,
                rebootTimeout = rebootTimeout,
                manual = jobData.getString(JOB_DATA_MANUAL) == "true",
            )

        val decision = decide(input) { check.check(access).also { store.record(entity.id, it) } }
        if (decision is ServerMaintenanceDecision.Skip) {
            logger.info { "not restarting ${entity.logText()}: ${decision.reason}" }
            return true
        }
        decision as ServerMaintenanceDecision.Restart

        val kernel = decision.check.status.kernel
        logger.info {
            "restarting ${entity.logText()} in its maintenance window, " +
                "kernel '${kernel?.current}' is to become '${kernel?.expected}'"
        }
        activityLogService.log(
            entity,
            ActivityLogSeverity.warning,
            if (decision.occurrence == null) {
                "${entity.logText()} is restarted as requested"
            } else {
                "${entity.logText()} is restarted in its maintenance window"
            },
        )

        store.recordReboot(entity.id, now)
        store.markRestarting(entity.id, now.plus(rebootTimeout))
        val result =
            try {
                reboot.reboot(access, rebootTimeout) { checkInterrupted("restart") }
            } finally {
                store.clearRestarting(entity.id)
            }

        return when (result) {
            ServerRebootResult.Back -> {
                val after = check.check(access)
                store.record(entity.id, after)
                if (after is ServerMaintenanceResult.Checked && after.status.rebootRequired) {
                    logger.warn {
                        "${entity.logText()} still runs kernel '${after.status.kernel?.current}' " +
                            "after the restart, expected '${after.status.kernel?.expected}'"
                    }
                    activityLogService.log(
                        entity,
                        ActivityLogSeverity.warning,
                        "${entity.logText()} still needs a restart after the restart",
                    )
                } else {
                    logger.info { "${entity.logText()} is back after the restart" }
                    activityLogService.log(entity, ActivityLogSeverity.info, "${entity.logText()} is back after the restart")
                }
                true
            }
            ServerRebootResult.Timeout -> {
                activityLogService.log(
                    entity,
                    ActivityLogSeverity.error,
                    "${entity.logText()} did not come back within ${rebootTimeout.toMinutes()} minutes after the restart",
                )
                false
            }
            is ServerRebootResult.Failed -> {
                logger.error { "restart of ${entity.logText()} failed: ${result.reason}" }
                activityLogService.log(entity, ActivityLogSeverity.error, "${entity.logText()} could not be restarted")
                false
            }
        }
    }

    /** No parent gate: the window of the environment is read above, and its status does not matter. */
    override fun parentEntity(entity: EnvironmentServerEntity): ParentStatusReference<*>? = null

    override fun entityId(uuid: UUID) = ServerId(uuid)

    companion object {
        /** Job data of a run asked for by hand; see [ServerMaintenanceInput.manual]. */
        const val JOB_DATA_MANUAL = "manual"
    }
}
