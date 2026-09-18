package de.solidblocks.cloud.model.tenants

import de.solidblocks.base.entities.DeletableEntity
import de.solidblocks.base.entities.LogsAccountId
import de.solidblocks.base.entities.NamedResourceEntity
import de.solidblocks.base.entities.TenantId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.base.entities.TenantResourceId
import de.solidblocks.cloud.model.db.tables.Tenants
import de.solidblocks.cloud.model.db.tables.references.TENANTS
import de.solidblocks.cloud.model.references.EnvironmentEntityReference
import de.solidblocks.cloud.model.references.ResourceGroupEntityReference
import de.solidblocks.cloud.model.references.TenantEntityReference
import de.solidblocks.cloud.model.status.HasEntityStatus
import de.solidblocks.cloud.model.status.HealthEntity
import de.solidblocks.cloud.model.status.StatusEntity
import java.time.Instant

data class TenantEntity(
    override val id: TenantId,
    override val name: TenantName,
    override val resourceId: TenantResourceId,
    val logsAccountId: LogsAccountId,
    val health: HealthEntity,
    val status: StatusEntity<TenantStatus>,
    val resourceGroups: List<ResourceGroupEntityReference>,
    val environments: List<EnvironmentEntityReference>,
    /**
     * When the delete of the tenant was asked for; null while nobody did. The tenant's destroy job
     * then takes every family of entities below it apart and wipes the tenant. A tenant with a
     * delete request still holds everything it holds until that is through.
     */
    override val deletionRequested: Instant? = null,
    /**
     * When the wipe was complete: everything stored outside the database is gone, and only the
     * rows are left. The purge that follows removes the row itself, so this is read by a wipe that
     * failed between the two.
     */
    override val deleted: Instant? = null,
) : NamedResourceEntity<TenantId, TenantResourceId, TenantName>,
    DeletableEntity,
    HasEntityStatus<TenantStatus> {
    override val statusType get() = TenantStatus::class

    /** "account": the word a tenant reads for itself, see doc/GLOSSARY.md. */
    override fun logText() = "account '${name.name}'"

    fun toReference() = TenantEntityReference(this.id, this.resourceId, this.name, this.logsAccountId)
}

fun org.jooq.Record.toTenantEntityReference(tenants: Tenants = TENANTS): TenantEntityReference =
    TenantEntityReference(
        TenantId(get(tenants.ID)!!),
        TenantResourceId(get(tenants.RESOURCE_ID)!!),
        TenantName(get(tenants.NAME)!!),
        LogsAccountId(get(tenants.LOGS_ACCOUNT_ID)!!),
    )
