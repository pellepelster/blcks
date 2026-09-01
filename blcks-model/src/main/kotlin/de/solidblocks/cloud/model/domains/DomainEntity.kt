package de.solidblocks.cloud.model.domains

import de.solidblocks.base.entities.DomainId
import de.solidblocks.base.entities.DomainName
import de.solidblocks.base.entities.DomainResourceId
import de.solidblocks.base.entities.NamedResourceEntity
import de.solidblocks.base.entities.ResourceGroupId
import de.solidblocks.base.entities.ResourceGroupName
import de.solidblocks.base.entities.ResourceGroupResourceId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.base.entities.ServiceName
import de.solidblocks.base.entities.ServiceResourceId
import de.solidblocks.cloud.model.db.tables.references.DOMAINS
import de.solidblocks.cloud.model.db.tables.references.RESOURCE_GROUPS
import de.solidblocks.cloud.model.db.tables.references.SERVICES
import de.solidblocks.cloud.model.db.tables.references.SERVICE_DOMAINS
import de.solidblocks.cloud.model.environments.toEnvironmentEntityReference
import de.solidblocks.cloud.model.references.EnvironmentEntityReference
import de.solidblocks.cloud.model.references.ResourceGroupEntityReference
import de.solidblocks.cloud.model.references.ServiceEntityReference
import de.solidblocks.cloud.model.references.TenantEntityReference
import de.solidblocks.cloud.model.status.EntityHealthRepository
import de.solidblocks.cloud.model.status.EntityStatusRepository
import de.solidblocks.cloud.model.status.HasEntityStatus
import de.solidblocks.cloud.model.status.HealthEntity
import de.solidblocks.cloud.model.status.StatusEntity
import de.solidblocks.cloud.model.tenants.toTenantEntityReference
import java.time.Instant

/**
 * Where a domain is served: one service, in one environment. Both are named because the same
 * service runs in more than one environment and each has its own content, so the service alone
 * cannot say which files the domain answers with. The environment does not have to be deployed -
 * an assignment is made before the first rollout.
 */
data class DomainAssignment(
    val service: ServiceEntityReference,
    val environment: EnvironmentEntityReference,
)

data class DomainEntity(
    override val id: DomainId,
    override val name: DomainName,
    override val resourceId: DomainResourceId,
    val tenant: TenantEntityReference,
    val assignment: DomainAssignment?,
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
    assignment = toDomainAssignment(),
    health = entityHealthRepository.toHealthOrDefault(this, get(DOMAINS.ID)!!),
    status = entityStatusRepository.toStatusOrDefault(this, get(DOMAINS.ID)!!, DomainStatus.unknown),
    created = get(DOMAINS.CREATED)!!.toInstant(),
    updated = get(DOMAINS.UPDATED)?.toInstant(),
)

/** Null unless the record comes from a query joined over `service_domains`, and a row was there. */
private fun org.jooq.Record.toDomainAssignment(): DomainAssignment? {
    get(SERVICE_DOMAINS.DOMAIN) ?: return null

    val tenant = toTenantEntityReference()

    return DomainAssignment(
        service =
            ServiceEntityReference(
                ServiceId(get(SERVICES.ID)!!),
                ServiceResourceId(get(SERVICES.RESOURCE_ID)!!),
                ServiceName(get(SERVICES.NAME)!!),
                get(SERVICES.TYPE)!!,
                get(SERVICES.VERSION)!!,
                ResourceGroupEntityReference(
                    ResourceGroupId(get(RESOURCE_GROUPS.ID)!!),
                    ResourceGroupResourceId(get(RESOURCE_GROUPS.RESOURCE_ID)!!),
                    ResourceGroupName(get(RESOURCE_GROUPS.NAME)!!),
                    tenant,
                ),
            ),
        environment = toEnvironmentEntityReference(tenant),
    )
}
