package de.solidblocks.cloud.model.environments

import de.solidblocks.base.entities.DeletableEntity
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.EnvironmentName
import de.solidblocks.base.entities.EnvironmentResourceId
import de.solidblocks.base.entities.LogsProjectId
import de.solidblocks.base.entities.NamedResourceEntity
import de.solidblocks.cloud.model.db.tables.references.ENVIRONMENTS
import de.solidblocks.cloud.model.references.EnvironmentEntityReference
import de.solidblocks.cloud.model.references.TenantEntityReference
import de.solidblocks.cloud.model.status.HasEntityStatus
import de.solidblocks.cloud.model.status.HealthEntity
import de.solidblocks.cloud.model.status.StatusEntity
import de.solidblocks.cloud.model.tenants.toTenantEntityReference
import java.time.Instant

data class EnvironmentEntity(
    override val id: EnvironmentId,
    override val name: EnvironmentName,
    override val resourceId: EnvironmentResourceId,
    val logsProjectId: LogsProjectId,
    val health: HealthEntity,
    val status: StatusEntity<EnvironmentStatus>,
    val tenant: TenantEntityReference,
    val publicDefault: Boolean,
    val created: Instant,
    override val deletionRequested: Instant? = null,
    override val deleted: Instant? = null,
) : NamedResourceEntity<EnvironmentId, EnvironmentResourceId, EnvironmentName>,
    DeletableEntity,
    HasEntityStatus<EnvironmentStatus> {
    override val statusType get() = EnvironmentStatus::class

    override fun logText() = "environment '${name.name}'"

    fun toReference() = EnvironmentEntityReference(this.id, this.resourceId, this.name, this.tenant, this.logsProjectId)
}

fun org.jooq.Record.toEnvironmentEntityReference(tenant: TenantEntityReference = toTenantEntityReference()): EnvironmentEntityReference =
    EnvironmentEntityReference(
        EnvironmentId(get(ENVIRONMENTS.ID)!!),
        EnvironmentResourceId(get(ENVIRONMENTS.RESOURCE_ID)!!),
        EnvironmentName(get(ENVIRONMENTS.NAME)!!),
        tenant,
        LogsProjectId(get(ENVIRONMENTS.LOGS_PROJECT_ID)!!),
    )
