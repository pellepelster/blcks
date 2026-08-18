package de.solidblocks.cloud.model.log

import de.solidblocks.cloud.model.BaseRepository.Companion.createPermissionConditions
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.db.tables.references.ACTIVITY_LOG
import de.solidblocks.cloud.model.db.tables.references.DEPLOYMENTS
import de.solidblocks.cloud.model.db.tables.references.ENVIRONMENTS
import de.solidblocks.cloud.model.db.tables.references.RESOURCE_GROUPS
import de.solidblocks.cloud.model.db.tables.references.SERVERS
import de.solidblocks.cloud.model.db.tables.references.SERVICES
import de.solidblocks.cloud.model.db.tables.references.TENANTS
import de.solidblocks.cloud.model.entities.ActivityLogId
import de.solidblocks.cloud.model.entities.DeploymentId
import de.solidblocks.cloud.model.entities.DeploymentName
import de.solidblocks.cloud.model.entities.DeploymentResourceId
import de.solidblocks.cloud.model.entities.Entity
import de.solidblocks.cloud.model.entities.EntityId
import de.solidblocks.cloud.model.entities.EnvironmentId
import de.solidblocks.cloud.model.entities.EnvironmentName
import de.solidblocks.cloud.model.entities.EnvironmentResourceId
import de.solidblocks.cloud.model.entities.NamedResourceEntityReference
import de.solidblocks.cloud.model.entities.ResourceGroupId
import de.solidblocks.cloud.model.entities.ResourceGroupName
import de.solidblocks.cloud.model.entities.ResourceGroupResourceId
import de.solidblocks.cloud.model.entities.ServerId
import de.solidblocks.cloud.model.entities.ServerName
import de.solidblocks.cloud.model.entities.ServerResourceId
import de.solidblocks.cloud.model.entities.ServiceId
import de.solidblocks.cloud.model.entities.ServiceName
import de.solidblocks.cloud.model.entities.ServiceResourceId
import de.solidblocks.cloud.model.entities.TenantId
import de.solidblocks.cloud.model.entities.TenantName
import de.solidblocks.cloud.model.entities.TenantResourceId
import de.solidblocks.cloud.model.entities.UserId
import de.solidblocks.cloud.model.resources.ResourcePermissions
import org.jooq.DSLContext
import org.jooq.Record
import org.jooq.impl.DSL
import org.springframework.stereotype.Repository
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset

