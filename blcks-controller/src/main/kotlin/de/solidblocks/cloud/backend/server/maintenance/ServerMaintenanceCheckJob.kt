package de.solidblocks.cloud.backend.server.maintenance

import de.solidblocks.base.entities.ServerId
import de.solidblocks.cloud.backend.health.EntityHealthService
import de.solidblocks.cloud.backend.server.ServerService
import de.solidblocks.cloud.controller.jobs.BaseEntityJob
import de.solidblocks.cloud.model.servers.EnvironmentServerEntity
import de.solidblocks.cloud.model.servers.EnvironmentServersRepository
import de.solidblocks.cloud.model.status.ParentStatusReference
import org.quartz.JobDataMap
import org.springframework.context.ApplicationContext
import org.springframework.stereotype.Component
import java.util.UUID

/**
 * Asks a server what needs a restart and keeps the answer in [ServerMaintenanceStateStore].
 *
 * Scheduled by [ServerService.createJobs]: once at the start of the controller and then every
 * `solidblocks.servers.maintenance-check-interval`, and once more after each successful apply.
 */
@Component
class ServerMaintenanceCheckJob(
    applicationContext: ApplicationContext,
    repository: EnvironmentServersRepository,
    private val serverService: ServerService,
    private val check: ServerMaintenanceCheck,
    private val store: ServerMaintenanceStateStore,
    private val entityHealthService: EntityHealthService,
) : BaseEntityJob<EnvironmentServerEntity, ServerId>(
        applicationContext,
        repository,
        ServerMaintenanceCheckJob::class,
    ) {
    /** The check only reads the server, so it must not block the diff and apply jobs. */
    override fun lockName(entity: EnvironmentServerEntity) = "maintenance-${entity.id}"

    /**
     * A server that was never healthy is still being provisioned and has nothing to report yet;
     * the one-shot after its first apply checks it.
     */
    override fun skipReason(entity: EnvironmentServerEntity): String? =
        if (entityHealthService.wasEverHealthy(entity.id)) null else "the server was never healthy"

    override fun executeForEntity(
        entity: EnvironmentServerEntity,
        jobData: JobDataMap,
    ): Boolean {
        val access = serverService.sshAccess(entity)
        if (access == null) {
            logger.info { "${entity.logText()} is not reachable over ssh yet, skipping maintenance check" }
            return true
        }

        checkInterrupted("maintenance check")
        val result = check.check(access)

        when (result) {
            is ServerMaintenanceResult.Checked ->
                logger.info {
                    "${entity.logText()} runs kernel '${result.status.kernel?.current}', " +
                        "expected '${result.status.kernel?.expected}', reboot required: ${result.status.rebootRequired}"
                }
            ServerMaintenanceResult.NotInstalled ->
                logger.info { "${entity.logText()} has no needrestart, the common role did not run since it was added" }
            // The health check reports a server that cannot be reached, so a failed check here
            // does not fail the job.
            is ServerMaintenanceResult.Failed ->
                logger.warn { "maintenance check of ${entity.logText()} failed: ${result.reason}" }
        }

        store.record(entity.id, result)
        return true
    }

    /** No parent gate: the check reads the server alone, whatever the state of its environment. */
    override fun parentEntity(entity: EnvironmentServerEntity): ParentStatusReference<*>? = null

    override fun entityId(uuid: UUID) = ServerId(uuid)
}
