package de.solidblocks.cloud.backend.ansible

import de.solidblocks.cloud.ansible.events.AnsibleEvent
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.backend.server.ServersService
import de.solidblocks.cloud.model.entities.ServerId
import de.solidblocks.cloud.model.entities.ServerName
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.stereotype.Service

/**
 * Receives the ansible events POSTed by the `http_notify` callback plugin during
 * provisioning runs. Task starts are recorded in the server's activity log. The
 * caller was already authenticated as the server itself, so the entity lookup is
 * admin-scoped (no tenant context exists here).
 */
@Service
class AnsibleEventsService(
    private val serversService: ServersService,
    private val activityLogService: ActivityLogService,
) {
    private val logger = KotlinLogging.logger {}

    fun handle(
        server: ServerId,
        serverName: ServerName,
        event: AnsibleEvent,
        meta: Map<String, String>,
    ) {
        logger.info { "ansible event for server '${serverName.name}' (${server.uuid}, meta $meta): $event" }

        if (event is AnsibleEvent.TaskStart) {
            val entity = serversService.get(server, adminPermissions())?.server
            if (entity == null) {
                logger.warn { "server ${server.uuid} not found, dropping ansible event" }
                return
            }
            activityLogService.log(entity, ActivityLogSeverity.info, "ansible task '${event.task}' started")
        }
    }
}
