package de.solidblocks.cloud.model.domains

import de.solidblocks.cloud.model.db.tables.references.DOMAINS
import de.solidblocks.cloud.model.entities.DomainId
import de.solidblocks.cloud.model.entities.DomainName
import de.solidblocks.cloud.model.entities.NamedEntity
import de.solidblocks.cloud.model.entities.ServiceId
import de.solidblocks.cloud.model.entities.TenantId
import de.solidblocks.cloud.model.status.EntityHealthRepository
import de.solidblocks.cloud.model.status.EntityStatusRepository
import de.solidblocks.cloud.model.status.HealthEntity
import de.solidblocks.cloud.model.status.StatusEntity
import java.time.Instant

data class DomainEntity(
    override val id: DomainId,
    override val name: DomainName,
    val tenant: TenantId,
    /** The single service this domain serves, when connected. */
    val service: ServiceId?,
    val health: HealthEntity,
    val status: StatusEntity,
    val created: Instant,
    val updated: Instant?,
) : NamedEntity<DomainId, DomainName>

/** Maps the [DOMAINS] columns of a record to a [DomainEntity]. */
fun org.jooq.Record.toDomainEntity(
    entityHealthRepository: EntityHealthRepository,
    entityStatusRepository: EntityStatusRepository,
): DomainEntity =
    DomainEntity(
        id = DomainId(get(DOMAINS.ID)!!),
        name = DomainName(get(DOMAINS.NAME)!!),
        tenant = TenantId(get(DOMAINS.TENANT)!!),
        service = get(DOMAINS.SERVICE)?.let { ServiceId(it) },
        health = entityHealthRepository.toHealthOrDefault(this, get(DOMAINS.ID)!!),
        status = entityStatusRepository.toStatusOrDefault(this, get(DOMAINS.ID)!!),
        created = get(DOMAINS.CREATED)!!.toInstant(),
        updated = get(DOMAINS.UPDATED)?.toInstant(),
    )
