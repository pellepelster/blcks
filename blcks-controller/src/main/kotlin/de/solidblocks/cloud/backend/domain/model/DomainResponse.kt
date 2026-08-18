package de.solidblocks.cloud.backend.domain.model

import de.solidblocks.cloud.model.domains.DomainStatus
import de.solidblocks.cloud.model.status.StatusTone
import java.time.Instant

data class DomainResponse(
    val id: String,
    val name: String,
    val status: DomainStatus,
    /** The color the console paints [status] in - see [StatusTone]. */
    val statusTone: StatusTone,
    val health: String,
    val created: Instant,
    val updated: Instant?,
)
