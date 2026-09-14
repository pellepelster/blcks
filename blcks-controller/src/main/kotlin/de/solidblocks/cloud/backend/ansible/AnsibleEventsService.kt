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

/**
 * Receives the ansible events the `http_notify` callback plugin posts during a provisioning run.
 * Every event is recorded raw against the deployment and run its metadata names, but only if that
 * deployment runs on the server the event authenticated as. A run's play-by-play belongs to the
 * run, not to the activity log.
 */
@Service
class AnsibleEventsService(
    private val ansibleEventsRepository: AnsibleEventsRepository,
    private val deploymentInstanceCache: DeploymentInstanceCache,
) {
    private val logger = KotlinLogging.logger {}

    /**
     * [rawEvent] is the body exactly as the plugin sent it - what gets stored, so nothing is lost
     * to a parser that only knows the events it was taught.
     */
    fun handle(
        server: ServerId,
        serverName: ServerName,
        event: AnsibleEvent,
        meta: Map<String, String>,
        rawEvent: String,
    ) {
        logger.info { "ansible event for server '${serverName.name}' (${server.uuid}, meta $meta): $event" }

        // Recorded, not logged as activity: a run reports a line per task, which buries what a
        // person did to the environment under machine chatter. The rows below stay queryable, and
        // the deployment's own entries say a provisioning run happened.
        record(server, serverName, meta, rawEvent)
    }

    /**
     * Whether the deployment's last recorded run went through: null when none was recorded, false
     * when a recap reported a failed or unreachable host or when there is no recap, and true for a
     * clean recap. A run with several plays has several recaps, and all have to be clean.
     */
    fun lastRunSuccessful(deploymentResourceId: DeploymentResourceId): Boolean? {
        val events = ansibleEventsRepository.listLatestRun(deploymentResourceId)
        if (events.isEmpty()) return null

        val stats =
            events
                .mapNotNull { entity ->
                    // an event that no longer parses is no evidence of success either way; the
                    // raw row stays queryable, this evaluation just cannot use it
                    runCatching { AnsibleEventParser.parse(entity.event).event }
                        .onFailure { logger.warn(it) { "unparseable recorded ansible event ${entity.id}" } }
                        .getOrNull()
                }.filterIsInstance<AnsibleEvent.Stats>()

        if (stats.isEmpty()) return false

        return stats.all { recap -> recap.hosts.values.all { it.failures == 0 && it.unreachable == 0 } }
    }

    /**
     * An event belongs to a run of a deployment, which the run says in its metadata under the keys
     * [AnsibleRun] writes. Without both ids there is nothing to file it under, so it is reported
     * rather than stored: the run was built without a target.
     *
     * The deployment the metadata names is the body's word, not the caller's identity, so it is
     * held against [server] - the server whose api secret authenticated the request. A machine may
     * only report for a deployment it runs, because these rows decide how the next run of that
     * deployment is planned (`PreviousRun`). An event for any other deployment is dropped and
     * reported.
     *
     * Asked of [DeploymentInstanceCache], not of the database: a run reports an event for every
     * task, and the answer is the same for all of them.
     */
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
