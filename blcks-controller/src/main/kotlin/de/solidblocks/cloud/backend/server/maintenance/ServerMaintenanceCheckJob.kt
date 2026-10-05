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
    override fun lockName(entity: EnvironmentServerEntity) = "maintenance-${entity.id}"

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
            is ServerMaintenanceResult.Failed ->
                logger.warn { "maintenance check of ${entity.logText()} failed: ${result.reason}" }
        }

        store.record(entity.id, result)
        return true
    }

    override fun parentEntity(entity: EnvironmentServerEntity): ParentStatusReference<*>? = null

    override fun entityId(uuid: UUID) = ServerId(uuid)
}
