package de.solidblocks.cloud.backend.ansible

import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.base.entities.ProvisionerRunResourceId
import de.solidblocks.base.entities.ServerId
import de.solidblocks.base.entities.ServerName
import de.solidblocks.cloud.ansible.events.AnsibleEvent
import de.solidblocks.cloud.ansible.events.AnsibleEventParser
import de.solidblocks.cloud.backend.deployment.DeploymentInstanceCache
import de.solidblocks.cloud.model.ansible.AnsibleEventsRepository
import de.solidblocks.provisioner.ansible.AnsibleRun
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.stereotype.Service

@Service
class AnsibleEventsService(
    private val ansibleEventsRepository: AnsibleEventsRepository,
    private val deploymentInstanceCache: DeploymentInstanceCache,
) {
    private val logger = KotlinLogging.logger {}

    fun handle(
        server: ServerId,
        serverName: ServerName,
        event: AnsibleEvent,
        meta: Map<String, String>,
        rawEvent: String,
    ) {
        logger.info { "ansible event for server '${serverName.name}' (${server.uuid}, meta $meta): $event" }

        record(server, serverName, meta, rawEvent)
    }

    fun lastRunSuccessful(deploymentResourceId: DeploymentResourceId): Boolean? {
        val events = ansibleEventsRepository.listLatestRun(deploymentResourceId)
        if (events.isEmpty()) return null

        val stats =
            events
                .mapNotNull { entity ->
                    runCatching { AnsibleEventParser.parse(entity.event).event }
                        .onFailure { logger.warn(it) { "unparseable recorded ansible event ${entity.id}" } }
                        .getOrNull()
                }.filterIsInstance<AnsibleEvent.Stats>()

        if (stats.isEmpty()) return false

        return stats.all { recap -> recap.hosts.values.all { it.failures == 0 && it.unreachable == 0 } }
    }

    private fun record(
        server: ServerId,
        serverName: ServerName,
        meta: Map<String, String>,
        rawEvent: String,
    ) {
        val deployment = meta[AnsibleRun.DEPLOYMENT_RESOURCE_ID]
        val run = meta[AnsibleRun.PROVISIONER_RUN_RESOURCE_ID]

        if (deployment.isNullOrBlank() || run.isNullOrBlank()) {
            logger.error {
                "ansible event from server '${serverName.name}' carries no " +
                    "'${AnsibleRun.DEPLOYMENT_RESOURCE_ID}' and '${AnsibleRun.PROVISIONER_RUN_RESOURCE_ID}' " +
                    "metadata (got $meta), not recorded"
            }
            return
        }

        val deploymentResourceId = DeploymentResourceId(deployment)

        if (!deploymentInstanceCache.runsOn(deploymentResourceId, server)) {
            logger.warn {
                "ansible event from server '${serverName.name}' (${server.uuid}) names deployment " +
                    "'${deploymentResourceId.id}', which does not run on that server, not recorded"
            }
            return
        }

        ansibleEventsRepository.create(deploymentResourceId, ProvisionerRunResourceId(run), rawEvent)
    }
}
