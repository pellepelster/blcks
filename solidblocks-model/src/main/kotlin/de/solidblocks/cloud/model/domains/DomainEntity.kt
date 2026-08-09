package de.solidblocks.cloud.model.domains

import de.solidblocks.cloud.model.db.tables.references.DOMAINS
import de.solidblocks.cloud.model.entities.DomainId
import de.solidblocks.cloud.model.entities.DomainName
import de.solidblocks.cloud.model.entities.NamedEntity
import de.solidblocks.cloud.model.entities.TenantId
import java.time.Instant

data class DomainEntity(
    override val id: DomainId,
    override val name: DomainName,
    val tenant: TenantId,
    val created: Instant,
) : NamedEntity<DomainId, DomainName>

/** Maps the [DOMAINS] columns of a record to a [DomainEntity]. */
fun org.jooq.Record.toDomainEntity(): DomainEntity =
    DomainEntity(
        id = DomainId(get(DOMAINS.ID)!!),
        name = DomainName(get(DOMAINS.NAME)!!),
        tenant = TenantId(get(DOMAINS.TENANT)!!),
        created = get(DOMAINS.CREATED)!!.toInstant(),
    )
