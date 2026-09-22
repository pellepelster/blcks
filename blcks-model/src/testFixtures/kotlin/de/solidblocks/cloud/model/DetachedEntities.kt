package de.solidblocks.cloud.model

import de.solidblocks.base.entities.HealthId
import de.solidblocks.base.entities.LogsAccountId
import de.solidblocks.base.entities.StatusId
import de.solidblocks.base.entities.TenantId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.base.entities.TenantResourceId
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.model.status.EntityStatusValue
import de.solidblocks.cloud.model.status.HealthEntity
import de.solidblocks.cloud.model.status.StatusEntity
import de.solidblocks.cloud.model.tenants.TenantEntity
import de.solidblocks.cloud.model.tenants.TenantStatus
import java.time.Instant
import java.util.UUID

/**
 * Entities built in memory, for tests that only pass them to something and never read them back.
 * Nothing here touches the database - a test that needs rows wants
 * [de.solidblocks.cloud.model.extension.ModelTestbed] instead.
 */
fun detachedHealth(
    scope: UUID = UUID.randomUUID(),
    status: HealthStatus = HealthStatus.healthy,
    timestamp: Instant = Instant.now(),
) = HealthEntity(HealthId(UUID.randomUUID()), scope, status, timestamp)

fun <S> detachedStatus(
    status: S,
    scope: UUID = UUID.randomUUID(),
    timestamp: Instant = Instant.now(),
): StatusEntity<S> where S : Enum<S>, S : EntityStatusValue = StatusEntity(StatusId(UUID.randomUUID()), scope, status, timestamp)

fun detachedTenant(
    name: String,
    id: TenantId = TenantId(UUID.randomUUID()),
    timestamp: Instant = Instant.now(),
) = TenantEntity(
    id = id,
    name = TenantName(name),
    resourceId = TenantResourceId("tenant-$name"),
    logsAccountId = LogsAccountId(1),
    health = detachedHealth(id.uuid, timestamp = timestamp),
    status = detachedStatus(TenantStatus.idle, id.uuid, timestamp),
    resourceGroups = emptyList(),
    environments = emptyList(),
)
