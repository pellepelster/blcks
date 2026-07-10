package de.solidblocks.cloud.backend.ansible

import de.solidblocks.cloud.ansible.events.AnsibleEvent
import de.solidblocks.cloud.model.entities.ServerId
import de.solidblocks.cloud.model.entities.ServerName
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.stereotype.Service

/**
 * Receives the ansible events POSTed by the `http_notify` callback plugin during
 * provisioning runs. For now events are only logged; this is the seam where
 * persistence (e.g. the activity log) can be added later.
 */
@Service
class AnsibleEventsService {
    private val logger = KotlinLogging.logger {}

    fun handle(
        server: ServerId,
        serverName: ServerName,
        event: AnsibleEvent,
    ) {
        logger.info { "ansible event for server '${serverName.name}' (${server.uuid}): $event" }
    }
}
