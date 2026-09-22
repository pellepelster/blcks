package de.solidblocks.cloud.backend.domain.model

import de.solidblocks.cloud.model.domains.DomainEntity
import de.solidblocks.cloud.model.domains.DomainStatus
import de.solidblocks.cloud.model.status.StatusTone
import java.time.Instant

data class DomainResponse(
    val id: String,
    /** The short id the domain has outside the database; what a caller names it by. */
    val resourceId: String,
    val name: String,
    val status: DomainStatus,
    /** The color the console paints [status] in - see [StatusTone]. */
    val statusTone: StatusTone,
    val health: String,
    /**
     * When the account proved control of the name; null while the domain is pending. Only a
     * verified domain can be connected to a page, and only a verified one is served.
     */
    val verified: Instant?,
    val created: Instant,
    val updated: Instant?,
)

fun DomainEntity.toResponse() =
    DomainResponse(
        id = id.uuid.toString(),
        resourceId = resourceId.id,
        name = name.name,
        status = status.status,
        statusTone = status.status.tone,
        health = health.status.name,
        verified = verified,
        created = created,
        updated = updated,
    )
