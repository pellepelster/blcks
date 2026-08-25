package de.solidblocks.cloud.model.domains

import de.solidblocks.base.entities.DomainId
import de.solidblocks.base.entities.DomainName
import de.solidblocks.base.entities.DomainResourceId
import de.solidblocks.base.entities.NamedResourceEntity
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.cloud.model.db.tables.references.DOMAINS
import de.solidblocks.cloud.model.references.TenantEntityReference
import de.solidblocks.cloud.model.status.EntityHealthRepository
import de.solidblocks.cloud.model.status.EntityStatusRepository
import de.solidblocks.cloud.model.status.HasEntityStatus
import de.solidblocks.cloud.model.status.HealthEntity
import de.solidblocks.cloud.model.status.StatusEntity
import de.solidblocks.cloud.model.tenants.toTenantEntityReference
import java.time.Instant

data class DomainEntity(
    override val id: DomainId,
    override val name: DomainName,
    override val resourceId: DomainResourceId,
    val tenant: TenantEntityReference,
    val service: ServiceId?,
    val health: HealthEntity,
    val status: StatusEntity<DomainStatus>,
    val created: Instant,
    val updated: Instant?,
) : NamedResourceEntity<DomainId, DomainResourceId, DomainName>,
    HasEntityStatus<DomainStatus> {
    override val statusType get() = DomainStatus::class

    override fun logText() = "domain '${name.name}'"
}

fun org.jooq.Record.toDomainEntity(
    entityHealthRepository: EntityHealthRepository,
    entityStatusRepository: EntityStatusRepository,
) = DomainEntity(
    id = DomainId(get(DOMAINS.ID)!!),
    name = DomainName(get(DOMAINS.NAME)!!),
    resourceId = DomainResourceId(get(DOMAINS.RESOURCE_ID)!!),
    tenant = toTenantEntityReference(),
    service = get(DOMAINS.SERVICE)?.let { ServiceId(it) },
    health = entityHealthRepository.toHealthOrDefault(this, get(DOMAINS.ID)!!),
    status = entityStatusRepository.toStatusOrDefault(this, get(DOMAINS.ID)!!, DomainStatus.unknown),
    created = get(DOMAINS.CREATED)!!.toInstant(),
    updated = get(DOMAINS.UPDATED)?.toInstant(),
)