@Repository
class ActivityLogsRepository(
    val dsl: DSLContext,
) {
    /**
     * Appends a log entry and returns its id. Deliberately does not return the [ActivityLogEntity]:
     * hydrating it would require a read-back, and the caller's permissions may not cover the entry
     * it just wrote - readers go through [get]/[list] with their own permissions instead.
     */
    fun log(
        entity: Entity<*>,
        severity: ActivityLogSeverity,
        line: String,
        actor: UserId?,
    ): ActivityLogId {
        val id = ActivityLogId(newId())
        val expanded = entity.expand()

        dsl
            .insertInto(ACTIVITY_LOG)
            .columns(
                ACTIVITY_LOG.ID,
                ACTIVITY_LOG.TENANT,
                ACTIVITY_LOG.RESOURCE_GROUP,
                ACTIVITY_LOG.ENVIRONMENT,
                ACTIVITY_LOG.SERVICE,
                ACTIVITY_LOG.DEPLOYMENT,
                ACTIVITY_LOG.SERVER,
                ACTIVITY_LOG.ACTOR,
                ACTIVITY_LOG.LINE,
                ACTIVITY_LOG.TIMESTAMP,
                ACTIVITY_LOG.SEVERITY,
            ).values(
                id.uuid,
                expanded.tenant?.uuid,
                expanded.resourceGroup?.uuid,
                expanded.environment?.uuid,
                expanded.service?.uuid,
                expanded.deployment?.uuid,
                expanded.server?.uuid,
                actor?.uuid,
                line,
                modelNow(),
                severity.name,
            ).execute()

        return id
    }

    fun get(
        id: ActivityLogId,
        permissions: ResourcePermissions,
    ) = list(permissions, id, 0, 1).entries.firstOrNull()

    fun list(
        permissions: ResourcePermissions,
        id: EntityId,
        page: Int,
        pageSize: Int,
        since: Instant? = null,
    ): ActivityLogPage {
        val condition =
            since?.let { ACTIVITY_LOG.TIMESTAMP.greaterOrEqual(OffsetDateTime.ofInstant(it, ZoneOffset.UTC)) }
                ?: DSL.noCondition()

        val entitiesFilter =
            ACTIVITY_LOG.ID
                .eq(id.uuid)
                .or(ACTIVITY_LOG.TENANT.eq(id.uuid))
                .or(ACTIVITY_LOG.RESOURCE_GROUP.eq(id.uuid))
                .or(ACTIVITY_LOG.ENVIRONMENT.eq(id.uuid))
                .or(ACTIVITY_LOG.SERVICE.eq(id.uuid))
                .or(ACTIVITY_LOG.DEPLOYMENT.eq(id.uuid))
                .or(ACTIVITY_LOG.SERVER.eq(id.uuid))

        val where =
            condition
                .and(entitiesFilter)
                .and(
                    createPermissionConditions(
                        permissions.permissions,
                        tenants = TENANTS,
                        resourceGroups = RESOURCE_GROUPS,
                        environments = ENVIRONMENTS,
                    ),
                )

        val joins =
            ACTIVITY_LOG
                .leftJoin(TENANTS)
                .on(ACTIVITY_LOG.TENANT.eq(TENANTS.ID))
                .leftJoin(RESOURCE_GROUPS)
                .on(ACTIVITY_LOG.RESOURCE_GROUP.eq(RESOURCE_GROUPS.ID))
                .leftJoin(ENVIRONMENTS)
                .on(ACTIVITY_LOG.ENVIRONMENT.eq(ENVIRONMENTS.ID))
                .leftJoin(SERVICES)
                .on(ACTIVITY_LOG.SERVICE.eq(SERVICES.ID))
                .leftJoin(DEPLOYMENTS)
                .on(ACTIVITY_LOG.DEPLOYMENT.eq(DEPLOYMENTS.ID))
                .leftJoin(SERVERS)
                .on(ACTIVITY_LOG.SERVER.eq(SERVERS.ID))

        val total = dsl.fetchCount(joins, where).toLong()

        val entries =
            dsl
                .selectFrom(joins)
                .where(where)
                // Id is a time-ordered UUIDv7, so it breaks timestamp ties by insertion order.
                .orderBy(ACTIVITY_LOG.TIMESTAMP.desc(), ACTIVITY_LOG.ID.desc())
                .limit(pageSize)
                .offset(page * pageSize)
                .fetch()
                .map { it.toActivityLogEntity() }

        return ActivityLogPage(entries, total, page, pageSize)
    }

    private fun Record.toActivityLogEntity() =
        ActivityLogEntity(
            id = ActivityLogId(get(ACTIVITY_LOG.ID)!!),
            line = get(ACTIVITY_LOG.LINE)!!,
            severity = ActivityLogSeverity.valueOf(get(ACTIVITY_LOG.SEVERITY)!!),
            timestamp = get(ACTIVITY_LOG.TIMESTAMP)!!.toInstant(),
            tenant =
                get(TENANTS.ID)?.let {
                    NamedResourceEntityReference(
                        TenantId(it),
                        TenantResourceId(get(TENANTS.RESOURCE_ID)!!),
                        TenantName(get(TENANTS.NAME)!!),
                    )
                },
            resourceGroup =
                get(RESOURCE_GROUPS.ID)?.let {
                    NamedResourceEntityReference(
                        ResourceGroupId(it),
                        ResourceGroupResourceId(get(RESOURCE_GROUPS.RESOURCE_ID)!!),
                        ResourceGroupName(get(RESOURCE_GROUPS.NAME)!!),
                    )
                },
            environment =
                get(ENVIRONMENTS.ID)?.let {
                    NamedResourceEntityReference(
                        EnvironmentId(it),
                        EnvironmentResourceId(get(ENVIRONMENTS.RESOURCE_ID)!!),
                        EnvironmentName(get(ENVIRONMENTS.NAME)!!),
                    )
                },
            service =
                get(SERVICES.ID)?.let {
                    NamedResourceEntityReference(
                        ServiceId(it),
                        ServiceResourceId(get(SERVICES.RESOURCE_ID)!!),
                        ServiceName(get(SERVICES.NAME)!!),
                    )
                },
            deployment =
                get(DEPLOYMENTS.ID)?.let {
                    NamedResourceEntityReference(
                        DeploymentId(it),
                        DeploymentResourceId(get(DEPLOYMENTS.RESOURCE_ID)!!),
                        DeploymentName(get(DEPLOYMENTS.RESOURCE_ID)!!),
                    )
                },
            server =
                get(SERVERS.ID)?.let {
                    NamedResourceEntityReference(
                        ServerId(it),
                        ServerResourceId(get(SERVERS.RESOURCE_ID)!!),
                        ServerName(get(SERVERS.NAME)!!),
                    )
                },
            actor = get(ACTIVITY_LOG.ACTOR)?.let { UserId(it) },
        )
}
