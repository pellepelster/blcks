package de.solidblocks.cloud.model.environments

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
    /**
     * When a tenant asked for the environment to be deleted; null while nobody did. The
     * environment's own reconcile loop then destroys what it holds and sets [deleted] once every
     * resource is gone. An environment whose delete was asked for is still active - it holds its
     * resources until the destroy is through.
     */
    val deletionRequested: Instant? = null,
    /** When the destroy was complete; null before. An environment with it set is history. */
    val deleted: Instant? = null,
) : NamedResourceEntity<EnvironmentId, EnvironmentResourceId, EnvironmentName>,
    HasEntityStatus<EnvironmentStatus> {
    override val statusType get() = EnvironmentStatus::class

    /** Not deleted: an environment the tenant still has. */
    val isActive get() = deleted == null

    override fun logText() = "environment '${name.name}'"

    fun toReference() = EnvironmentEntityReference(this.id, this.resourceId, this.name, this.tenant, this.logsProjectId)
}

/** [tenant] defaults to the tenant columns of the same record, for a query joined to TENANTS. */
fun org.jooq.Record.toEnvironmentEntityReference(tenant: TenantEntityReference = toTenantEntityReference()): EnvironmentEntityReference =
    EnvironmentEntityReference(
        EnvironmentId(get(ENVIRONMENTS.ID)!!),
        EnvironmentResourceId(get(ENVIRONMENTS.RESOURCE_ID)!!),
        EnvironmentName(get(ENVIRONMENTS.NAME)!!),
        tenant,
        LogsProjectId(get(ENVIRONMENTS.LOGS_PROJECT_ID)!!),
    )
