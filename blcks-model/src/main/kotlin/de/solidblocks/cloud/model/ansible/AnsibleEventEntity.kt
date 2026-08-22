package de.solidblocks.cloud.model.ansible

import java.time.Instant
import java.util.UUID

/**
 * One event an ansible run reported, kept as the plugin sent it. [event] is the raw json: what is
 * worth reading out of it is not settled, so nothing here interprets it.
 */
data class AnsibleEventEntity(
    val id: UUID,
    val deploymentResourceId: String,
    val provisionerRunResourceId: String,
    val event: String,
    val created: Instant,
)
